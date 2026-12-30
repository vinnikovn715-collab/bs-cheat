package com.bsassist

import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    private lateinit var mpm: MediaProjectionManager
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        mpm = getSystemService(MediaProjectionManager::class.java)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48,48,48,48) }
        val title = TextView(this).apply {
            text = "BS Assist\n1) Разреши оверлей\n2) Включи Accessibility\n3) Запусти захват экрана"
            textSize = 16f
        }
        val btnOverlay = Button(this).apply {
            text = "Разрешить поверх экрана"
            setOnClickListener { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }
        }
        val btnAcc = Button(this).apply {
            text = "Открыть Accessibility"
            setOnClickListener { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val btnStart = Button(this).apply {
            text = "Запустить захват экрана"
            setOnClickListener { startActivityForResult(mpm.createScreenCaptureIntent(), 100) }
        }
        root.addView(title); root.addView(btnOverlay); root.addView(btnAcc); root.addView(btnStart)
        setContentView(root)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 100 && resultCode == RESULT_OK && data != null) {
            ContextCompat.startForegroundService(this, Intent(this, OverlayService::class.java).apply {
                putExtra("resultCode", resultCode)
                putExtra("data", data)
            })
        }
    }
}
