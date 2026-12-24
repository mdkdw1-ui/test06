package com.dsa.test06

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 선택형 개인 Oracle AMD Micro 서버 동기화 (비워두면 100% 로컬 전용).
 * 면세점 아이디/비밀번호는 절대 다루지 않고 ACCESS_TOKEN만 Android Keystore AES-GCM으로 암호화 저장.
 */
object OracleSync {
    private const val PREF = "oracle_sync"
    private const val KEY_ALIAS = "test06_oracle_key"
    private val main = Handler(Looper.getMainLooper())

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun enc(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, secretKey())
        return Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun dec(stored: String): String {
        if (stored.isBlank()) return ""
        return try {
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
            String(c.doFinal(raw.copyOfRange(12, raw.size)), Charsets.UTF_8)
        } catch (e: Exception) { "" }
    }

    fun getUrl(context: Context): String =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("url", "") ?: ""

    fun getToken(context: Context): String =
        dec(context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("token_enc", "") ?: "")

    fun saveConfig(context: Context, url: String, token: String) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("url", url.trim().trimEnd('/'))
            .putString("token_enc", if (token.isNotBlank()) enc(token.trim()) else "")
            .apply()
    }

    fun push(context: Context, profiles: List<Profile>, purchases: List<Purchase>, done: (Boolean, String) -> Unit) {
        val base = getUrl(context); val token = getToken(context)
        if (!base.startsWith("http")) { done(false, "서버 주소(https://...)를 먼저 입력하세요"); return }
        Thread {
            try {
                val pArr = JSONArray()
                profiles.forEach { pArr.put(JSONObject().put("id", it.id).put("name", it.name)) }
                val iArr = JSONArray()
                purchases.forEach { iArr.put(it.toJson()) }
                val body = JSONObject().put("profiles", pArr).put("purchases", iArr).toString()
                val conn = URL("$base/state").openConnection() as HttpURLConnection
                conn.requestMethod = "PUT"
                conn.connectTimeout = 8000; conn.readTimeout = 10000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                if (token.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer $token")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                conn.disconnect()
                main.post {
                    if (code in 200..299) done(true, "서버 저장 완료 (${purchases.size}건)")
                    else done(false, "저장 실패 (HTTP $code)")
                }
            } catch (e: Exception) {
                main.post { done(false, "연결 실패: ${e.message ?: "오류"}") }
            }
        }.start()
    }

    fun pull(context: Context, done: (Boolean, String, List<Purchase>?) -> Unit) {
        val base = getUrl(context); val token = getToken(context)
        if (!base.startsWith("http")) { done(false, "서버 주소(https://...)를 먼저 입력하세요", null); return }
        Thread {
            try {
                val conn = URL("$base/state").openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 8000; conn.readTimeout = 10000
                if (token.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer $token")
                val code = conn.responseCode
                val text = if (code in 200..299) conn.inputStream.bufferedReader().use { it.readText() } else ""
                conn.disconnect()
                if (code !in 200..299) {
                    main.post { done(false, "불러오기 실패 (HTTP $code)", null) }
                    return@Thread
                }
                val obj = JSONObject(text)
                val arr = obj.optJSONArray("purchases") ?: JSONArray()
                val loaded = MutableList(arr.length()) { Purchase.fromJson(arr.getJSONObject(it)) }
                main.post { done(true, "서버에서 ${loaded.size}건 불러옴", loaded) }
            } catch (e: Exception) {
                main.post { done(false, "연결 실패: ${e.message ?: "오류"}", null) }
            }
        }.start()
    }
}
