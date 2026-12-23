package com.glassclip

import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.IBinder
import android.view.*
import androidx.core.app.ServiceCompat
import kotlin.math.abs

class EdgeHandleService : Service() {
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val handles = mutableListOf<View>()
    private val panel by lazy { GlassPanelOverlay(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("edge", "Edge handles", NotificationManager.IMPORTANCE_LOW))
        val note = Notification.Builder(this, "edge")
            .setSmallIcon(android.R.drawable.ic_menu_edit).setContentTitle("GlassClip is running").build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 1, note, type)
        RustBridge.open(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = true
        removeHandles()
        val choice = getSharedPreferences("handles", MODE_PRIVATE).getString("side", "right")
        if (choice != "right") addHandle(Gravity.LEFT)
        if (choice != "left") addHandle(Gravity.RIGHT)
        return START_STICKY
    }

    private fun removeHandles() {
        handles.forEach { wm.removeView(it) }
        handles.clear()
    }

    companion object { var running = false }

    @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
    private fun addHandle(side: Int) {
        val d = resources.displayMetrics.density
        val prefs = getSharedPreferences("handles", MODE_PRIVATE)
        val screen = wm.currentWindowMetrics.bounds.height()
        val height = (80 * d).toInt()
        val pill = GradientDrawable().apply { setColor(0x99FFFFFF.toInt()); cornerRadius = 8 * d }
        val view = View(this).apply {
            background = InsetDrawable(pill, (6 * d).toInt(), 0, (6 * d).toInt(), 0)
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                v.systemGestureExclusionRects = listOf(Rect(0, 0, v.width, v.height))
            }
        }
        val lp = WindowManager.LayoutParams(
            (16 * d).toInt(), height, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or side
            y = prefs.getInt("y$side", (screen * 0.25f).toInt())
        }
        var startX = 0f
        var startY = 0f
        var baseY = 0
        var dragging = false
        var moved = false
        val longPress = Runnable {
            dragging = true
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX; startY = e.rawY; baseY = lp.y
                    dragging = false; moved = false
                    v.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> if (dragging) {
                    lp.y = (baseY + e.rawY - startY).toInt().coerceIn(0, screen - height)
                    wm.updateViewLayout(v, lp)
                } else if (abs(e.rawX - startX) > 24 * d || abs(e.rawY - startY) > 24 * d) {
                    moved = true
                    v.removeCallbacks(longPress)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(longPress)
                    if (dragging) prefs.edit().putInt("y$side", lp.y).apply()
                    else if (e.actionMasked == MotionEvent.ACTION_UP &&
                        (!moved || abs(e.rawX - startX) > abs(e.rawY - startY))) panel.show(side)
                }
            }
            true
        }
        wm.addView(view, lp)
        handles += view
    }

    override fun onDestroy() {
        panel.hide()
        removeHandles()
        running = false
        super.onDestroy()
    }
}
