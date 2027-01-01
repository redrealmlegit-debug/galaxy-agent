package com.realm.galaxyagent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AgentAccessibilityService : AccessibilityService() {

    companion object {
        /** Current service instance while connected, null otherwise. */
        var instance: AgentAccessibilityService? = null
    }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    /** Traverses the active window node tree into a compact textual description. */
    fun readScreenNodes(): String {
        val root = rootInActiveWindow ?: return ""
        val sb = StringBuilder()
        traverse(root, sb)
        root.recycle()
        return sb.toString()
    }

    private fun traverse(node: AccessibilityNodeInfo, sb: StringBuilder) {
        val text = node.text ?: ""
        val desc = node.contentDescription ?: ""
        if (text.isNotEmpty() || desc.isNotEmpty()) {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            sb.append("Text=\"$text\" Desc=\"$desc\" Clickable=${node.isClickable} ")
            sb.append("Bounds=[${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}]\n")
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            traverse(child, sb)
            child.recycle()
        }
    }

    /** Dispatches a fast 50ms tap gesture at screen coordinates. */
    fun tapAt(x: Float, y: Float) {
        val path = Path().apply { addCircle(x, y, 4f, Path.Direction.CW) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 50))
            .build()
        dispatchGesture(gesture, null, null)
    }

    /** Focuses the active editable node and injects text via ACTION_SET_TEXT. */
    fun setText(text: String): Boolean {
        val node = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY) ?: return false
        val bundle = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, bundle)
        node.recycle()
        return ok
    }

    /** Navigates back using the system global action. */
    fun performBack() = performGlobalAction(GLOBAL_ACTION_BACK)

    /** Returns to home using the system global action. */
    fun performHome() = performGlobalAction(GLOBAL_ACTION_HOME)
}
