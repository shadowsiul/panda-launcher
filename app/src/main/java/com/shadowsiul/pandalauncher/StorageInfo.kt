package com.shadowsiul.pandalauncher

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import java.io.File
import java.util.Locale
import java.util.UUID

data class StorageInfo(
    val usedBytes: Long,
    val totalBytes: Long,
    val label: String = "Internal"
) {
    val freeBytes: Long get() = totalBytes - usedBytes
    val usedPercent: Int
        get() = if (totalBytes == 0L) 0 else ((usedBytes * 100) / totalBytes).toInt()

    companion object {
        data class DeviceStorage(
            val internal: StorageInfo,
            val sdCard: StorageInfo?
        )

        fun loadAll(context: Context): DeviceStorage {
            val appContext = context.applicationContext
            return DeviceStorage(
                internal = loadInternal(appContext),
                sdCard = loadSdCard(appContext)
            )
        }

        fun load(context: Context): StorageInfo = loadAll(context).internal

        private fun loadInternal(context: Context): StorageInfo {
            // StorageStatsManager reports the same totals as Settings > Storage
            // (whole device, e.g. 128 GB), not just the /data partition.
            try {
                val statsManager = context.getSystemService(StorageStatsManager::class.java)
                if (statsManager != null) {
                    val total = statsManager.getTotalBytes(StorageManager.UUID_DEFAULT)
                    val free = statsManager.getFreeBytes(StorageManager.UUID_DEFAULT)
                    if (total > 0L) {
                        return StorageInfo(usedBytes = total - free, totalBytes = total, label = "Internal")
                    }
                }
            } catch (_: Exception) {
                // fall back to StatFs below
            }
            val stats = StatFs(Environment.getDataDirectory().absolutePath)
            val total = stats.totalBytes
            val free = stats.availableBytes
            return StorageInfo(
                usedBytes = total - free,
                totalBytes = total,
                label = "Internal"
            )
        }

        private fun loadSdCard(context: Context): StorageInfo? {
            loadSdCardFromVolumes(context)?.let { return it }
            return loadSdCardFromFilesDirs(context)
        }

        private fun loadSdCardFromVolumes(context: Context): StorageInfo? {
            val storageManager = context.getSystemService(StorageManager::class.java) ?: return null

            for (volume in storageManager.storageVolumes) {
                if (volume.isPrimary) continue
                if (!isMounted(volume.state)) continue
                // Prefer removable cards; still allow non-primary mounted volumes
                // (some OEMs report SD oddly).
                if (!volume.isRemovable && volume.isEmulated) continue

                val label = volume.getDescription(context) ?: "SD card"
                fromStatsManager(context, volume, label)?.let { return it }
                fromPath(volumePath(volume), label)?.let { return it }
            }
            return null
        }

        private fun loadSdCardFromFilesDirs(context: Context): StorageInfo? {
            val dirs = context.getExternalFilesDirs(null) ?: return null
            if (dirs.size < 2) return null
            val sdFilesDir = dirs[1] ?: return null

            // .../Android/data/<pkg>/files -> volume root
            var root: File = sdFilesDir
            repeat(4) {
                root = root.parentFile ?: return null
            }

            return fromPath(root.absolutePath, "SD card")
        }

        private fun fromStatsManager(
            context: Context,
            volume: StorageVolume,
            label: String
        ): StorageInfo? {
            val statsManager = context.getSystemService(StorageStatsManager::class.java) ?: return null
            val uuidString = volume.uuid ?: return null
            val uuid = try {
                UUID.fromString(uuidString)
            } catch (_: Exception) {
                return null
            }

            return try {
                val total = statsManager.getTotalBytes(uuid)
                if (total <= 0L) return null
                val free = statsManager.getFreeBytes(uuid)
                StorageInfo(
                    usedBytes = total - free,
                    totalBytes = total,
                    label = label
                )
            } catch (_: Exception) {
                null
            }
        }

        private fun fromPath(path: String?, label: String): StorageInfo? {
            if (path.isNullOrBlank()) return null
            return try {
                val stats = StatFs(path)
                val total = stats.totalBytes
                if (total <= 0L) return null
                val free = stats.availableBytes
                StorageInfo(
                    usedBytes = total - free,
                    totalBytes = total,
                    label = label
                )
            } catch (_: Exception) {
                null
            }
        }

        private fun isMounted(state: String?): Boolean {
            return state == Environment.MEDIA_MOUNTED ||
                state == Environment.MEDIA_MOUNTED_READ_ONLY
        }

        private fun volumePath(volume: StorageVolume): String? {
            if (Build.VERSION.SDK_INT >= 30) {
                volume.directory?.absolutePath?.let { return it }
            }
            return try {
                val method = volume.javaClass.getMethod("getPath")
                method.invoke(volume) as? String
            } catch (_: Exception) {
                null
            }
        }

        fun formatBytes(bytes: Long): String {
            // Decimal GB, same as Android Settings and the size printed on the box.
            val gb = bytes / 1_000_000_000.0
            return String.format(Locale.US, "%.1f GB", gb)
        }
    }
}
