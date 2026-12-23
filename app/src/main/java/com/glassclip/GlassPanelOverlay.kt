package com.glassclip

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.widget.doOnTextChanged
import org.json.JSONArray

private const val WIDTH_FRACTION = 0.38f
private class Clip(val id: Long, val content: String, val pinned: Boolean)

class GlassPanelOverlay(private val context: Context) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val d = context.resources.displayMetrics.density
    private var root: View? = null
    private var all = listOf<Clip>()
    private var shown = listOf<Clip>()
    private var query = ""

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = shown[position].id
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val clip = shown[position]
            val buttons = LinearLayout(context).apply { gravity = Gravity.END }
            buttons.addView(label(if (clip.pinned) "★" else "☆") { RustBridge.togglePin(clip.id); reload() })
            buttons.addView(label("✕") { RustBridge.deleteClip(clip.id); reload() })
            return LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(clip.content) {
                    context.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("GlassClip", clip.content))
                    hide()
                })
                addView(buttons)
            }
        }
    }

    fun show(side: Int) {
        hide()
        query = ""
        val panel = object : LinearLayout(context) {
            override fun onWindowFocusChanged(focused: Boolean) {
                super.onWindowFocusChanged(focused)
                if (focused) { RustBridge.capture(context); reload() }
            }
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
                if (event.action == KeyEvent.ACTION_UP) hide()
                return true
            }
        }
        panel.orientation = LinearLayout.VERTICAL
        val search = EditText(context).apply {
            hint = "Search"
            setSingleLine()
            setTextColor(Color.WHITE)
            setHintTextColor(0x99FFFFFF.toInt())
            doOnTextChanged { text, _, _, _ -> query = text.toString(); filter() }
        }
        panel.addView(search, LinearLayout.LayoutParams(-1, -2))
        panel.addView(ListView(context).apply { adapter = this@GlassPanelOverlay.adapter },
            LinearLayout.LayoutParams(-1, 0, 1f))

        // Dark tint with a 1px line on the inner edge
        panel.background = LayerDrawable(arrayOf(ColorDrawable(0x99101014.toInt()), ColorDrawable(0x66FFFFFF))).apply {
            setLayerWidth(1, 1)
            setLayerGravity(1, Gravity.FILL_VERTICAL or if (side == Gravity.LEFT) Gravity.RIGHT else Gravity.LEFT)
        }
        panel.setOnApplyWindowInsetsListener { v, insets ->
            val i = insets.getInsets(WindowInsets.Type.systemBars() or
                WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            val pad = (8 * d).toInt()
            v.setPadding(pad, i.top + pad, pad, i.bottom + pad)
            insets
        }
        panel.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) hide()
            false
        }
        val lp = WindowManager.LayoutParams(
            (context.resources.displayMetrics.widthPixels * WIDTH_FRACTION).toInt(), -1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_BLUR_BEHIND or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or side
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            blurBehindRadius = (24 * d).toInt()
        }
        wm.addView(panel, lp)
        root = panel
        reload()
    }

    fun hide() {
        val view = root ?: return
        root = null
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0)
        wm.removeView(view)
    }

    private fun reload() {
        val json = JSONArray(RustBridge.getClipsJson(1000))
        all = List(json.length()) {
            val o = json.getJSONObject(it)
            Clip(o.getLong("id"), o.getString("content"), o.getBoolean("pinned"))
        }
        filter()
    }

    private fun filter() {
        shown = all.filter { it.content.contains(query, ignoreCase = true) }
        adapter.notifyDataSetChanged()
    }

    private fun label(value: String, action: () -> Unit) = TextView(context).apply {
        text = value
        setTextColor(Color.WHITE)
        textSize = 14f
        setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
        setOnClickListener { action() }
    }
}
