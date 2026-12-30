package com.bsassist

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

class AutoService : AccessibilityService() {

    companion object {
        @JvmStatic var instance: AutoService? = null
        @JvmStatic var aimEnabled = false
        @JvmStatic var dodgeEnabled = false
        @JvmStatic var farmEnabled = false
        @JvmStatic var turbo = false

        // проценты от экрана
        @JvmStatic var moveStickX = 0.18f
        @JvmStatic var moveStickY = 0.80f
        @JvmStatic var aimStickX = 0.82f
        @JvmStatic var aimStickY = 0.80f
        @JvmStatic var stickRadius = 0.09f

        // детект снарядов
        @JvmStatic var projSpeed = 0f
        @JvmStatic var projIsLong = false

        // статус для UI
        @JvmStatic var fps = 0f
        @JvmStatic var enemies = 0
        @JvmStatic var mode = "idle"
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    fun holdJoystick(cx: Float, cy: Float, dx: Float, dy: Float, radius: Float, holdMs: Long) {
        val len = kotlin.math.hypot(dx, dy)
        if (len < 1f) return
        val nx = cx + dx / len * radius
        val ny = cy + dy / len * radius
        val path = Path().apply {
            moveTo(cx, cy)
            lineTo(nx, ny)
        }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, holdMs))
            .build()
        dispatchGesture(g, null, null)
    }

    fun tap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y); lineTo(x, y) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 30))
            .build()
        dispatchGesture(g, null, null)
    }
}
