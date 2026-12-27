package com.hieu.edgegesture.action

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Process

data class AppEntry(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
    val lastTimeUsed: Long = 0L,
)

/** Reads foreground and recent app history via UsageStatsManager (not Accessibility). */
object UsageStatsHelper {

    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun getCurrentForegroundPackage(context: Context, windowMs: Long = 30 * 60_000L): String? {
        if (!hasUsageAccess(context)) return null
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val now = System.currentTimeMillis()
        val events = runCatching { usm.queryEvents(now - windowMs, now) }.getOrNull() ?: return null
        val event = UsageEvents.Event()
        var latestPkg: String? = null
        var latestTs = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            @Suppress("DEPRECATION")
            val isResumed = event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            if (isResumed && event.timeStamp >= latestTs) {
                latestTs = event.timeStamp
                latestPkg = event.packageName
            }
        }
        return latestPkg
    }

    fun getRecentLaunchableApps(context: Context, limit: Int = 8): List<AppEntry> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        if (!hasUsageAccess(context)) {
            return getAllInstalledLaunchableApps(context).take(limit)
        }
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyList()
        val now = System.currentTimeMillis()
        val stats = runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 24 * 60 * 60 * 1000L, now)
        }.getOrNull().orEmpty()

        val sortedPackages = stats
            .asSequence()
            .filter { it.packageName != selfPkg && it.lastTimeUsed > 0L }
            .sortedByDescending { it.lastTimeUsed }
            .distinctBy { it.packageName }

        val results = mutableListOf<AppEntry>()
        for (item in sortedPackages) {
            if (pm.getLaunchIntentForPackage(item.packageName) == null) continue
            val appInfo = runCatching {
                pm.getApplicationInfo(item.packageName, PackageManager.ApplicationInfoFlags.of(0))
            }.getOrNull() ?: continue
            val label = pm.getApplicationLabel(appInfo).toString()
            val icon = runCatching { pm.getApplicationIcon(appInfo) }.getOrNull()
            results.add(AppEntry(item.packageName, label, icon, item.lastTimeUsed))
            if (results.size >= limit) break
        }
        return results
    }

    fun getAllInstalledLaunchableApps(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0))
        return resolved
            .asSequence()
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == selfPkg) return@mapNotNull null
                val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg)
                val icon = runCatching { info.loadIcon(pm) }.getOrNull()
                AppEntry(pkg, label, icon)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
            .toList()
    }
}
