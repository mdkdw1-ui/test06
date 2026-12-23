package com.dsa.test06

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import org.json.JSONObject

/**
 * 사람별 면세점 로그인 세션 분리.
 * Android WebView 쿠키는 앱 전체 공용이라, 사람을 바꿀 때 쿠키를 비우고
 * 그 사람·면세점 기준으로 저장해 둔 쿠키만 복원한다.
 * 쿠키는 이 기기 앱 내부 저장소에만 둔다.
 */
object PersonSessions {
    private const val PREF = "person_sessions"

    private val storeDomains = mapOf(
        "롯데면세점" to listOf("kor.lottedfs.com", "lottedfs.com"),
        "신라면세점" to listOf("www.shilladfs.com", "shilladfs.com"),
        "신세계면세점" to listOf("www.ssgdfs.com", "ssgdfs.com"),
        "현대면세점" to listOf("www.hddfs.com", "hddfs.com")
    )

    private fun key(personId: String, storeName: String) = personId + "|" + storeName

    /** 현재 WebView 쿠키를 이 사람·면세점 세션으로 저장한다. */
    fun capture(context: Context, personId: String, storeName: String, currentUrl: String?) {
        if (personId.isBlank()) return
        val cm = CookieManager.getInstance()
        val domains = LinkedHashSet<String>()
        storeDomains[storeName]?.let { domains.addAll(it) }
        try {
            val host = android.net.Uri.parse(currentUrl ?: "").host
            if (!host.isNullOrBlank()) domains.add(host)
        } catch (e: Exception) { }
        val obj = JSONObject()
        for (d in domains) {
            val cookie = cm.getCookie("https://" + d)
            if (!cookie.isNullOrBlank()) obj.put(d, cookie)
        }
        if (obj.length() == 0) return
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(key(personId, storeName), obj.toString()).apply()
    }

    /**
     * 다른 사람 세션이 섞이지 않게 쿠키를 비우고, 이 사람 세션만 복원한 뒤 onReady를 부른다.
     * 직전 사용자와 다른 사람이면 localStorage(WebStorage)도 비워 토큰이 넘어가지 않게 한다.
     */
    fun restore(context: Context, personId: String, storeName: String, onReady: () -> Unit) {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val lastPerson = prefs.getString("last_person", "")
        if (lastPerson != personId) {
            try { WebStorage.getInstance().deleteAllData() } catch (e: Exception) { }
        }
        prefs.edit().putString("last_person", personId).apply()
        val raw = prefs.getString(key(personId, storeName), null)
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
