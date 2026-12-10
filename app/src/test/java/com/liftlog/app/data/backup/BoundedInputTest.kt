package com.liftlog.app.data.backup

import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.InputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Bounded input reader: counted ceiling, closure guarantees, and chunking (BACKUP.md). */
class BoundedInputTest {

    @Test
    fun streamLargerThanCapIsRejectedEvenWhenItReportsASmallSize() {
        // available() lies: reports 4 bytes while delivering 4 KiB.
        val lying = LyingSizeStream(ByteArray(4096), reportedAvailable = 4)
        expectTooLarge(lying, maxBytes = 1024)
    }

    @Test
    fun streamWithUnknownSizeIsRejectedWhenItExceedsTheCap() {
        val unknown = LyingSizeStream(ByteArray(4096), reportedAvailable = 0)
        expectTooLarge(unknown, maxBytes = 1024)
    }

    @Test
    fun streamExactlyAtTheCapIsAccepted() {
        val data = ByteArray(1024) { (it % 127).toByte() }
        val result = readAllBounded(ByteArrayInputStream(data), maxBytes = 1024)
        assertArrayEquals(data, result)
    }

    @Test
    fun streamIsClosedOnSuccess() {
        val tracked = CloseTrackingStream(ByteArrayInputStream(ByteArray(16)))
        readAllBounded(tracked, maxBytes = 1024)
        assertTrue(tracked.closed)
    }

    @Test
    fun streamIsClosedOnFailure() {
        val tracked = CloseTrackingStream(ByteArrayInputStream(ByteArray(4096)))
        expectTooLarge(tracked, maxBytes = 1024)
        assertTrue(tracked.closed)
    }

    @Test
    fun oneByteChunksAreReadCorrectly() {
        val data = "chunk by chunk".toByteArray(Charsets.UTF_8)
        val result = readAllBounded(OneByteStream(data), maxBytes = 1024)
        assertEquals(String(data), String(result))
    }

    @Test
    fun defaultCapIs32MiBCounted() {
        assertEquals(32L * 1024L * 1024L, MAX_BACKUP_BYTES)
    }

    private fun expectTooLarge(stream: InputStream, maxBytes: Long) {
        try {
            readAllBounded(stream, maxBytes = maxBytes)
            fail("Expected BackupTooLargeException")
        } catch (_: BackupTooLargeException) {
            // expected
        }
    }

    /** A stream whose available() disagrees with its actual content (size lies). */
    private class LyingSizeStream(
        private val data: ByteArray,
        private val reportedAvailable: Int,
    ) : InputStream() {
        private var position = 0

        override fun read(): Int = if (position < data.size) data[position++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (position >= data.size) return -1
            val count = minOf(len, data.size - position)
            data.copyInto(b, off, position, position + count)
            position += count
            return count
        }

        override fun available(): Int =
            if (position < data.size) reportedAvailable else 0
    }

    /** Tracks whether close() was called. */
    private class CloseTrackingStream(delegate: InputStream) : FilterInputStream(delegate) {
        var closed = false
            private set

        override fun close() {
            closed = true
            super.close()
        }
    }

    /** Delivers exactly one byte per read call. */
    private class OneByteStream(private val data: ByteArray) : InputStream() {
        private var position = 0

        override fun read(): Int = if (position < data.size) data[position++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (position >= data.size) return -1
            b[off] = data[position++]
            return 1
        }

        override fun available(): Int = data.size - position
    }
}