package com.cabgon.blackhawk.ai.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.net.toUri
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.ai.await
import com.cabgon.blackhawk.util.AppLog
import com.cabgon.blackhawk.util.DownloadedFileCommit
import com.cabgon.blackhawk.util.StorageOtaPolicy
import com.google.firebase.Firebase
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.storage.FileDownloadTask
import com.google.firebase.storage.OnProgressListener
import com.google.firebase.storage.storage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object AppUpdateManager {

    private const val TAG = "AppUpdateManager"

    private const val STABLE_CHANNEL = "stable"
    private val downloadLock = Mutex()

    // prefs para recordar el APK descargado
    private const val PREFS_NAME = "bhm_app_update"
    private const val KEY_LAST_APK = "last_downloaded_apk"
    private const val KEY_LAST_APK_VERSION = "last_downloaded_apk_version"
    private const val KEY_LAST_APK_SHA256 = "last_downloaded_apk_sha256"
    private const val KEY_LAST_APK_BYTES = "last_downloaded_apk_bytes"

    data class ApkSpec(
        val versionCode: Long,
        val storagePath: String,
        val sha256: String?,
        val bytes: Long?,
        val releaseNotes: String?,
    )

    data class CheckResult(
        val updateRequired: Boolean,
        val minAppVersionCode: Long?,
        val currentVersionCode: Long,
        val apkSpec: ApkSpec?
    )

    /** The minimum version and its APK must come from the same stable snapshot. */
    suspend fun check(
        @Suppress("UNUSED_PARAMETER") context: Context
    ): CheckResult = withContext(Dispatchers.IO) {
        val stable = FirebaseFirestore.getInstance().collection("ai_ota").document("channels")
            .get(Source.SERVER).await().get(STABLE_CHANNEL) as? Map<*, *>
            ?: throw IllegalStateException("No se pudo validar el canal estable de actualizaciones")

        val currentVc = BuildConfig.VERSION_CODE.toLong()
        val minVc = requireNotNull(StorageOtaPolicy.positiveInteger(stable["minAppVersionCode"])) {
            "La versión mínima estable no está configurada"
        }

        val apkSpec = readApkSpec(stable["config"] as? Map<*, *>)
            ?.takeIf { it.versionCode > currentVc }

        val required = currentVc < minVc
        if (required && apkSpec == null) {
            throw IllegalStateException("La actualización obligatoria no tiene un APK válido configurado")
        }
        if (required && apkSpec!!.versionCode < minVc) {
            throw IllegalStateException("El APK publicado no cumple la versión mínima estable")
        }

        AppLog.d(TAG, "APK check completed, mandatory=$required")

        CheckResult(
            updateRequired = required,
            minAppVersionCode = minVc,
            currentVersionCode = currentVc,
            apkSpec = apkSpec
        )
    }

    /**
     * Descarga el APK a caché, valida bytes y SHA-256,
     * y abre el instalador.
     *
     * onProgress (opcional) se llama con (bytesDescargados, bytesTotales).
     * Si no se conoce el total, bytesTotales será -1L.
     *
     * Respeta cancelación de corrutina:
     * - Propaga CancellationException hacia arriba para que el servicio pueda detenerse.
     *
     * Además: guarda la ruta del APK en SharedPreferences para poder
     * relanzar el instalador desde la Activity cuando el usuario toque la notificación.
     */
    suspend fun downloadAndPromptInstall(
        context: Context,
        apk: ApkSpec,
        onProgress: ((Long, Long) -> Unit)? = null
    ): Boolean = downloadLock.withLock {
        downloadApk(context, apk, onProgress)
    }

    private suspend fun downloadApk(
        context: Context,
        apk: ApkSpec,
        onProgress: ((Long, Long) -> Unit)?
    ): Boolean = withContext(Dispatchers.IO) {
        val outDir = File(context.cacheDir, "updates").apply { mkdirs() }
        var temporaryFile: File? = null
        try {
            val validatedMetadata = StorageOtaPolicy.validateApkMetadata(
                StorageOtaPolicy.ApkMetadata(
                    versionCode = apk.versionCode,
                    storagePath = apk.storagePath,
                    sha256 = apk.sha256,
                    bytes = apk.bytes
                )
            )

            val storagePath = requireNotNull(validatedMetadata.storagePath)
            val expectedBytes = requireNotNull(validatedMetadata.bytes)
            val expectedSha = requireNotNull(validatedMetadata.sha256)
            require(apk.versionCode > BuildConfig.VERSION_CODE.toLong())
            DownloadedFileCommit.cleanupOrphans(outDir, removeBackups = false)
            val tmp = File.createTempFile("update_${apk.versionCode}_", ".part", outDir)
            temporaryFile = tmp
            val out = File(outDir, "update_${apk.versionCode}.apk")

            AppLog.d(TAG, "Downloading APK from Firebase Storage")
            val ref = Firebase.storage.reference.child(storagePath)
            val task = ref.getFile(tmp)
            task.awaitWithProgress(onProgress)

            if (onProgress != null) {
                val length = tmp.length()
                onProgress(length, length)
            }

            if (!tmp.exists()) {
                AppLog.w(TAG, "Temp APK file does not exist after download")
                return@withContext false
            }

            val fileSize = tmp.length()
            if (fileSize != expectedBytes) {
                throw IllegalStateException("Tamaño de APK inesperado: $fileSize != $expectedBytes")
            }
            AppLog.d(TAG, "APK size verified")

            val got = sha256(tmp)
            if (!got.equals(expectedSha, ignoreCase = true)) {
                throw IllegalStateException("La suma SHA-256 del APK no coincide")
            }
            AppLog.d(TAG, "APK sha256 OK")

            validateApkIdentity(context, tmp, apk.versionCode)
            ensureActive()

            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            DownloadedFileCommit.commit(tmp, out) {
                val previous = prefs.all
                DownloadedFileCommit.commitInstalledMetadata(
                    write = {
                        // The rollback path needs the boolean from commit(); KTX returns Unit.
                        @Suppress("UseKtx")
                        val committed = prefs.edit().putString(KEY_LAST_APK, out.name)
                            .putLong(KEY_LAST_APK_VERSION, apk.versionCode)
                            .putString(KEY_LAST_APK_SHA256, expectedSha)
                            .putLong(KEY_LAST_APK_BYTES, expectedBytes).commit()
                        committed
                    },
                    restore = {
                        prefs.edit(commit = true) {
                            putString(KEY_LAST_APK, previous[KEY_LAST_APK] as? String)
                            putLong(KEY_LAST_APK_VERSION, previous[KEY_LAST_APK_VERSION] as? Long ?: -1L)
                            putString(KEY_LAST_APK_SHA256, previous[KEY_LAST_APK_SHA256] as? String)
                            putLong(KEY_LAST_APK_BYTES, previous[KEY_LAST_APK_BYTES] as? Long ?: -1L)
                        }
                    }
                )
            }

            withContext(Dispatchers.Main) {
                launchInstaller(out) { promptInstall(context, it) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AppLog.w(TAG, "downloadAndPromptInstall failed", error)
            false
        } finally {
            temporaryFile?.delete()
        }
    }

    /**
     * Si el usuario no tiene permitido instalar de "orígenes desconocidos"
     * para esta app, abre Settings correspondiente.
     */
    fun ensureUnknownSourcesPermission(context: Context) {
        val pm = context.packageManager
        if (!pm.canRequestPackageInstalls()) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = "package:${context.packageName}".toUri()
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    private fun promptInstall(context: Context, apkFile: File) {
        check(context.packageManager.canRequestPackageInstalls()) {
            "Permiso para instalar aplicaciones no concedido"
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun readApkSpec(config: Map<*, *>?): ApkSpec? {
        if (config == null) return null
        return try {
            val metadata = StorageOtaPolicy.validateApkMetadata(
                StorageOtaPolicy.readApkMetadata(config)
            )

            ApkSpec(
                versionCode = requireNotNull(metadata.versionCode),
                storagePath = requireNotNull(metadata.storagePath),
                sha256 = requireNotNull(metadata.sha256),
                bytes = requireNotNull(metadata.bytes),
                releaseNotes = (config["releaseNotes"] as? String)?.trim()?.take(4000)?.ifBlank { null }
            )
        } catch (e: IllegalArgumentException) {
            AppLog.w(TAG, "APK configuration could not be read", e)
            null
        }
    }

    suspend fun promptInstallFromLastDownloaded(context: Context, expected: ApkSpec): Boolean =
        downloadLock.withLock {
            val file = withContext(Dispatchers.IO) { verifiedPendingApk(context, expected) }
                ?: return@withLock false
            withContext(Dispatchers.Main) {
                launchInstaller(file) { promptInstall(context, it) }
            }
        }

    private fun launchInstaller(file: File, launch: (File) -> Unit): Boolean {
        return ApkIdentityPolicy.tryLaunchInstaller { launch(file) }
            .onFailure { AppLog.w(TAG, "Could not open APK installer", it) }.isSuccess
    }

    suspend fun hasPendingInstall(context: Context, expected: ApkSpec): Boolean =
        downloadLock.withLock {
            withContext(Dispatchers.IO) { verifiedPendingApk(context, expected) != null }
        }

    private fun verifiedPendingApk(context: Context, expected: ApkSpec): File? = runCatching {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val path = prefs.getString(KEY_LAST_APK, null) ?: return null
        val version = prefs.getLong(KEY_LAST_APK_VERSION, -1L)
        val sha = prefs.getString(KEY_LAST_APK_SHA256, null)
        val bytes = prefs.getLong(KEY_LAST_APK_BYTES, -1L)
        if (version <= BuildConfig.VERSION_CODE || version != expected.versionCode ||
            !expected.sha256.equals(sha, ignoreCase = true) ||
            (bytes > 0L && bytes != expected.bytes)
        ) return null
        val file = File(File(context.cacheDir, "updates"), "update_${version}.apk")
        if (path != file.name && path != file.absolutePath) return null
        DownloadedFileCommit.recover(file)
        if (!ApkIdentityPolicy.matchesPayload(file, expected.bytes, sha, ::sha256)) return null
        validateApkIdentity(context, file, version)
        file
    }.getOrNull()

    private fun validateApkIdentity(context: Context, apkFile: File, expectedVersionCode: Long) {
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val archive = context.packageManager.getPackageArchiveInfo(apkFile.path, flags)
            ?: error("No se pudo leer el manifiesto del APK")
        val installed = context.packageManager.getPackageInfo(context.packageName, flags)
        val installedCerts = signingCertificates(installed)
        val archiveCerts = signingCertificates(archive)
        check(
            ApkIdentityPolicy.isCompatible(
                expectedPackage = context.packageName,
                expectedVersion = expectedVersionCode,
                expectedCerts = installedCerts,
                archivePackage = archive.packageName,
                archiveVersion = archive.longVersionCode,
                archiveCerts = archiveCerts
            )
        ) {
            "La identidad del APK no coincide con la aplicación instalada"
        }
    }

    private fun signingCertificates(info: PackageInfo): Set<String> {
        val signingInfo = info.signingInfo ?: error("El APK no contiene firma verificable")
        val signatures = if (signingInfo.hasPastSigningCertificates()) {
            signingInfo.signingCertificateHistory
        } else {
            signingInfo.apkContentsSigners
        }
        return signatures.map { it.toCharsString() }.toSet()
    }

    private suspend fun FileDownloadTask.awaitWithProgress(
        onProgress: ((Long, Long) -> Unit)?
    ): FileDownloadTask.TaskSnapshot = suspendCancellableCoroutine { cont ->
        val progress = OnProgressListener<FileDownloadTask.TaskSnapshot> { snapshot ->
            if (cont.isActive) onProgress?.invoke(snapshot.bytesTransferred, snapshot.totalByteCount)
        }
        addOnProgressListener(progress)
        addOnSuccessListener { snapshot ->
            removeOnProgressListener(progress)
            if (cont.isActive) cont.resume(snapshot)
        }
        addOnFailureListener { error ->
            removeOnProgressListener(progress)
            if (cont.isActive) cont.resumeWithException(error)
        }
        addOnCanceledListener {
            removeOnProgressListener(progress)
            if (cont.isActive) cont.cancel(CancellationException("Descarga cancelada"))
        }
        cont.invokeOnCancellation {
            try {
                removeOnProgressListener(progress)
            } catch (_: Exception) {
            }
            try {
                cancel()
            } catch (_: Exception) {
            }
        }
    }
}
