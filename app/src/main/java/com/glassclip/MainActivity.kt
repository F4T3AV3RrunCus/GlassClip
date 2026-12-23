package com.glassclip

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!RustBridge.open(this)) toast("Database failed to open")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(48, 48, 48, 48)
        }
        fun button(label: String, action: () -> Unit) =
            root.addView(Button(this).apply { text = label; setOnClickListener { action() } })
        button("Grant overlay permission") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        button("Start edge handles") {
            if (Settings.canDrawOverlays(this)) startForegroundService(Intent(this, EdgeHandleService::class.java))
            else toast("Grant overlay permission first")
        }
        button("Stop edge handles") { stopService(Intent(this, EdgeHandleService::class.java)) }
        button("Save current clipboard") { RustBridge.capture(this); toast("Done") }
        button("Clear unpinned clips") { RustBridge.clearUnpinned(); toast("Cleared") }
        setContentView(root)
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
