package com.bsassist

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

class AutoService : AccessibilityService() {
    companion object {
        @JvmStatic var recentAim = false
        @JvmStatic var recentDodge = false
        @JvmStatic var instance: AutoService? = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, dur: Long = 60) {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, dur))
            .build()
        dispatchGesture(g, null, null)
    }
}
