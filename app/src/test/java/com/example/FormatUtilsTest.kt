package com.example

import com.example.ui.util.formatBytes
import com.example.ui.util.formatDuration
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatUtilsTest {

    @Test
    fun formatBytes_handlesAllRanges() {
        assertEquals("0 B", formatBytes(0L))
        assertEquals("0 B", formatBytes(-10L))
        assertEquals("512 B", formatBytes(512L))
        assertEquals("1.0 KB", formatBytes(1024L))
        assertEquals("1.5 MB", formatBytes((1.5 * 1024 * 1024).toLong()))
        assertEquals("2.0 GB", formatBytes(2L * 1024 * 1024 * 1024))
    }

    @Test
    fun formatDuration_handlesSecondsMinutesHours() {
        assertEquals("0:00", formatDuration(0L))
        assertEquals("0:00", formatDuration(-500L))
        assertEquals("0:45", formatDuration(45_000L))
        assertEquals("3:05", formatDuration(185_000L))
        assertEquals("1:02:09", formatDuration((3600 + 129) * 1000L))
    }
}
