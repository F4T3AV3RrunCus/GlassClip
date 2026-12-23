package com.glassclip

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

// "Save to GlassClip" in the text selection menu and share sheet.
class SaveActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = (intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT))?.toString()
        val saved = text != null && RustBridge.open(this) && RustBridge.addClip(text)
        Toast.makeText(this, if (saved) "Saved to GlassClip" else "Nothing saved", Toast.LENGTH_SHORT).show()
        finish()
    }
}
