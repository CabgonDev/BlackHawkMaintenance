package com.cabgon.blackhawk.ui.pdf

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import androidx.pdf.PdfLoader
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** No actual service/network: reproduce a bind accepted by Android without a connected callback. */
@RunWith(AndroidJUnit4::class)
class ReliablePdfLoaderBindingTest {
    private fun loader(context: Context): PdfLoader = ReliablePdfLoader(context, openTimeoutMillis = 1_000)

    @Test fun cancelingBeforeTheServiceConnectsReleasesThePendingBinding() = runBlocking {
        val context = PendingBindingContext()
        val file = File(context.cacheDir, "pending-binding-${System.nanoTime()}.pdf").apply { writeText("fixture") }
        try {
            val loading = async(start = CoroutineStart.UNDISPATCHED) { loader(context).openDocument(Uri.fromFile(file), null) }
            withTimeout(5_000) { context.bound.await() }
            loading.cancelAndJoin()
            assertEquals(1, context.bindCount)
            assertEquals("Cancel must release Android's pending registration", 1, context.unbindCount)
        } finally { file.delete() }
    }

    @Test fun refusedBindingFailsWithoutWaitingForAConnectedCallback() = runBlocking {
        val context = PendingBindingContext(accept = false)
        val file = File(context.cacheDir, "refused-binding-${System.nanoTime()}.pdf").apply { writeText("fixture") }
        try {
            try {
                withTimeout(2_000) { loader(context).openDocument(Uri.fromFile(file), null) }
                fail("The refused service binding must fail")
            } catch (error: IOException) {
                assertTrue(error.message.orEmpty().isNotBlank())
            }
            assertEquals(1, context.unbindCount)
        } finally { file.delete() }
    }

    @Test fun nullServiceBindingTerminatesTheOpenAndReleasesItsRegistration() = runBlocking {
        val context = PendingBindingContext()
        val file = File(context.cacheDir, "null-binding-${System.nanoTime()}.pdf").apply { writeText("fixture") }
        try {
            val loading = async(start = CoroutineStart.UNDISPATCHED) {
                runCatching { loader(context).openDocument(Uri.fromFile(file), null) }
            }
            withTimeout(5_000) { context.bound.await() }
            context.connection!!.onNullBinding(ComponentName(context, "fixture.PdfService"))
            val error = withTimeout(2_000) { loading.await().exceptionOrNull() }
            assertTrue("Null binding must become an actionable load error", error is IOException)
            assertEquals(1, context.unbindCount)
        } finally { file.delete() }
    }

    @Test fun missingConnectedCallbackTimesOutAndReleasesThePendingRegistration() = runBlocking {
        val context = PendingBindingContext()
        val file = File(context.cacheDir, "timeout-binding-${System.nanoTime()}.pdf").apply { writeText("fixture") }
        try {
            val error = runCatching {
                withTimeout(5_000) { loader(context).openDocument(Uri.fromFile(file), null) }
            }.exceptionOrNull()
            assertTrue("An unresponsive service must produce an IOException", error is IOException)
            assertEquals(1, context.bindCount)
            assertEquals(1, context.unbindCount)
        } finally { file.delete() }
    }

    private class PendingBindingContext(private val accept: Boolean = true) : ContextWrapper(
        ApplicationProvider.getApplicationContext<Context>()
    ) {
        val bound = CompletableDeferred<Unit>()
        var bindCount = 0
        var unbindCount = 0
        var connection: ServiceConnection? = null
        override fun getApplicationContext(): Context = this
        override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean {
            bindCount++
            connection = conn
            bound.complete(Unit)
            return accept
        }
        override fun unbindService(conn: ServiceConnection) {
            unbindCount++
            assertSame(connection, conn)
        }
    }
}
