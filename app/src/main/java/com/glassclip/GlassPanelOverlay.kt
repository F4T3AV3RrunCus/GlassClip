package com.glassclip

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.*
import android.widget.*
import org.json.JSONArray

class GlassPanelOverlay(private val context: Context) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val d = context.resources.displayMetrics.density
    private var root: View? = null

    fun show(side: Int) {
        hide()
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val panel = object : ScrollView(context) {
            override fun onWindowFocusChanged(focused: Boolean) {
                super.onWindowFocusChanged(focused)
                if (focused) { RustBridge.capture(context); render(list) }
            }
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
                if (event.action == KeyEvent.ACTION_UP) hide()
                return true
            }
        }
        panel.addView(list)
        panel.background = GradientDrawable().apply {
            setColor(0x99101014.toInt())
            cornerRadius = 28 * d
            setStroke(1, 0x66FFFFFF) // 1px specular border
        }
        panel.clipToOutline = true
        panel.setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
        panel.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) hide()
            false
        }
        val lp = WindowManager.LayoutParams(
            (300 * d).toInt(), (480 * d).toInt(), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_BLUR_BEHIND or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER_VERTICAL or side
            x = (12 * d).toInt()
            blurBehindRadius = (24 * d).toInt()
        }
        render(list)
        wm.addView(panel, lp)
        root = panel
    }

    fun hide() {
        root?.let { wm.removeView(it) }
        root = null
    }

    private fun label(value: String, action: () -> Unit) = TextView(context).apply {
        text = value
        setTextColor(Color.WHITE)
        textSize = 15f
        setPadding((8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt())
        setOnClickListener { action() }
    }

    private fun render(list: LinearLayout) {
        list.removeAllViews()
        val clips = JSONArray(RustBridge.getClipsJson(100))
        if (clips.length() == 0) list.addView(label("No clips yet") {})
        for (i in 0 until clips.length()) {
            val clip = clips.getJSONObject(i)
            val id = clip.getLong("id")
            val content = clip.getString("content")
            val text = label(content) {
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("GlassClip", content))
                hide()
            }
            text.maxLines = 3
            text.ellipsize = TextUtils.TruncateAt.END
            val row = LinearLayout(context)
            row.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(label(if (clip.getBoolean("pinned")) "★" else "☆") { RustBridge.togglePin(id); render(list) })
            row.addView(label("✕") { RustBridge.deleteClip(id); render(list) })
            list.addView(row)
        }
    }
}
