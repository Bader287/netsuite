package com.netfusionmax.android.engine

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.os.Process
import com.netfusionmax.android.model.QuotaSummary
import java.util.Calendar

/**
 * Reads today's Wi-Fi vs. 4G/5G cellular data consumption (total and per-app UID)
 * using Android's official [NetworkStatsManager].
 */
class QuotaFupManager(private val context: Context) {

    fun hasUsageStatsPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    @Suppress("DEPRECATION")
    fun readTodayQuota(): QuotaSummary {
        if (!hasUsageStatsPermission()) {
            return QuotaSummary(hasUsagePermission = false)
        }

        val statsManager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val startOfDay = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val now = System.currentTimeMillis()

        val perUidWifi = mutableMapOf<Int, Long>()
        val perUidCell = mutableMapOf<Int, Long>()
        var totalWifi = 0L
        var totalCell = 0L

        runCatching {
            val stats = statsManager.querySummary(ConnectivityManager.TYPE_WIFI, "", startOfDay, now)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                val bytes = bucket.rxBytes + bucket.txBytes
                totalWifi += bytes
                perUidWifi[bucket.uid] = (perUidWifi[bucket.uid] ?: 0L) + bytes
            }
            stats.close()
        }

        runCatching {
            val stats = statsManager.querySummary(ConnectivityManager.TYPE_MOBILE, null, startOfDay, now)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                val bytes = bucket.rxBytes + bucket.txBytes
                totalCell += bytes
                perUidCell[bucket.uid] = (perUidCell[bucket.uid] ?: 0L) + bytes
            }
            stats.close()
        }

        return QuotaSummary(
            hasUsagePermission = true,
            wifiBytesToday = totalWifi,
            cellularBytesToday = totalCell,
            perUidWifiBytes = perUidWifi,
            perUidCellularBytes = perUidCell
        )
    }

    companion object {
        fun formatBytes(bytes: Long): String {
            if (bytes < 1024L) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return String.format("%.1f KB", kb)
            val mb = kb / 1024.0
            if (mb < 1024.0) return String.format("%.1f MB", mb)
            val gb = mb / 1024.0
            return String.format("%.2f GB", gb)
        }
    }
}
