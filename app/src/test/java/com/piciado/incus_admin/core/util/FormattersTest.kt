package com.piciado.incus_admin.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

class FormattersTest {

    @Test
    fun `formatBytes formats sizes cleanly`() {
        assertEquals("-", Formatters.formatBytes(null))
        assertEquals("-", Formatters.formatBytes(-1L))
        assertEquals("0 B", Formatters.formatBytes(0L))
        assertEquals("512 B", Formatters.formatBytes(512L))
        assertEquals("1 KiB", Formatters.formatBytes(1024L))
        assertEquals("1.5 GiB", Formatters.formatBytes((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun `formatCpuSeconds formats nanoseconds`() {
        assertEquals("-", Formatters.formatCpuSeconds(null))
        assertEquals("-", Formatters.formatCpuSeconds(0L))
        assertEquals("12.5 s", Formatters.formatCpuSeconds(12_500_000_000L))
        assertEquals("2 min", Formatters.formatCpuSeconds(120_000_000_000L))
    }

    @Test
    fun `formatIsoDate handles zero dates gracefully`() {
        assertEquals("-", Formatters.formatIsoDate(null))
        assertEquals("-", Formatters.formatIsoDate("0001-01-01T00:00:00Z"))
    }
}
