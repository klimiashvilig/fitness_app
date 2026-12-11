package com.liftlog.app.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

/**
 * The ContentResolver stream guard: a null stream from the document provider becomes a typed,
 * readable [BackupFileOpenException] instead of an unhelpful NullPointerException; a non-null
 * stream passes through unchanged.
 */
class BackupStreamsTest {

    @Test
    fun nullStreamThrowsTypedReadableError() {
        val stream: java.io.InputStream? = null
        try {
            stream.orBackupFileError()
            fail("Expected BackupFileOpenException for a null stream")
        } catch (expected: BackupFileOpenException) {
            assertEquals("Could not open the selected file.", expected.message)
        }
    }

    @Test
    fun nonNullStreamIsReturnedUnchanged() {
        val stream = java.io.ByteArrayInputStream(ByteArray(0))
        assertSame(stream, stream.orBackupFileError())
    }
}