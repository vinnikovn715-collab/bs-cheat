package com.bsassist

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.*
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlin.math.hypot

class OverlayService : Service() {

    private var projection: MediaProjection? = null
    private var vDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var wm: WindowManager? = null
    private var view: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private val CHANNEL = "bs"

    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f

    private var prevFrame: ByteArray? = null
    private var prevW = 0
    private var prevH = 0
    private var prevTime = 0L

    data class Proj(var x: Float, var y: Float, var vx: Float, var vy: Float, var born: Long, var longRange: Boolean)
    private val projectiles = ArrayList<Proj>()
    private var lastTrack = 0L

    private var tvStatus: TextView? = null
    private var fpsAcc = 0f
    private var fpsCount = 0

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            vDisplay?.release(); vDisplay = null
            reader?.close(); reader = null
        }
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "BS Assist", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle("BS Assist")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, buildNotification())
        }

        wm = getSystemService(WindowManager::class.java)
        val inflater = getSystemService(LayoutInflater::class.java)
        view = inflater.inflate(R.layout.overlay, null)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 80; y = 200 }
        wm?.addView(view, lp)

        view!!.findViewById<View>(R.id.header).setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = lp.x; initialY = lp.y
                    initialTouchX = e.rawX; initialTouchY = e.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = initialX + (e.rawX - initialTouchX).toInt()
                    lp.y = initialY + (e.rawY - initialTouchY).toInt()
                    wm?.updateViewLayout(view, lp)
                    true
                }
                else -> false
            }
        }

        val swAim = view!!.findViewById<Switch>(R.id.swAim)
        val swDodge = view!!.findViewById<Switch>(R.id.swDodge)
        val swFarm = view!!.findViewById<Switch>(R.id.swFarm)
        val swTurbo = view!!.findViewById<Switch>(R.id.swTurbo)
        tvStatus = view!!.findViewById(R.id.tvStatus)

        swAim.setOnCheckedChangeListener { _, c -> AutoService.aimEnabled = c }
        swDodge.setOnCheckedChangeListener { _, c -> AutoService.dodgeEnabled = c }
        swFarm.setOnCheckedChangeListener { _, c -> AutoService.farmEnabled = c }
        swTurbo.setOnCheckedChangeListener { _, c -> AutoService.turbo = c }

        view!!.findViewById<Button>(R.id.btnClose).setOnClickListener { stopSelf() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.getIntExtra("resultCode", 0) ?: 0
        val data = intent?.getParcelableExtra<Intent>("data") ?: return START_NOT_STICKY

        val mpm = getSystemService(MediaProjectionManager::class.java)
        projection = mpm.getMediaProjection(code, data)
        projection?.registerCallback(projectionCallback, handler)

        val dm = resources.displayMetrics
        reader = ImageReader.newInstance(dm.widthPixels, dm.heightPixels, PixelFormat.RGBA_8888, 2)
        vDisplay = projection?.createVirtualDisplay(
            "bs", dm.widthPixels, dm.heightPixels, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader?.surface, null, handler
        )

        handler.post(object : Runnable {
            override fun run() {
                tick()
                val delayMs = if (AutoService.turbo) 16 else 30
                handler.postDelayed(this, delayMs.toLong())
            }
        })
        return START_STICKY
    }

    private fun tick() {
        val img = reader?.acquireLatestImage() ?: return
        val now = SystemClock.uptimeMillis()
        try {
            if (!AutoService.aimEnabled && !AutoService.dodgeEnabled && !AutoService.farmEnabled) return

            val planes = img.planes
            val buf = planes[0].buffer
            val w = img.width
            val h = img.height
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride

            val frame = ByteArray(w * h * 4)
            for (y in 0 until h) {
                val src = y * rowStride
                val dst = y * w * 4
                if (src + w * pixelStride + 3 < buf.capacity()) {
                    buf.position(src)
                    buf.get(frame, dst, w * pixelStride)
                }
            }

            // 1. Враги
            var redCount = 0
            var sumX = 0
            var sumY = 0
            var y = 0
            while (y < h) {
                var x = 0
                while (x < w) {
                    val i = (y * w + x) * 4
                    val r = frame[i].toInt() and 0xFF
                    val g = frame[i + 1].toInt() and 0xFF
                    val b = frame[i + 2].toInt() and 0xFF
                    if (r > 150 && g < 90 && b < 90) {
                        redCount++; sumX += x; sumY += y
                    }
                    x += 4
                }
                y += 4
            }
            val enemyFound = redCount >= 5
            val enemyX = if (enemyFound) (sumX / redCount).toFloat() else 0f
            val enemyY = if (enemyFound) (sumY / redCount).toFloat() else 0f

            if (enemyFound && AutoService.aimEnabled) {
                aimAt(enemyX, enemyY, w, h)
            }

            // 2. Снаряды
            val prev = prevFrame
            if (AutoService.dodgeEnabled && prev != null && prevW == w && prevH == h && now - lastTrack > 90) {
                lastTrack = now
                val candidates = ArrayList<Proj>()
                var y2 = 0
                while (y2 < h) {
                    var x2 = 0
                    while (x2 < w) {
                        val i = (y2 * w + x2) * 4
                        val pr = prev[i].toInt() and 0xFF
                        val pg = prev[i + 1].toInt() and 0xFF
                        val pb = prev[i + 2].toInt() and 0xFF
                        val r = frame[i].toInt() and 0xFF
                        val g = frame[i + 1].toInt() and 0xFF
                        val b = frame[i + 2].toInt() and 0xFF
                        val dr = r - pr
                        val dg = g - pg
                        val db = b - pb
                        val bright = (r + g + b) > 400
                        if (bright && (dr > 60 || dg > 60 || db > 60)) {
                            var matched = false
                            for (p in projectiles) {
                                if (hypot(p.x - x2, p.y - y2) < 60f) {
                                    val dt = (now - p.born).coerceAtLeast(1).toFloat()
                                    val newVx = (x2 - p.x) / dt * 1000f
                                    val newVy = (y2 - p.y) / dt * 1000f
                                    p.vx = p.vx * 0.7f + newVx * 0.3f
                                    p.vy = p.vy * 0.7f + newVy * 0.3f
                                    p.x = x2.toFloat(); p.y = y2.toFloat()
                                    p.longRange = hypot(p.vx, p.vy) > 100f
                                    matched = true
                                    break
                                }
                            }
                            if (!matched) {
                                candidates.add(Proj(x2.toFloat(), y2.toFloat(), 0f, 0f, now, false))
                            }
                        }
                        x2 += 6
                    }
                    y2 += 6
                }

                projectiles.removeAll { now - it.born > 1500 }
                projectiles.addAll(candidates)

                val nearest = projectiles.minByOrNull { hypot(it.x - w / 2f, it.y - h / 2f) }
                if (nearest != null) {
                    val dodgeVx: Float
                    val dodgeVy: Float
                    if (nearest.longRange) {
                        val speed = hypot(nearest.vx, nearest.vy).coerceAtLeast(1f)
                        dodgeVx = -nearest.vy / speed
                        dodgeVy = nearest.vx / speed
                    } else {
                        val dx = nearest.x - w / 2f
                        val dy = nearest.y - h / 2f
                        val len = hypot(dx, dy).coerceAtLeast(1f)
                        dodgeVx = -dx / len
                        dodgeVy = -dy / len
                    }
                    dodge(dodgeVx, dodgeVy, w, h)
                }
            }

            // 3. Auto farm
            if (AutoService.farmEnabled) {
                var poisonCount = 0
                var poisonX = 0
                var poisonY = 0
                var bushCount = 0
                var bushX = 0
                var bushY = 0
                var y3 = 0
                while (y3 < h) {
                    var x3 = 0
                    while (x3 < w) {
                        val i = (y3 * w + x3) * 4
                        val r = frame[i].toInt() and 0xFF
                        val g = frame[i + 1].toInt() and 0xFF
                        val b = frame[i + 2].toInt() and 0xFF
                        if (r > 80 && b > 140 && g < 80) {
                            poisonCount++; poisonX += x3; poisonY += y3
                        }
                        if (g > 40 && g < 100 && r < 70 && b < 70) {
                            bushCount++; bushX += x3; bushY += y3
                        }
                        x3 += 8
                    }
                    y3 += 8
                }
                if (poisonCount > 50) {
                    dodge(-(poisonX / poisonCount - w / 2).toFloat(),
                          -(poisonY / poisonCount - h / 2).toFloat(), w, h)
                } else if (bushCount > 30 && !enemyFound) {
                    val bx = bushX / bushCount
                    val by = bushY / bushCount
                    dodge((bx - w / 2).toFloat(), (by - h / 2).toFloat(), w, h)
                } else if (enemyFound) {
                    aimAt(enemyX, enemyY, w, h)
                }
            }

            // fps/статус
            fpsAcc += 1000f / (now - prevTime).coerceAtLeast(1)
            fpsCount++
            if (fpsCount % 10 == 0) {
                AutoService.fps = fpsAcc / fpsCount
                fpsAcc = 0f; fpsCount = 0
                AutoService.enemies = if (enemyFound) 1 else 0
                AutoService.mode = when {
                    AutoService.farmEnabled -> "farm"
                    AutoService.dodgeEnabled && AutoService.aimEnabled -> "aim+dodge"
                    AutoService.aimEnabled -> "aim"
                    AutoService.dodgeEnabled -> "dodge"
                    else -> "idle"
                }
                handler.post {
                    tvStatus?.text = "fps: ${AutoService.fps.toInt()} | enemies: ${AutoService.enemies} | ${AutoService.mode}"
                }
            }

            prevFrame = frame
            prevW = w; prevH = h
            prevTime = now
        } finally {
            img.close()
        }
    }

    private fun aimAt(cx: Float, cy: Float, w: Int, h: Int) {
        val a = AutoService.instance ?: return
        val aimX = w * AutoService.aimStickX
        val aimY = h * AutoService.aimStickY
        val dx = cx - w / 2f
        val dy = cy - h / 2f
        val radius = w * AutoService.stickRadius
        a.holdJoystick(aimX, aimY, dx, dy, radius, 40)
    }

    private fun dodge(dx: Float, dy: Float, w: Int, h: Int) {
        val a = AutoService.instance ?: return
        val stickX = w * AutoService.moveStickX
        val stickY = h * AutoService.moveStickY
        val radius = w * AutoService.stickRadius
        a.holdJoystick(stickX, stickY, dx, dy, radius, 120)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        projection?.unregisterCallback(projectionCallback)
        vDisplay?.release(); vDisplay = null
        reader?.close(); reader = null
        projection?.stop(); projection = null
        view?.let { wm?.removeView(it) }
    }

    override fun onBind(intent: Intent?) = null
}
