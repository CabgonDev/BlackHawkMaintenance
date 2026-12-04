package com.cabgon.blackhawk.ui.gallery

import android.content.ContentValues
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileNotFoundException

/** Debug-only real media provider. Android 28's MIME extension table lacks HEIC/HEIF aliases. */
class HeicFixtureProvider : FileProvider() {
    private fun validate(uri: Uri) {
        val app = requireNotNull(context)
        require(uri.scheme == "content" && uri.authority == "${app.packageName}.qaheicprovider")
        val parts = uri.pathSegments
        require(parts.size == 2 && parts[0] == "heic_fixture" && parts[1].matches(Regex("[a-f0-9-]{36}[.]heic")))
        val root = File(app.cacheDir, "gallery_heic_fixture").canonicalFile
        require(File(root, parts[1]).canonicalFile.parentFile == root)
    }

    override fun getType(uri: Uri): String {
        validate(uri)
        super.getType(uri) // Preserve FileProvider's canonical-path/security validation.
        return "image/heic"
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        validate(uri)
        if (mode != "r") throw FileNotFoundException("Read-only HEIC fixture")
        return super.openFile(uri, mode) ?: throw FileNotFoundException("HEIC fixture is unavailable")
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw SecurityException("Read-only HEIC fixture")

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw SecurityException("Read-only HEIC fixture")

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw SecurityException("Read-only HEIC fixture")
}
