package com.dsa.test06

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.WebStorage
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 사람별 면세점 로그인 세션 분리 + 로컬 암호화 저장.
 * 쿠키는 Android Keystore의 AES-GCM 키로 암호화해서만 저장한다(평문 저장 없음).
 * 키는 기기 밖으로 나가지 않으며, 백업에서도 이 파일은 제외된다.
 * Android WebView 쿠키는 앱 전체 공용이라, 사람을 바꿀 때 쿠키를 비우고
 * 그 사람·면세점 기준으로 저장해 둔 쿠키만 복원한다.
 */
object PersonSessions {
    private const val PREF = "person_sessions"
    private const val KEY_ALIAS = "test06_session_key"
    private const val PREFIX = "enc1:"

    private val storeDomains = mapOf(
        "롯데면세점" to listOf("kor.lottedfs.com", "kor.lps.lottedfs.com", "m.kor.lottedfs.com", "m.kor.lps.lottedfs.com", "lottedfs.com"),
        "신라면세점" to listOf("www.shilladfs.com", "m.shilladfs.com", "shilladfs.com"),
        "신세계면세점" to listOf("www.ssgdfs.com", "ssgdfs.com"),
        "현대면세점" to listOf("www.hddfs.com", "m.hddfs.com", "hddfs.com")
    )

    // v1.33: 쿠키 Path 가 하위 경로로 묶인 사이트는 그 경로로 쿠키를 읽어야 실제 세션 쿠키까지 저장된다.
    //  - 신라면세점(/estore): 2026-12-25 실측 Set-Cookie — 로그인 세션 쿠키 JSESSIONID-B2CACC 가
    //    Path=/estore, shillaHistoryKey 가 Path=/estore/kr/ko 로 내려온다.
    //    CookieManager.getCookie("https://m.shilladfs.com") 는 Path=/ 에 맞는 쿠키만 돌려줘서
    //    JSESSIONID 만 저장하고 정작 /estore 세션 쿠키를 놓쳤다(동기화 때 로그인 만료).
    //  - 주문내역 경로로 읽으면 Path=/, /estore, /estore/kr/ko 쿠키가 모두 포함된다.
    //    복원은 기존처럼 Path=/ 로 넣으므로 /estore 요청에도 그대로 전송된다.
    private val storeCookiePaths = mapOf(
        "신라면세점" to "/estore/kr/ko/myshilla/order"
    )

    /** 쿠키를 읽을 조회 URL. storeCookiePaths 가 있는 면세점은 하위 경로까지 포함한다. */
    internal fun cookieLookupUrl(domain: String, storeName: String): String =
        "https://" + domain + (storeCookiePaths[storeName] ?: "/")

    /**
     * v1.34: 현재 주소의 쿠키를 세션으로 저장해도 되는지.
     *  - 로그인 화면·로그인 벽(현대 addLginBase.do/addLgin.do, 신라 /login 등)과 안내 페이지에서는 저장하지 않는다.
     *  - 세션이 만료되면 서버가 주문내역 주소를 로그인 벽으로 302 시키는데, 그 화면의 익명 JSESSIONID 를
     *    그대로 저장해 버리면 이전에 저장해 둔 로그인 세션이 덮여 사라진다(로그인 화면을 열었다만 닫아도 같은 일).
     *  - 저장을 건너뛰면 예전 세션은 그대로 남아, 다시 로그인하기 전까지 "로그인 저장됨" 상태를 해치지 않는다.
     */
    internal fun isCapturableUrl(url: String?): Boolean {
        val u = (url ?: "").trim()
        if (u.isBlank()) return true
        if (OrderTabs.isLoginUrl(u) || OrderTabs.isGuideUrl(u)) return false
        return true
    }

    private fun key(personId: String, storeName: String) = personId + "|" + storeName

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

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return PREFIX + Base64.encodeToString(iv + ct, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String? {
        if (!stored.startsWith(PREFIX)) return null
        return try {
            val raw = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
            val iv = raw.copyOfRange(0, 12)
            val ct = raw.copyOfRange(12, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (e: Exception) { null }
    }

    /** 암호화된 값을 읽는다. 옛 평문 값이 있으면 읽는 즉시 암호화해 다시 저장한다. */
    private fun readEncrypted(context: Context, k: String): String? {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val stored = prefs.getString(k, null) ?: return null
        if (stored.startsWith(PREFIX)) return decrypt(stored)
        // 구버전 평문 -> 암호화 마이그레이션
        try { prefs.edit().putString(k, encrypt(stored)).apply() } catch (e: Exception) { }
        return stored
    }

    private fun writeEncrypted(context: Context, k: String, plain: String) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(k, encrypt(plain)).apply()
    }

    /** 현재 WebView 쿠키를 이 사람·면세점 세션으로 암호화해 저장한다. */
    fun capture(context: Context, personId: String, storeName: String, currentUrl: String?) {
        if (personId.isBlank()) return
        // v1.34: 로그인 화면·안내 페이지의 쿠키로 저장된 세션을 덮어쓰지 않는다
        if (!isCapturableUrl(currentUrl)) return
        val cm = CookieManager.getInstance()
        val domains = LinkedHashSet<String>()
        storeDomains[storeName]?.let { domains.addAll(it) }
        try {
            val host = android.net.Uri.parse(currentUrl ?: "").host
            if (!host.isNullOrBlank()) domains.add(host)
        } catch (e: Exception) { }
        val obj = JSONObject()
        for (d in domains) {
            val cookie = cm.getCookie(cookieLookupUrl(d, storeName))
            if (!cookie.isNullOrBlank()) obj.put(d, cookie)
        }
        if (obj.length() == 0) return
        try { writeEncrypted(context, key(personId, storeName), obj.toString()) } catch (e: Exception) { }
    }

    fun restore(context: Context, personId: String, storeName: String, onReady: () -> Unit) {
        val lastPerson = readEncrypted(context, "last_person") ?: ""
        if (lastPerson != personId) {
            try { WebStorage.getInstance().deleteAllData() } catch (e: Exception) { }
        }
        try { writeEncrypted(context, "last_person", personId) } catch (e: Exception) { }
        val raw = readEncrypted(context, key(personId, storeName))
        val cm = CookieManager.getInstance()
        cm.removeAllCookies {
            if (raw != null) {
                try {
                    val obj = JSONObject(raw)
                    val it = obj.keys()
                    while (it.hasNext()) {
                        val domain = it.next()
                        val cookie = obj.optString(domain)
                        cookie.split(";").map { c -> c.trim() }.filter { c -> c.contains("=") }
                            .forEach { pair ->
                                cm.setCookie("https://" + domain, pair + "; Domain=" + domain + "; Path=/")
                            }
                    }
                } catch (e: Exception) { }
            }
            cm.flush()
            onReady()
        }
    }

    fun hasSession(context: Context, personId: String, storeName: String): Boolean =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(key(personId, storeName), null) != null

    fun clearPerson(context: Context, personId: String) {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith(personId + "|") }.forEach { edit.remove(it) }
        edit.apply()
    }
}
