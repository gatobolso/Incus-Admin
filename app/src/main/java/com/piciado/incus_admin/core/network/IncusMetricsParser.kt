package com.piciado.incus_admin.core.network

import kotlin.math.roundToLong

data class InstanceMetricKey(
    val project: String,
    val name: String
)

data class FilesystemMetric(
    val device: String,
    val mountpoint: String,
    val fstype: String,
    val totalBytes: Long,
    val freeBytes: Long
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceIn(0L, totalBytes)
}

data class MemoryMetric(
    val totalBytes: Long,
    val freeBytes: Long,
    val cachedBytes: Long
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceIn(0L, totalBytes)
}

data class InstanceMetrics(
    val rootFilesystem: FilesystemMetric? = null,
    val otherFilesystems: List<FilesystemMetric> = emptyList(),
    val memory: MemoryMetric? = null
)

object IncusMetricsParser {

    private data class FsKey(
        val device: String,
        val mountpoint: String
    )

    private class FsAccumulator(
        val device: String,
        val mountpoint: String,
        var fstype: String = "",
        var sizeBytes: Long? = null,
        var freeBytes: Long? = null,
        var availBytes: Long? = null
    )

    private class MemAccumulator(
        var totalBytes: Long? = null,
        var freeBytes: Long? = null,
        var cachedBytes: Long? = null
    )

    private val IGNORED_FALLBACK_FSTYPES = setOf(
        "tmpfs",
        "devtmpfs",
        "squashfs",
        "proc",
        "sysfs",
        "cgroup",
        "cgroup2",
        "vfat",
        "efivarfs"
    )

    private const val KIND_FS_SIZE = 1
    private const val KIND_FS_FREE = 2
    private const val KIND_FS_AVAIL = 3
    private const val KIND_MEM_TOTAL = 4
    private const val KIND_MEM_FREE = 5
    private const val KIND_MEM_CACHED = 6

    fun parse(metricsText: String): Map<InstanceMetricKey, InstanceMetrics> {
        if (metricsText.isBlank()) return emptyMap()

        val fsByInstance = HashMap<InstanceMetricKey, HashMap<FsKey, FsAccumulator>>()
        val memByInstance = HashMap<InstanceMetricKey, MemAccumulator>()

        for (rawLine in metricsText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith('#')) continue

            val braceStart = line.indexOf('{')
            if (braceStart <= 0) continue

            val metricName = line.substring(0, braceStart).trim()
            val kind = classifyMetric(metricName)
            if (kind == 0) continue

            val parsedSample = parseLabelsAndValue(line, braceStart) ?: continue
            val (labels, value) = parsedSample

            val instanceName = labels["name"].orEmpty()
            if (instanceName.isBlank()) continue
            val project = labels["project"].orEmpty().ifBlank { "default" }
            val instanceKey = InstanceMetricKey(project = project, name = instanceName)

            when (kind) {
                KIND_FS_SIZE, KIND_FS_FREE, KIND_FS_AVAIL -> {
                    val device = labels["device"].orEmpty()
                    val mountpoint = labels["mountpoint"].orEmpty()
                    val fstype = labels["fstype"].orEmpty()
                    val fsMap = fsByInstance.getOrPut(instanceKey) { HashMap() }
                    val acc = fsMap.getOrPut(FsKey(device, mountpoint)) {
                        FsAccumulator(device = device, mountpoint = mountpoint)
                    }
                    if (fstype.isNotBlank()) acc.fstype = fstype
                    when (kind) {
                        KIND_FS_SIZE -> acc.sizeBytes = value
                        KIND_FS_FREE -> acc.freeBytes = value
                        KIND_FS_AVAIL -> acc.availBytes = value
                    }
                }
                KIND_MEM_TOTAL -> {
                    memByInstance.getOrPut(instanceKey) { MemAccumulator() }.totalBytes = value
                }
                KIND_MEM_FREE -> {
                    memByInstance.getOrPut(instanceKey) { MemAccumulator() }.freeBytes = value
                }
                KIND_MEM_CACHED -> {
                    memByInstance.getOrPut(instanceKey) { MemAccumulator() }.cachedBytes = value
                }
            }
        }

        val allKeys = HashSet<InstanceMetricKey>().apply {
            addAll(fsByInstance.keys)
            addAll(memByInstance.keys)
        }

