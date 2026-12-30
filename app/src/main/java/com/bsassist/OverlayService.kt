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
import android.view.*
import android.widget.Button
import android.widget.CheckBox
import androidx.core.app.NotificationCompat

class OverlayService : Service() {
    private var projection: MediaProjection? = null
    private var vDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var wm: WindowManager? = null
    private var view: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private val CHANNEL = "bs"

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            vDisplay?.release()
            vDisplay = null
            reader?.close()
            reader = null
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
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 100; y = 300 }
        wm?.addView(view, lp)
        view?.findViewById<Button>(R.id.btnClose)?.setOnClickListener { stopSelf() }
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
                handler.postDelayed(this, 4)
            }
        })
        return START_STICKY
    }

    private fun tick() {
        val img = reader?.acquireLatestImage() ?: return
        try {
            AutoService.recentAim = view?.findViewById<CheckBox>(R.id.cbAim)?.isChecked == true
            AutoService.recentDodge = view?.findViewById<CheckBox>(R.id.cbDodge)?.isChecked == true
        } finally {
            img.close()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        projection?.unregisterCallback(projectionCallback)
        vDisplay?.release()
        vDisplay = null
        reader?.close()
        reader = null
        projection?.stop()
        projection = null
        view?.let { wm?.removeView(it) }
    }

    override fun onBind(intent: Intent?) = null
}
