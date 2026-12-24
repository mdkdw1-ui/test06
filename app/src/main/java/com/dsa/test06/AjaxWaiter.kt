package com.dsa.test06

import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import org.json.JSONObject
import org.json.JSONTokener

/**
 * 탭 전환이나 조회 버튼을 누른 뒤 AJAX 목록이 다 그려질 때까지 기다린다.
 * 고정 대기시간만 쓰면 느린 회선에서 빈 화면을 읽어 0건이 되고,
 * 로딩 표시([aria-busy], .loading)가 사라지고 본문 서명이 한 번 멈추면 끝낸다.
 */
object AjaxWaiter {
    fun wait(
        web: WebView,
        handler: Handler = Handler(Looper.getMainLooper()),
        maxMs: Long = 2800,
        initialDelayMs: Long = 400,
        done: () -> Unit
    ) {
        val startAt = System.currentTimeMillis() + initialDelayMs
        var lastSig = ""
        var stable = 0
        fun poll() {
            val elapsed = System.currentTimeMillis() - startAt
            try {
                web.evaluateJavascript(OrderTabs.pageStateJs()) { raw ->
                    val obj = try {
                        val s = JSONTokener(raw ?: "\"\"").nextValue() as? String ?: ""
                        JSONObject(s)
                    } catch (e: Exception) { JSONObject() }
                    val sig = obj.optString("sig")
                    val busy = obj.optBoolean("busy")
                    if (!busy && sig.isNotBlank() && sig == lastSig && elapsed >= 350) stable++ else stable = 0
                    if (sig.isNotBlank()) lastSig = sig
                    if (stable >= 1 || elapsed >= maxMs) done()
                    else handler.postDelayed({ poll() }, 450)
                }
            } catch (e: Exception) { done() }
        }
        handler.postDelayed({ poll() }, initialDelayMs)
    }
}
