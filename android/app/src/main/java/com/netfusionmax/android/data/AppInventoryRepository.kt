package com.netfusionmax.android.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import com.netfusionmax.android.model.InstalledAppItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AppInventoryRepository(private val context: Context) {

    suspend fun loadLaunchableApps(
        perUidWifi: Map<Int, Long> = emptyMap(),
        perUidCell: Map<Int, Long> = emptyMap()
    ): List<InstalledAppItem> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(mainIntent, 0)
        val seen = HashSet<String>()

        resolved.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == context.packageName || !seen.add(pkg)) return@mapNotNull null
            val appInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return@mapNotNull null
            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(pkg)
            val icon = runCatching { pm.getApplicationIcon(appInfo) }.getOrNull()
            val isGame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appInfo.category == ApplicationInfo.CATEGORY_GAME
            } else {
                @Suppress("DEPRECATION")
                (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0
            } || pkg.contains("game", ignoreCase = true) ||
                pkg.contains("riot", ignoreCase = true) ||
                pkg.contains("supercell", ignoreCase = true) ||
                pkg.contains("pubg", ignoreCase = true)

            InstalledAppItem(
                packageName = pkg,
                appName = label,
                uid = appInfo.uid,
                isGame = isGame,
                icon = icon,
                wifiBytesToday = perUidWifi[appInfo.uid] ?: 0L,
                cellularBytesToday = perUidCell[appInfo.uid] ?: 0L
            )
        }.sortedBy { it.appName.lowercase() }
    }
}
