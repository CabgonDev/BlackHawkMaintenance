package com.cabgon.blackhawk.ui.pdf

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import android.os.ParcelFileDescriptor
import androidx.pdf.EditablePdfDocument
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.PdfDocument
import androidx.pdf.PdfLoader
import androidx.pdf.RenderParams
import androidx.pdf.SandboxedPdfLoader
import java.io.IOException
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Contains AndroidX beta01's service-binding lifetime within each document load.
 *
 * AndroidX otherwise retains a pending binding when its cancellable connection wait is cancelled,
 * and waits indefinitely when binding is rejected or the service supplies no binder. The context
 * below owns the actual registrations even before onServiceConnected has been delivered.
 */
@OptIn(ExperimentalPdfApi::class)
internal class ReliablePdfLoader(
    context: Context,
    private val openTimeoutMillis: Long = DEFAULT_OPEN_TIMEOUT_MILLIS,
) : PdfLoader {
    private val applicationContext = context.applicationContext
    // Keep document operations serialized without creating an executor that must outlive rotation.
    private val documentDispatcher = Dispatchers.IO.limitedParallelism(1)

    init {
        require(openTimeoutMillis > 0) { "openTimeoutMillis must be positive" }
    }

    override suspend fun openDocument(uri: Uri, password: String?): PdfDocument {
        var descriptor: ParcelFileDescriptor? = null
        try {
            // Assign inside withContext: cancellation while dispatching its result must not lose it.
            withContext(Dispatchers.IO) {
                descriptor = applicationContext.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IOException("No se pudo abrir el archivo PDF.")
            }
            return openDocument(
                uri, checkNotNull(descriptor), password,
                RenderParams(RenderParams.RENDER_MODE_FOR_DISPLAY)
            )
        } catch (failure: Throwable) {
            closeAfterFailure(descriptor, failure)
            throw failure
        }
    }

    override suspend fun openDocument(
        uri: Uri,
        fileDescriptor: ParcelFileDescriptor,
        password: String?,
        renderParams: RenderParams,
    ): PdfDocument {
        val bindings = DocumentBindingContext(applicationContext)
        val openedDocument = AtomicReference<PdfDocument?>()
        var handedOff = false
        try {
            val document = withTimeoutOrNull(openTimeoutMillis) {
                supervisorScope {
                    val opening = async(documentDispatcher) {
                        // Capture success before dispatching back to the caller. Cancellation at
                        // that dispatch boundary must still close an already-created document.
                        runCatching {
                            SandboxedPdfLoader(bindings, documentDispatcher).openDocument(
                                uri, fileDescriptor, password, renderParams
                            )
                        }.also { result -> openedDocument.set(result.getOrNull()) }
                    }
                    try {
                        select<PdfDocument> {
                            bindings.failure.onAwait { throw it }
                            opening.onAwait { it.getOrThrow() }
                        }
                    } finally {
                        opening.cancel()
                    }
                }
            } ?: throw IOException("El servicio PDF no respondió. Intenta abrir el documento de nuevo.")

            currentCoroutineContext().ensureActive()
            // Preserve EditablePdfDocument. AndroidX uses that type to restore document state and
            // otherwise opens a second document, even when there are no saved form edits.
            val ownedDocument = if (document is EditablePdfDocument) {
                BoundEditableDocument(document, bindings)
            } else {
                BoundDocument(document, bindings)
            }
            handedOff = true
            return ownedDocument
        } catch (failure: Throwable) {
            if (!handedOff) {
                closeAfterFailure(openedDocument.get(), failure)
                closeAfterFailure(bindings, failure)
                closeAfterFailure(fileDescriptor, failure)
            }
            throw failure
        }
    }

    private class BoundDocument(
        private val document: PdfDocument,
        private val bindings: DocumentBindingContext,
    ) : PdfDocument by document {
        private val closed = AtomicBoolean()

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            try {
                document.close()
            } finally {
                bindings.close()
            }
        }
    }

    private class BoundEditableDocument(
        private val document: EditablePdfDocument,
        private val bindings: DocumentBindingContext,
    ) : EditablePdfDocument by document {
        private val closed = AtomicBoolean()

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            try {
                document.close()
            } finally {
                bindings.close()
            }
        }
    }

    /** Retained by the document; it contains only an application context, never an Activity. */
    private class DocumentBindingContext(context: Context) : ContextWrapper(context), AutoCloseable {
        val failure = CompletableDeferred<IOException>()
        private val lock = Any()
        private val registrations = IdentityHashMap<ServiceConnection, Binding>()
        private var closed = false

        // SandboxedPdfLoader normalizes its context to applicationContext. Keep interception alive.
        override fun getApplicationContext(): Context = this

        override fun bindService(service: Intent, connection: ServiceConnection, flags: Int): Boolean {
            synchronized(lock) {
                // AndroidX releases page bitmaps in an independent close coroutine. It can
                // reach this call after the document closes; use its cancellation semantics
                // for closed documents so that late cleanup cannot crash the app.
                if (closed) throw CancellationException("El documento PDF ya se cerró.")
                // AndroidX can explicitly reconnect after a service death. Release its old
                // registration before binding the same logical connection with a fresh Intent.
                registrations.remove(connection)?.let(::unbind)
                val binding = Binding(connection)
                registrations[connection] = binding
                try {
                    if (!baseContext.bindService(service, binding, flags)) {
                        throw IOException("No se pudo conectar al servicio PDF.")
                    }
                    return true
                } catch (cause: Throwable) {
                    registrations.remove(connection)
                    unbind(binding)
                    throw cause
                }
            }
        }

        override fun unbindService(connection: ServiceConnection) {
            synchronized(lock) {
                registrations.remove(connection)?.let(::unbind)
            }
        }

        override fun close() {
            synchronized(lock) {
                if (closed) return
                closed = true
                val pending = registrations.values.toList()
                registrations.clear()
                pending.forEach(::unbind)
            }
        }

        private fun unbind(binding: Binding) {
            try {
                // Android requires unbind after a bind attempt, including false/exception results.
                baseContext.unbindService(binding)
            } catch (_: IllegalArgumentException) {
                // A rejected bind may not have registered a dispatcher on this Android version.
            }
        }

        private inner class Binding(private val connection: ServiceConnection) : ServiceConnection {
            private fun ifCurrent(action: () -> Unit) {
                synchronized(lock) {
                    if (!closed && registrations[connection] === this) action()
                }
            }

            override fun onServiceConnected(name: ComponentName, service: IBinder) = ifCurrent {
                connection.onServiceConnected(name, service)
            }

            override fun onServiceDisconnected(name: ComponentName) = ifCurrent {
                // This binding can recover automatically. Let AndroidX reopen its document.
                connection.onServiceDisconnected(name)
            }

            override fun onNullBinding(name: ComponentName) = failBinding(name,
                IOException("El servicio PDF no proporcionó una conexión.")
            )

            override fun onBindingDied(name: ComponentName) = failBinding(name,
                IOException("Se perdió la conexión con el servicio PDF.")
            )

            private fun failBinding(name: ComponentName, cause: IOException) = ifCurrent {
                // Mark AndroidX disconnected so a retained document can explicitly reconnect.
                connection.onServiceDisconnected(name)
                registrations.remove(connection)
                unbind(this)
                failure.complete(cause)
            }
        }
    }

    private companion object {
        const val DEFAULT_OPEN_TIMEOUT_MILLIS = 30_000L

        fun closeAfterFailure(resource: AutoCloseable?, failure: Throwable) {
            try {
                resource?.close()
            } catch (closeFailure: Throwable) {
                if (closeFailure !== failure) failure.addSuppressed(closeFailure)
            }
        }
    }
}