        val result = HashMap<InstanceMetricKey, InstanceMetrics>(allKeys.size)
        for (key in allKeys) {
            val validFilesystems = fsByInstance[key]?.values
                ?.mapNotNull { acc ->
                    val total = acc.sizeBytes ?: return@mapNotNull null
                    val free = acc.freeBytes ?: acc.availBytes ?: return@mapNotNull null
                    if (total <= 0L) return@mapNotNull null
                    FilesystemMetric(
                        device = acc.device,
                        mountpoint = acc.mountpoint,
                        fstype = acc.fstype,
                        totalBytes = total,
                        freeBytes = free.coerceIn(0L, total)
                    )
                }
                .orEmpty()

            val rootFs = validFilesystems.firstOrNull { it.mountpoint == "/" }
                ?: validFilesystems
                    .filter { it.fstype.lowercase() !in IGNORED_FALLBACK_FSTYPES }
                    .maxByOrNull { it.totalBytes }

            val otherFs = validFilesystems
                .filter { fs ->
                    fs !== rootFs && fs.fstype.lowercase() !in IGNORED_FALLBACK_FSTYPES
                }
                .sortedWith(compareBy<FilesystemMetric> { it.mountpoint }.thenBy { it.device })

            val memAcc = memByInstance[key]
            val memory = if (
                memAcc != null &&
                memAcc.totalBytes != null &&
                memAcc.freeBytes != null &&
                memAcc.totalBytes!! > 0L &&
                memAcc.freeBytes!! <= memAcc.totalBytes!!
            ) {
                MemoryMetric(
                    totalBytes = memAcc.totalBytes!!,
                    freeBytes = memAcc.freeBytes!!.coerceAtLeast(0L),
                    cachedBytes = (memAcc.cachedBytes ?: 0L).coerceIn(0L, memAcc.totalBytes!!)
                )
            } else {
                null
            }

            if (rootFs != null || otherFs.isNotEmpty() || memory != null) {
                result[key] = InstanceMetrics(
                    rootFilesystem = rootFs,
                    otherFilesystems = otherFs,
                    memory = memory
                )
            }
        }

        return result
    }

    private fun classifyMetric(name: String): Int = when (name) {
        "incus_filesystem_size_bytes", "lxd_filesystem_size_bytes" -> KIND_FS_SIZE
        "incus_filesystem_free_bytes", "lxd_filesystem_free_bytes" -> KIND_FS_FREE
        "incus_filesystem_avail_bytes", "lxd_filesystem_avail_bytes" -> KIND_FS_AVAIL
        "incus_memory_MemTotal_bytes", "lxd_memory_MemTotal_bytes" -> KIND_MEM_TOTAL
        "incus_memory_MemFree_bytes", "lxd_memory_MemFree_bytes" -> KIND_MEM_FREE
        "incus_memory_Cached_bytes", "lxd_memory_Cached_bytes" -> KIND_MEM_CACHED
        else -> 0
    }

    private fun parseLabelsAndValue(line: String, braceStart: Int): Pair<Map<String, String>, Long>? {
        val labels = HashMap<String, String>()
        var i = braceStart + 1
        val n = line.length

        while (i < n) {
            while (i < n && (line[i] == ' ' || line[i] == '\t' || line[i] == ',')) i++
            if (i >= n) return null
            if (line[i] == '}') {
                i++
                break
            }

            val keyStart = i
            while (i < n && line[i] != '=' && line[i] != '}') i++
            if (i >= n || line[i] != '=') return null
            val key = line.substring(keyStart, i).trim()
            i++ // skip '='

            while (i < n && line[i] == ' ') i++
            if (i >= n || line[i] != '"') return null
            i++ // skip opening '"'

            val valueBuilder = StringBuilder()
            var closed = false
            while (i < n) {
                val ch = line[i]
                if (ch == '\\' && i + 1 < n) {
                    val next = line[i + 1]
                    when (next) {
                        '\\' -> valueBuilder.append('\\')
                        '"' -> valueBuilder.append('"')
                        'n' -> valueBuilder.append('\n')
                        else -> valueBuilder.append(next)
                    }
                    i += 2
                } else if (ch == '"') {
                    closed = true
                    i++
                    break
                } else {
                    valueBuilder.append(ch)
                    i++
                }
            }
            if (!closed) return null
            if (key.isNotEmpty()) {
                labels[key] = valueBuilder.toString()
            }
        }

        if (i > n) return null
        val rest = line.substring(i).trim()
        if (rest.isEmpty()) return null
        val numToken = rest.substringBefore(' ').substringBefore('\t')
        val doubleVal = numToken.toDoubleOrNull() ?: return null
        if (doubleVal.isNaN() || doubleVal.isInfinite() || doubleVal < 0.0) return null
        return labels to doubleVal.roundToLong()
    }
}
