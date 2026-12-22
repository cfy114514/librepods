package me.kavishdevar.librepods.presentation.screens.settings

import android.app.Application
import android.net.Uri
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class SupportDocumentTest {
    private val content = Uri.parse("content://docs/exports/report")
    private val resolver get() = RuntimeEnvironment.getApplication().contentResolver

    @Test fun savesOnlyTheSelectedPreviewInUtf8AndClosesTheDocument() {
        val sink = object : ByteArrayOutputStream() {
            var closed = false
            override fun close() { closed = true }
        }
        shadowOf(resolver).registerOutputStream(content, sink)
        val reviewed = "LibrePods\n连接报告\ncontrol=UNKNOWN"
        assertTrue(resolver.saveSupportReport(content, reviewed))
        assertEquals(reviewed, sink.toString(Charsets.UTF_8.name()))
        assertTrue(sink.closed)
    }

    @Test fun neverWritesToAFilePathOrReportsSuccessOnAFailedDocument() {
        assertFalse(resolver.saveSupportReport(Uri.parse("file:///storage/unknown"), "example"))
        shadowOf(resolver).registerOutputStream(content, object : OutputStream() {
            override fun write(b: Int) { throw IOException("no space") }
        })
        assertFalse(resolver.saveSupportReport(content, "example"))
    }
}
