package dev.sami.pocketagent

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Settings store. The API key is encrypted with a hardware-backed Android Keystore key. */
class Prefs(private val ctx: Context) {
    private val sp = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)

    var baseUrl: String
        get() = sp.getString("baseUrl", "http://100.64.0.1:8000/v1")!!
        set(v) = sp.edit().putString("baseUrl", v.trim().trimEnd('/')).apply()

    var model: String
        get() = sp.getString("model", "")!!
        set(v) = sp.edit().putString("model", v.trim()).apply()

    var workspace: String
        get() = sp.getString("workspace", File(ctx.filesDir, "workspace").absolutePath)!!
        set(v) = sp.edit().putString("workspace", v.trim()).apply()

    var temperature: Float
        get() = sp.getFloat("temp", 0.2f)
        set(v) = sp.edit().putFloat("temp", v).apply()

    var approveBash: Boolean
        get() = sp.getBoolean("approveBash", true)
        set(v) = sp.edit().putBoolean("approveBash", v).apply()

    var extraPrompt: String
        get() = sp.getString("extraPrompt", "")!!
        set(v) = sp.edit().putString("extraPrompt", v).apply()

    var apiKey: String
        get() = sp.getString("apiKeyEnc", null)?.let { runCatching { decrypt(it) }.getOrDefault("") } ?: ""
        set(v) = sp.edit().putString("apiKeyEnc", if (v.isBlank()) null else encrypt(v.trim())).apply()

    // --- Android Keystore AES-GCM ---
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(enc: String): String {
        val raw = Base64.decode(enc, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        return String(c.doFinal(raw, 12, raw.size - 12))
    }

    companion object { private const val ALIAS = "pocket_agent_api_key" }
}
