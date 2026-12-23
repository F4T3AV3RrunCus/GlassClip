package com.glassclip

import android.content.ClipboardManager
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

object RustBridge {
    init { System.loadLibrary("glassclip_core") }
    external fun init(dbPath: String, keySecret: String): Boolean
    external fun addClip(content: String, kind: String = "text"): Boolean
    external fun getClipsJson(limit: Long = 1000): String
    external fun togglePin(id: Long): Boolean
    external fun deleteClip(id: Long): Boolean
    external fun clearUnpinned(): Boolean

    // The DB secret is derived from a non-exportable Keystore key.
    fun open(context: Context): Boolean {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = store.getKey("glassclip", null) as SecretKey?
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder("glassclip", KeyProperties.PURPOSE_SIGN).build())
                generateKey()
            }
        val mac = Mac.getInstance("HmacSHA256").apply { init(key) }
        val secret = Base64.encodeToString(mac.doFinal("clips-db".toByteArray()), Base64.NO_WRAP)
        return init(context.getDatabasePath("clips.db").apply { parentFile?.mkdirs() }.path, secret)
    }

    // Works only while one of our windows has focus (Android 10+).
    fun capture(context: Context) {
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip ?: return
        if (clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return
        for (n in clip.itemCount - 1 downTo 0) {
            val text = runCatching { clip.getItemAt(n).coerceToText(context)?.toString() }.getOrNull()
            if (!text.isNullOrBlank()) addClip(text)
        }
    }
}
