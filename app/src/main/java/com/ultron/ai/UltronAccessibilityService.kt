package com.ultron.ai

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class UltronAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: UltronAccessibilityService? = null
            private set

        fun isConnected(): Boolean = instance != null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Event stream observed passively for low latency
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun openNotifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    fun openQuickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)

    fun takeScreenshotAction(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        } else {
            false
        }
    }

    fun lockScreenAction(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            false
        }
    }

    fun clickByText(query: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = query.trim()
        if (target.isEmpty()) return false

        val matches = root.findAccessibilityNodeInfosByText(target)
        for (node in matches) {
            if (clickNodeOrParent(node)) return true
        }
        val descNode = findNodeByContentDescription(root, target)
        if (descNode != null && clickNodeOrParent(descNode)) return true
        return false
    }

    private fun findNodeByContentDescription(
        node: AccessibilityNodeInfo?,
        query: String
    ): AccessibilityNodeInfo? {
        if (node == null) return null
        val desc = node.contentDescription?.toString()
        if (!desc.isNullOrBlank() && desc.contains(query, ignoreCase = true)) {
            return node
        }
        for (i in 0 until node.childCount) {
            val found = findNodeByContentDescription(node.getChild(i), query)
            if (found != null) return found
        }
        return null
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var hops = 0
        while (cur != null && hops < 6) {
            if (cur.isClickable) {
                if (cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            }
            cur = cur.parent
            hops++
        }
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (!bounds.isEmpty) {
            return tapAtBounds(bounds.exactCenterX(), bounds.exactCenterY())
        }
        return false
    }

    private fun tapAtBounds(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun scrollDown(): Boolean = performSwipe(0.5f, 0.76f, 0.5f, 0.24f)
    fun scrollUp(): Boolean = performSwipe(0.5f, 0.28f, 0.5f, 0.78f)
    fun swipeLeft(): Boolean = performSwipe(0.82f, 0.5f, 0.18f, 0.5f)
    fun swipeRight(): Boolean = performSwipe(0.18f, 0.5f, 0.82f, 0.5f)

    private fun performSwipe(x1Pct: Float, y1Pct: Float, x2Pct: Float, y2Pct: Float): Boolean {
        val dm = resources.displayMetrics
        val path = Path().apply {
            moveTo(dm.widthPixels * x1Pct, dm.heightPixels * y1Pct)
            lineTo(dm.widthPixels * x2Pct, dm.heightPixels * y2Pct)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 260))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun typeInFocusedField(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findFirstEditable(root)
            ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) {
            val found = findFirstEditable(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    fun readScreenSummary(maxItems: Int = 12): String {
        val root = rootInActiveWindow ?: return "Screen par koi text nahi mila."
        val labels = LinkedHashSet<String>()
        collectVisibleLabels(root, labels, maxItems)
        if (labels.isEmpty()) return "Screen par koi text nahi mila."
        return "Screen par yeh dikh raha hai: " + labels.joinToString(", ")
    }

    private fun collectVisibleLabels(
        node: AccessibilityNodeInfo?,
        out: MutableSet<String>,
        limit: Int
    ) {
        if (node == null || out.size >= limit) return
        if (node.isVisibleToUser) {
            val label = (node.text?.toString()?.trim().orEmpty())
                .ifEmpty { node.contentDescription?.toString()?.trim().orEmpty() }
            if (label.length in 2..80) {
                out.add(label)
            }
        }
        for (i in 0 until node.childCount) {
            if (out.size >= limit) break
            collectVisibleLabels(node.getChild(i), out, limit)
        }
    }
}
