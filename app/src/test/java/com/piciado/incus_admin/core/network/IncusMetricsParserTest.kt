package com.piciado.incus_admin.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class IncusMetricsParserTest {

    @Test
    fun `parses incus filesystem and memory metrics per project and instance`() {
        val raw = """
            # HELP incus_filesystem_avail_bytes Available space in bytes for non-root user
            # TYPE incus_filesystem_avail_bytes gauge
            incus_filesystem_avail_bytes{device="/dev/sda2",fstype="ext4",mountpoint="/",name="nodered",project="default",type="virtual-machine"} 7000000000
            incus_filesystem_free_bytes{device="/dev/sda2",fstype="ext4",mountpoint="/",name="nodered",project="default",type="virtual-machine"} 7500000000
            incus_filesystem_size_bytes{device="/dev/sda2",fstype="ext4",mountpoint="/",name="nodered",project="default",type="virtual-machine"} 10000000000
            incus_filesystem_free_bytes{device="tmpfs",fstype="tmpfs",mountpoint="/run",name="nodered",project="default",type="virtual-machine"} 500000000
            incus_filesystem_size_bytes{device="tmpfs",fstype="tmpfs",mountpoint="/run",name="nodered",project="default",type="virtual-machine"} 500000000
            incus_filesystem_free_bytes{device="/dev/sdb1",fstype="ext4",mountpoint="/data",name="nodered",project="default",type="virtual-machine"} 2000000000
            incus_filesystem_size_bytes{device="/dev/sdb1",fstype="ext4",mountpoint="/data",name="nodered",project="default",type="virtual-machine"} 5000000000
            incus_filesystem_free_bytes{device="/dev/sda2",fstype="ext4",mountpoint="/",name="nodered",project="prod",type="virtual-machine"} 1000000000
            incus_filesystem_size_bytes{device="/dev/sda2",fstype="ext4",mountpoint="/",name="nodered",project="prod",type="virtual-machine"} 5000000000
            incus_memory_MemTotal_bytes{name="nodered",project="default",type="virtual-machine"} 2147483648
            incus_memory_MemFree_bytes{name="nodered",project="default",type="virtual-machine"} 1073741824
            incus_memory_Cached_bytes{name="nodered",project="default",type="virtual-machine"} 268435456
        """.trimIndent()

        val parsed = IncusMetricsParser.parse(raw)

        val defaultNodeRed = parsed[InstanceMetricKey(project = "default", name = "nodered")]
        assertNotNull(defaultNodeRed)
        val rootFs = defaultNodeRed!!.rootFilesystem
        assertNotNull(rootFs)
        assertEquals("/", rootFs!!.mountpoint)
        assertEquals(10_000_000_000L, rootFs.totalBytes)
        assertEquals(7_500_000_000L, rootFs.freeBytes)
        assertEquals(2_500_000_000L, rootFs.usedBytes)

        assertEquals(1, defaultNodeRed.otherFilesystems.size)
        assertEquals("/data", defaultNodeRed.otherFilesystems.first().mountpoint)
        assertEquals(3_000_000_000L, defaultNodeRed.otherFilesystems.first().usedBytes)

        val mem = defaultNodeRed.memory
        assertNotNull(mem)
        assertEquals(2_147_483_648L, mem!!.totalBytes)
        assertEquals(1_073_741_824L, mem.usedBytes)

        val prodNodeRed = parsed[InstanceMetricKey(project = "prod", name = "nodered")]
        assertNotNull(prodNodeRed)
        assertEquals(4_000_000_000L, prodNodeRed!!.rootFilesystem!!.usedBytes)
    }

    @Test
    fun `supports scientific notation lxd prefix and avail fallback`() {
        val raw = """
            lxd_filesystem_avail_bytes{device="/dev/vda1",fstype="xfs",mountpoint="/",name="pihole1",project="default"} 4e+09
            lxd_filesystem_size_bytes{device="/dev/vda1",fstype="xfs",mountpoint="/",name="pihole1",project="default"} 1e+10
            incus_filesystem_size_bytes{device="tmpfs",fstype="tmpfs",mountpoint="/tmp",name="no-root",project="default"} 1000
            incus_filesystem_free_bytes{device="tmpfs",fstype="tmpfs",mountpoint="/tmp",name="no-root",project="default"} 500
        """.trimIndent()

        val parsed = IncusMetricsParser.parse(raw)

        val pihole = parsed[InstanceMetricKey(project = "default", name = "pihole1")]
        assertNotNull(pihole)
        assertEquals(10_000_000_000L, pihole!!.rootFilesystem!!.totalBytes)
        assertEquals(6_000_000_000L, pihole.rootFilesystem!!.usedBytes)

        val noRoot = parsed[InstanceMetricKey(project = "default", name = "no-root")]
        assertNull(noRoot)
    }
}
