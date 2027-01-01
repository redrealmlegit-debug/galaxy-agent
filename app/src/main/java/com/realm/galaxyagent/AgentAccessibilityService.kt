package com.realm.galaxyagent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Base64
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

enum class SwitchStatus { TOGGLED, ALREADY_SET, NOT_FOUND, FAILED }

data class SwitchToggleResult(
    val status: SwitchStatus,
    val message: String,
    val isOnAfter: Boolean? = null
)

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
    private val screenshotExecutor = Executors.newSingleThreadExecutor()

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
        screenshotExecutor.shutdownNow()
        super.onDestroy()
    }

    /** Returns the foreground package name if available. */
    fun activePackageName(): String {
        val root = getActiveRoot() ?: return ""
        return try {
            root.packageName?.toString() ?: ""
        } finally {
            safeRecycle(root)
        }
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

    /** Traverses the active window node tree into a bounded textual description for the LLM. */
    fun readScreenNodes(maxChars: Int = 9000): String {
        val root = getActiveRoot() ?: return ""
        val sb = StringBuilder()
        var visited = 0
        try {
            val pkg = root.packageName?.toString() ?: ""
            if (pkg.isNotEmpty()) sb.append("Package=\"").append(pkg).append("\"\n")
            traverse(root, sb, depth = 0, maxDepth = 34, maxNodes = 360, maxChars = maxChars) {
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
        val hint = node.hintText?.toString()?.trim() ?: ""
        val stateDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            node.stateDescription?.toString()?.trim() ?: ""
        } else ""
        val viewId = node.viewIdResourceName ?: ""
        val isEditable = node.isEditable
        val isCheckable = node.isCheckable
        val isChecked = node.isChecked
        val isLongClickable = node.isLongClickable
        val isSelected = node.isSelected
        val cls = node.className?.toString()?.substringAfterLast('.') ?: ""

        val interesting = text.isNotEmpty() || desc.isNotEmpty() || hint.isNotEmpty() ||
            isEditable || isCheckable || isLongClickable || isSelected ||
            (node.isClickable && viewId.isNotEmpty())

        if (interesting) {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            if (bounds.width() > 0 && bounds.height() > 0) {
                val cx = (bounds.left + bounds.right) / 2
                val cy = (bounds.top + bounds.bottom) / 2
                if (cls.isNotEmpty()) sb.append(cls).append(' ')
                if (text.isNotEmpty()) sb.append("Text=\"").append(text).append("\" ")
                if (desc.isNotEmpty()) sb.append("Desc=\"").append(desc).append("\" ")
                if (hint.isNotEmpty()) sb.append("Hint=\"").append(hint).append("\" ")
                if (stateDesc.isNotEmpty()) sb.append("State=\"").append(stateDesc).append("\" ")
                if (viewId.isNotEmpty()) sb.append("Id=\"").append(viewId.substringAfterLast('/')).append("\" ")
                if (isEditable) sb.append("Editable=true ")
                if (isCheckable) sb.append("Checked=").append(isChecked).append(' ')
                if (isSelected) sb.append("Selected=true ")
                if (isLongClickable) sb.append("LongClick=true ")
                sb.append("Click=").append(node.isClickable).append(' ')
                sb.append("Center=($cx,$cy) Bounds=[${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}]\n")
            }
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

    /** Captures a downscaled JPEG screenshot encoded as Base64 (API 30+). Returns null on failure/older OS. */
    suspend fun takeScreenshotBase64(maxWidth: Int = 720, quality: Int = 58): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Log.w(TAG, "takeScreenshotBase64 requires API 30+")
            return null
        }
        return suspendCancellableCoroutine { cont ->
            val resumed = AtomicBoolean(false)
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    screenshotExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            var hwBitmap: Bitmap? = null
                            var swBitmap: Bitmap? = null
                            var scaled: Bitmap? = null
                            try {
                                val buffer = screenshot.hardwareBuffer
                                val colorSpace = screenshot.colorSpace
                                hwBitmap = Bitmap.wrapHardwareBuffer(buffer, colorSpace)
                                buffer.close()
                                if (hwBitmap == null) {
                                    if (resumed.compareAndSet(false, true) && cont.isActive) cont.resume(null)
                                    return
                                }
                                swBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                val targetBmp = if (swBitmap.width > maxWidth) {
                                    val ratio = maxWidth.toFloat() / swBitmap.width.toFloat()
                                    val h = (swBitmap.height * ratio).toInt().coerceAtLeast(1)
                                    scaled = Bitmap.createScaledBitmap(swBitmap, maxWidth, h, true)
                                    scaled
                                } else {
                                    swBitmap
                                }
                                val out = ByteArrayOutputStream()
                                targetBmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
                                val encoded = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                                if (resumed.compareAndSet(false, true) && cont.isActive) {
                                    cont.resume(encoded)
                                }
                            } catch (e: Exception) {
                                Log.e(TAG, "Screenshot encoding failed", e)
                                if (resumed.compareAndSet(false, true) && cont.isActive) {
                                    cont.resume(null)
                                }
                            } finally {
                                scaled?.recycle()
                                if (swBitmap !== scaled) swBitmap?.recycle()
                                hwBitmap?.recycle()
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            Log.w(TAG, "takeScreenshot failed with errorCode=$errorCode")
                            if (resumed.compareAndSet(false, true) && cont.isActive) {
                                cont.resume(null)
                            }
                        }
                    }
                )
            } catch (e: Exception) {
                Log.e(TAG, "takeScreenshot threw", e)
                if (resumed.compareAndSet(false, true) && cont.isActive) {
                    cont.resume(null)
                }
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

    /** Dispatches a long-press gesture (default 700ms) for multi-select, context menus, and drag handles. */
    suspend fun longPressAt(x: Float, y: Float, durationMs: Long = 700L): Boolean {
        if (!x.isFinite() || !y.isFinite() || x < 0f || y < 0f) {
            Log.w(TAG, "Invalid long-press coordinates: ($x, $y)")
            return false
        }
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 0.5f, y + 0.5f)
        }
        val clamped = durationMs.coerceIn(450L, 2500L)
        val stroke = GestureDescription.StrokeDescription(path, 0, clamped)
        return dispatchGestureSuspend(GestureDescription.Builder().addStroke(stroke).build(), "longPress($x,$y,${clamped}ms)")
    }

    /** Long-clicks a matching node using ACTION_LONG_CLICK or a center-point gesture fallback. */
    suspend fun longClickNode(query: String): Boolean {
        val needle = query.trim()
        if (needle.isEmpty()) return false
        val root = getActiveRoot() ?: return false
        var match: AccessibilityNodeInfo? = null
        var centerX = -1f
        var centerY = -1f
        val actionOk = try {
            match = findMatchingNode(root, needle, exact = true, skipEditable = false)
                ?: findMatchingNode(root, needle, exact = false, skipEditable = false)
            if (match == null) return false
            val bounds = Rect()
            match.getBoundsInScreen(bounds)
            if (bounds.width() > 0 && bounds.height() > 0) {
                centerX = (bounds.left + bounds.right) * 0.5f
                centerY = (bounds.top + bounds.bottom) * 0.5f
            }
            var cur: AccessibilityNodeInfo? = match
            var ok = false
            var hops = 0
            while (cur != null && hops < 5) {
                if (cur.isLongClickable && cur.isEnabled) {
                    ok = cur.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
                    if (cur !== match && cur !== root) safeRecycle(cur)
                    break
                }
                val next = cur.parent
                if (cur !== match && cur !== root) safeRecycle(cur)
                cur = next
                hops++
            }
            ok
        } finally {
            if (match != null && match !== root) safeRecycle(match)
            safeRecycle(root)
        }
        if (actionOk) return true
        return if (centerX >= 0f && centerY >= 0f) {
            longPressAt(centerX, centerY, 720L)
        } else {
            false
        }
    }

    /** Opens the three-dot overflow / More options menu common in Samsung One UI and Android apps. */
    fun openMoreMenu(): Boolean {
        return findAndClickAny(
            listOf(
                "More options",
                "More",
                "more_button",
                "more_options",
                "sesl_more_menu",
                "menu_more",
                "overflow",
                "Options"
            ),
            skipEditable = true
        )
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

    /** Long-presses at (x1,y1) then smoothly drags to (x2,y2) — ideal for bulk photo selection in Gallery. */
    suspend fun drag(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        holdMs: Long = 550L,
        moveMs: Long = 650L
    ): Boolean {
        return dragWaypoints(listOf(x1 to y1, x2 to y2), holdMs = holdMs, segmentMs = moveMs)
    }

    /** Chains a stationary hold at the first waypoint followed by smooth continuous drags through every waypoint. */
    suspend fun dragWaypoints(
        points: List<Pair<Float, Float>>,
        holdMs: Long = 520L,
        segmentMs: Long = 380L
    ): Boolean {
        if (points.size < 2) return false
        val clean = points.filter { it.first.isFinite() && it.second.isFinite() && it.first >= 0f && it.second >= 0f }
        if (clean.size < 2) return false

        return try {
            val (sx, sy) = clean[0]
            val holdPath = Path().apply {
                moveTo(sx, sy)
                lineTo(sx + 0.5f, sy + 0.5f)
            }
            var stroke = GestureDescription.StrokeDescription(holdPath, 0, holdMs.coerceIn(150L, 1800L), true)
            if (!dispatchGestureSuspend(GestureDescription.Builder().addStroke(stroke).build(), "dragHold")) {
                return false
            }
            for (i in 0 until clean.lastIndex) {
                val (px, py) = clean[i]
                val (nx, ny) = clean[i + 1]
                val segPath = Path().apply {
                    moveTo(px, py)
                    lineTo(nx, ny)
                }
                val isLast = i == clean.lastIndex - 1
                stroke = stroke.continueStroke(segPath, 0, segmentMs.coerceIn(120L, 1800L), !isLast)
                if (!dispatchGestureSuspend(GestureDescription.Builder().addStroke(stroke).build(), "dragSeg$i")) {
                    return false
                }
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "dragWaypoints failed", e)
            false
        }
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

    /** Finds a node matching query by text/desc/hint/id and clicks it (or its clickable parent). */
    fun findAndClickNode(query: String, skipEditable: Boolean = false): Boolean {
        return findAndClickAny(listOf(query), skipEditable = skipEditable)
    }

    /** Tries each label in order (exact first, then contains) and clicks the first match. */
    fun findAndClickAny(labels: List<String>, skipEditable: Boolean = false): Boolean {
        val cleaned = labels.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return false
        val root = getActiveRoot() ?: return false
        return try {
            var match: AccessibilityNodeInfo? = null
            for (label in cleaned) {
                match = findMatchingNode(root, label, exact = true, skipEditable = skipEditable)
                if (match != null) break
            }
            if (match == null) {
                for (label in cleaned) {
                    match = findMatchingNode(root, label, exact = false, skipEditable = skipEditable)
                    if (match != null) break
                }
            }
            if (match == null) return false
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
        skipEditable: Boolean,
        depth: Int = 0
    ): AccessibilityNodeInfo? {
        if (depth > 32) return null
        val text = node.text?.toString()?.trim() ?: ""
        val desc = node.contentDescription?.toString()?.trim() ?: ""
        val hint = node.hintText?.toString()?.trim() ?: ""
        val id = node.viewIdResourceName?.substringAfterLast('/') ?: ""

        val eligible = !(skipEditable && node.isEditable)
        val matches = if (exact) {
            text.equals(needle, ignoreCase = true) ||
                desc.equals(needle, ignoreCase = true) ||
                hint.equals(needle, ignoreCase = true) ||
                id.equals(needle, ignoreCase = true)
        } else {
            text.contains(needle, ignoreCase = true) ||
                desc.contains(needle, ignoreCase = true) ||
                hint.contains(needle, ignoreCase = true) ||
                id.contains(needle, ignoreCase = true)
        }
        if (eligible && matches) return node

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findMatchingNode(child, needle, exact, skipEditable, depth + 1)
            if (found != null) {
                if (found !== child) safeRecycle(child)
                return found
            }
            safeRecycle(child)
        }
        return null
    }

    /** Finds a labeled switch/toggle (e.g. Mobile Hotspot, Wi-Fi, Bluetooth) and sets it to [desiredOn]. */
    fun toggleLabeledSwitch(labels: List<String>, desiredOn: Boolean?): SwitchToggleResult {
        val root = getActiveRoot() ?: return SwitchToggleResult(SwitchStatus.NOT_FOUND, "No active window")
        try {
            // Strategy 1: Samsung / Android Settings main switch bar (e.g. switch_bar / sesl_switchbar_container).
            val allNodes = mutableListOf<AccessibilityNodeInfo>()
            collectNodes(root, allNodes, maxNodes = 260)

            val labelMatch = allNodes.firstOrNull { node ->
                val t = node.text?.toString()?.trim() ?: ""
                val d = node.contentDescription?.toString()?.trim() ?: ""
                labels.any { label ->
                    t.equals(label, ignoreCase = true) || d.equals(label, ignoreCase = true)
                }
            } ?: allNodes.firstOrNull { node ->
                val t = node.text?.toString()?.trim() ?: ""
                val d = node.contentDescription?.toString()?.trim() ?: ""
                labels.any { label ->
                    t.contains(label, ignoreCase = true) || d.contains(label, ignoreCase = true)
                }
            }

            // Look for a checkable/switch node directly near the label, or a top switch bar on the target Settings screen.
            val switchNode = if (labelMatch != null) {
                findSwitchNearNode(labelMatch)
                    ?: allNodes.firstOrNull { it.isCheckable && isSwitchClass(it) }
                    ?: labelMatch
            } else {
                allNodes.firstOrNull { it.isCheckable && isSwitchClass(it) }
            }

            if (switchNode == null) {
                return SwitchToggleResult(SwitchStatus.NOT_FOUND, "No toggle matching ${labels.joinToString("/")} found on screen")
            }

            val currentState = readToggleState(switchNode)
            if (desiredOn != null && currentState != null && currentState == desiredOn) {
                val stateLabel = if (desiredOn) "ON" else "OFF"
                return SwitchToggleResult(SwitchStatus.ALREADY_SET, "Already $stateLabel", currentState)
            }

            val clicked = clickNodeOrParent(switchNode)
            return if (clicked) {
                val targetState = desiredOn ?: currentState?.not()
                SwitchToggleResult(
                    SwitchStatus.TOGGLED,
                    "Toggled switch" + (targetState?.let { if (it) " -> ON" else " -> OFF" } ?: ""),
                    targetState
                )
            } else {
                SwitchToggleResult(SwitchStatus.FAILED, "Found switch but click action was rejected")
            }
        } catch (e: Exception) {
            Log.e(TAG, "toggleLabeledSwitch failed", e)
            return SwitchToggleResult(SwitchStatus.FAILED, "Switch toggle error: ${e.message}")
        } finally {
            safeRecycle(root)
        }
    }

    private fun isSwitchClass(node: AccessibilityNodeInfo): Boolean {
        val cls = node.className?.toString()?.lowercase() ?: return false
        return cls.contains("switch") || cls.contains("toggle") || cls.contains("checkbox") || cls.contains("compoundbutton")
    }

    private fun readToggleState(node: AccessibilityNodeInfo): Boolean? {
        if (node.isCheckable) return node.isChecked
        val stateDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            node.stateDescription?.toString()?.trim()?.lowercase() ?: ""
        } else ""
        val text = node.text?.toString()?.trim()?.lowercase() ?: ""
        val desc = node.contentDescription?.toString()?.trim()?.lowercase() ?: ""
        val combined = "$stateDesc $text $desc"
        return when {
            Regex("\\bon\\b").containsMatchIn(combined) || combined.contains("enabled") || combined.contains("active") -> true
            Regex("\\boff\\b").containsMatchIn(combined) || combined.contains("disabled") || combined.contains("inactive") -> false
            else -> null
        }
    }

    private fun findSwitchNearNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isCheckable) return node
        var parent: AccessibilityNodeInfo? = node.parent
        var depth = 0
        while (parent != null && depth < 3) {
            val found = findFirstCheckable(parent)
            if (found != null) return found
            parent = parent.parent
            depth++
        }
        return null
    }

    private fun findFirstCheckable(node: AccessibilityNodeInfo, depth: Int = 0): AccessibilityNodeInfo? {
        if (depth > 4) return null
        if (node.isCheckable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findFirstCheckable(child, depth + 1)
            if (found != null) return found
        }
        return null
    }

    private fun collectNodes(
        node: AccessibilityNodeInfo,
        out: MutableList<AccessibilityNodeInfo>,
        maxNodes: Int,
        depth: Int = 0
    ) {
        if (depth > 28 || out.size >= maxNodes) return
        out.add(node)
        for (i in 0 until node.childCount) {
            if (out.size >= maxNodes) break
            val child = node.getChild(i) ?: continue
            collectNodes(child, out, maxNodes, depth + 1)
        }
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

    /** Injects text into a target editable field (optional hint/label match), focused field, or first editable node. */
    fun setText(text: String, targetQuery: String? = null, submit: Boolean = false): Boolean {
        val root = getActiveRoot() ?: run {
            Log.w(TAG, "setText failed: no active root window")
            return false
        }
        var target: AccessibilityNodeInfo? = null
        try {
            if (!targetQuery.isNullOrBlank()) {
                target = findEditableMatching(root, targetQuery.trim())
            }
            if (target == null) {
                target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    ?: root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
                    ?: findFirstEditable(root)
            }
            if (target == null) {
                Log.w(TAG, "setText failed: no focused or editable node found")
                return false
            }
            target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val bundle = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, bundle)
            Log.i(TAG, "setText result=$ok submit=$submit")
            if (ok && submit) {
                pressEnterOnNode(target)
            }
            return ok
        } finally {
            if (target != null && target !== root) safeRecycle(target)
            safeRecycle(root)
        }
    }

    fun pressEnter(): Boolean {
        val root = getActiveRoot() ?: return false
        var target: AccessibilityNodeInfo? = null
        return try {
            target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                ?: root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
                ?: findFirstEditable(root)
            if (target == null) false else pressEnterOnNode(target)
        } finally {
            if (target != null && target !== root) safeRecycle(target)
            safeRecycle(root)
        }
    }

    private fun pressEnterOnNode(node: AccessibilityNodeInfo): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        } else {
            false
        }
    }

    private fun findEditableMatching(node: AccessibilityNodeInfo, needle: String, depth: Int = 0): AccessibilityNodeInfo? {
        if (depth > 30) return null
        if (node.isEditable && node.isEnabled) {
            val text = node.text?.toString() ?: ""
            val desc = node.contentDescription?.toString() ?: ""
            val hint = node.hintText?.toString() ?: ""
            val id = node.viewIdResourceName?.substringAfterLast('/') ?: ""
            if (text.contains(needle, ignoreCase = true) ||
                desc.contains(needle, ignoreCase = true) ||
                hint.contains(needle, ignoreCase = true) ||
                id.contains(needle, ignoreCase = true)
            ) {
                return node
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findEditableMatching(child, needle, depth + 1)
            if (found != null) {
                if (found !== child) safeRecycle(child)
                return found
            }
            safeRecycle(child)
        }
        return null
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
