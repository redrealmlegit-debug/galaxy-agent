package com.realm.galaxyagent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class AgentAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "GalaxyAgentA11y"

        @Volatile
        var instance: AgentAccessibilityService? = null
            private set

        private val _connectedFlow = MutableStateFlow(false)
        val connectedFlow: StateFlow<Boolean> = _connectedFlow.asStateFlow()

        fun isConnected(): Boolean = instance != null

        fun isEnabledInSettings(context: Context): Boolean {
            return try {
                val enabled = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: return false
                val target = ComponentName(context, AgentAccessibilityService::class.java)
                enabled.split(':').any { entry ->
                    ComponentName.unflattenFromString(entry) == target
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to query enabled accessibility services", e)
                false
            }
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _connectedFlow.value = true
        Log.i(TAG, "AccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (instance == null) {
            instance = this
            _connectedFlow.value = true
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "AccessibilityService interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Log.i(TAG, "AccessibilityService unbound")
        instance = null
        _connectedFlow.value = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        Log.i(TAG, "AccessibilityService destroyed")
        instance = null
        _connectedFlow.value = false
        super.onDestroy()
    }

    /** Returns the active window root, falling back to the top application window if needed. */
    fun getActiveRoot(): AccessibilityNodeInfo? {
        rootInActiveWindow?.let { return it }
        return try {
            windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive }?.root
                ?: windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }?.root
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read windows fallback", e)
            null
        }
    }

    /** Traverses the active window node tree into a bounded textual description. */
    fun readScreenNodes(maxChars: Int = 6000): String {
        val root = getActiveRoot() ?: return ""
        val sb = StringBuilder()
        var visited = 0
        try {
            traverse(root, sb, depth = 0, maxDepth = 30, maxNodes = 250, maxChars = maxChars) {
                visited++
                visited
            }
        } finally {
            safeRecycle(root)
        }
        return sb.toString()
    }

    private fun traverse(
        node: AccessibilityNodeInfo,
        sb: StringBuilder,
        depth: Int,
        maxDepth: Int,
        maxNodes: Int,
        maxChars: Int,
        nextCount: () -> Int
    ) {
        if (depth > maxDepth || sb.length >= maxChars) return
        if (nextCount() > maxNodes) return

        val text = node.text?.toString()?.trim() ?: ""
        val desc = node.contentDescription?.toString()?.trim() ?: ""
        val viewId = node.viewIdResourceName ?: ""
        val isEditable = node.isEditable
        if (text.isNotEmpty() || desc.isNotEmpty() || isEditable) {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            sb.append("Text=\"").append(text).append("\" ")
            if (desc.isNotEmpty()) sb.append("Desc=\"").append(desc).append("\" ")
            if (viewId.isNotEmpty()) sb.append("Id=\"").append(viewId.substringAfterLast('/')).append("\" ")
            if (isEditable) sb.append("Editable=true ")
            sb.append("Clickable=").append(node.isClickable).append(" ")
            sb.append("Bounds=[${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}]\n")
        }

        val count = node.childCount
        for (i in 0 until count) {
            if (sb.length >= maxChars) break
            val child = node.getChild(i) ?: continue
            try {
                traverse(child, sb, depth + 1, maxDepth, maxNodes, maxChars, nextCount)
            } finally {
                safeRecycle(child)
            }
        }
    }

    /** Dispatches a tap gesture and suspends until Android reports completion or cancellation. */
    suspend fun tapAt(x: Float, y: Float): Boolean {
        if (!x.isFinite() || !y.isFinite() || x < 0f || y < 0f) {
            Log.w(TAG, "Invalid tap coordinates: ($x, $y)")
            return false
        }
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 0.5f, y + 0.5f)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 60)
        return dispatchGestureSuspend(GestureDescription.Builder().addStroke(stroke).build(), "tap($x,$y)")
    }

    /** Dispatches a swipe gesture between two screen points. */
    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 300L): Boolean {
        if (!x1.isFinite() || !y1.isFinite() || !x2.isFinite() || !y2.isFinite()) {
            Log.w(TAG, "Invalid swipe coordinates: ($x1,$y1)->($x2,$y2)")
            return false
        }
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val clampedDuration = durationMs.coerceIn(50L, 2000L)
        val stroke = GestureDescription.StrokeDescription(path, 0, clampedDuration)
        return dispatchGestureSuspend(GestureDescription.Builder().addStroke(stroke).build(), "swipe")
    }

    /** Scrolls the active screen down (forward=true) or up (forward=false). */
    suspend fun scroll(forward: Boolean): Boolean {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels * 0.5f
        val topY = dm.heightPixels * 0.25f
        val bottomY = dm.heightPixels * 0.78f
        return if (forward) {
            swipe(cx, bottomY, cx, topY, 320L)
        } else {
            swipe(cx, topY, cx, bottomY, 320L)
        }
    }

    private suspend fun dispatchGestureSuspend(gesture: GestureDescription, label: String): Boolean {
        return suspendCancellableCoroutine { cont ->
            val resumed = AtomicBoolean(false)
            val callback = object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    Log.i(TAG, "Gesture completed: $label")
                    if (resumed.compareAndSet(false, true) && cont.isActive) {
                        cont.resume(true)
                    }
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    Log.w(TAG, "Gesture cancelled: $label")
                    if (resumed.compareAndSet(false, true) && cont.isActive) {
                        cont.resume(false)
                    }
                }
            }
            val dispatched = try {
                dispatchGesture(gesture, callback, mainHandler)
            } catch (e: Exception) {
                Log.e(TAG, "dispatchGesture threw for $label", e)
                false
            }
            if (!dispatched) {
                Log.w(TAG, "dispatchGesture returned false for $label (check canPerformGestures)")
                if (resumed.compareAndSet(false, true) && cont.isActive) {
                    cont.resume(false)
                }
            }
        }
    }

    /** Finds a node matching query by text or content description and clicks it (or its clickable parent). */
    fun findAndClickNode(query: String): Boolean {
        val needle = query.trim()
        if (needle.isEmpty()) return false
        val root = getActiveRoot() ?: return false
        return try {
            val match = findMatchingNode(root, needle, exact = true)
                ?: findMatchingNode(root, needle, exact = false)
                ?: return false
            try {
                clickNodeOrParent(match)
            } finally {
                if (match !== root) safeRecycle(match)
            }
        } finally {
            safeRecycle(root)
        }
    }

    private fun findMatchingNode(
        node: AccessibilityNodeInfo,
        needle: String,
        exact: Boolean,
        depth: Int = 0
    ): AccessibilityNodeInfo? {
        if (depth > 30) return null
        val text = node.text?.toString()?.trim() ?: ""
        val desc = node.contentDescription?.toString()?.trim() ?: ""
        val matches = if (exact) {
            text.equals(needle, ignoreCase = true) || desc.equals(needle, ignoreCase = true)
        } else {
            text.contains(needle, ignoreCase = true) || desc.contains(needle, ignoreCase = true)
        }
        if (matches) return node

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findMatchingNode(child, needle, exact, depth + 1)
            if (found != null) {
                if (found !== child) safeRecycle(child)
                return found
            }
            safeRecycle(child)
        }
        return null
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var hops = 0
        while (current != null && hops < 6) {
            if (current.isClickable && current.isEnabled) {
                val ok = current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                if (current !== node) safeRecycle(current)
                Log.i(TAG, "ACTION_CLICK result=$ok (hops=$hops)")
                return ok
            }
            val next = current.parent
            if (current !== node) safeRecycle(current)
            current = next
            hops++
        }
        if (current != null && current !== node) safeRecycle(current)
        return false
    }

    /** Injects text into the focused input node, accessibility-focused node, or first editable node. */
    fun setText(text: String): Boolean {
        val root = getActiveRoot() ?: run {
            Log.w(TAG, "setText failed: no active root window")
            return false
        }
        var target: AccessibilityNodeInfo? = null
        try {
            target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                ?: root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
                ?: findFirstEditable(root)
            if (target == null) {
                Log.w(TAG, "setText failed: no focused or editable node found")
                return false
            }
            val bundle = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, bundle)
            Log.i(TAG, "setText result=$ok")
            return ok
        } finally {
            if (target != null && target !== root) safeRecycle(target)
            safeRecycle(root)
        }
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo, depth: Int = 0): AccessibilityNodeInfo? {
        if (depth > 30) return null
        if (node.isEditable && node.isEnabled) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findFirstEditable(child, depth + 1)
            if (found != null) {
                if (found !== child) safeRecycle(child)
                return found
            }
            safeRecycle(child)
        }
        return null
    }

    fun performBack(): Boolean = runGlobal(GLOBAL_ACTION_BACK, "BACK")

    fun performHome(): Boolean = runGlobal(GLOBAL_ACTION_HOME, "HOME")

    fun performRecents(): Boolean = runGlobal(GLOBAL_ACTION_RECENTS, "RECENTS")

    fun performNotifications(): Boolean = runGlobal(GLOBAL_ACTION_NOTIFICATIONS, "NOTIFICATIONS")

    fun performQuickSettings(): Boolean = runGlobal(GLOBAL_ACTION_QUICK_SETTINGS, "QUICK_SETTINGS")

    fun performPowerDialog(): Boolean = runGlobal(GLOBAL_ACTION_POWER_DIALOG, "POWER_DIALOG")

    fun performToggleSplitScreen(): Boolean = runGlobal(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN, "SPLIT_SCREEN")

    fun performLockScreen(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return runGlobal(GLOBAL_ACTION_LOCK_SCREEN, "LOCK_SCREEN")
        }
        Log.w(TAG, "GLOBAL_ACTION_LOCK_SCREEN requires API 28+")
        return false
    }

    fun performTakeScreenshot(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return runGlobal(GLOBAL_ACTION_TAKE_SCREENSHOT, "TAKE_SCREENSHOT")
        }
        Log.w(TAG, "GLOBAL_ACTION_TAKE_SCREENSHOT requires API 28+")
        return false
    }

    private fun runGlobal(action: Int, name: String): Boolean {
        val ok = try {
            performGlobalAction(action)
        } catch (e: Exception) {
            Log.e(TAG, "Global action $name threw", e)
            false
        }
        Log.i(TAG, "Global action $name result=$ok")
        return ok
    }

    private fun safeRecycle(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            try {
                @Suppress("DEPRECATION")
                node.recycle()
            } catch (_: Exception) {
                // Already recycled by framework.
            }
        }
    }
}
