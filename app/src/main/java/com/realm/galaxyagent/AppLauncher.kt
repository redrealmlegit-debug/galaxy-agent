package com.realm.galaxyagent

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

class AppLauncher(private val context: Context) {

    private var labelCache: Map<String, String>? = null

    /** Builds a cached label -> package map from launchable activities. */
    private fun buildCache(): Map<String, String> {
        labelCache?.let { return it }
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = pm.queryIntentActivities(intent, 0)
        val result = mutableMapOf<String, String>()
        for (ri: ResolveInfo in matches) {
            val pkg = ri.activityInfo.packageName
            val label = ri.loadLabel(pm).toString()
            if (label.isEmpty()) continue
            val existing = result[label]
            when {
                existing == null -> result[label] = pkg
                pkg.contains("intelligence") && existing?.contains("intelligence") != true -> Unit
                existing?.contains("intelligence") == true && !pkg.contains("intelligence") -> result[label] = pkg
            }
        }
        labelCache = result
        return result
    }

    /** Launches the app best matching query by label, returning true on success. */
    fun openApp(query: String): Boolean {
        val cache = buildCache()
        var pkg: String? = cache[query]
        if (pkg == null) {
            pkg = cache.keys.firstOrNull { it.contains(query, ignoreCase = true) }
                ?.let { cache[it] }
        }
        if (pkg != null) {
            val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            context.startActivity(intent)
            return true
        }
        return fallbackFinder(query)
    }

    /** Launches Samsung Finder and types query into its search field via the accessibility service. */
    private fun fallbackFinder(query: String): Boolean {
        val finder = Intent(Intent.ACTION_MAIN).apply {
            `package` = "com.samsung.android.app.galaxyfinder"
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        try {
            context.startActivity(finder)
        } catch (e: Exception) {
            return false
        }
        if (!waitForFocus()) return false
        return AgentAccessibilityService.instance?.setText(query) ?: false
    }

    /** Polls until an editable node is focused, up to 5 seconds. */
    private fun waitForFocus(): Boolean {
        val deadline = SystemClock.elapsedRealtime() + 5000
        while (SystemClock.elapsedRealtime() < deadline) {
            val svc = AgentAccessibilityService.instance
            if (svc == null) {
                SystemClock.sleep(100)
                continue
            }
            val root = svc.rootInActiveWindow
            if (root == null) {
                SystemClock.sleep(100)
                continue
            }
            var focused: AccessibilityNodeInfo? = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (focused == null) focused = root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
            if (focused != null) {
                focused.recycle()
                return true
            }
            root.recycle()
            SystemClock.sleep(100)
        }
        return false
    }
}
