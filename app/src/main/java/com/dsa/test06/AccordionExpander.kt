package com.dsa.test06

import android.os.Handler
import android.webkit.WebView
import org.json.JSONObject
import org.json.JSONTokener

/**
 * v1.32: 롯데 모바일 주문내역 아코디언 펼침.
 * dt 버튼을 안전하게 누른 뒤 본문 글자 수가 늘면(상세 AJAX 지연 로딩) 바로, 아니면 maxWaitMs 까지 기다렸다가
 * 다음 단계(readPage)로 넘긴다. 결과 요약 한 줄을 onDone 으로 돌려준다(진단 로그용 — 내용 없음).
 */
object AccordionExpander {
    private fun parse(raw: String?): JSONObject = try {
        val s = JSONTokener(raw ?: "\"\"").nextValue() as? String ?: ""
        JSONObject(s)
    } catch (e: Exception) {
        JSONObject()
    }

    fun expand(
        web: WebView,
        handler: Handler,
        maxWaitMs: Long = 2600,
        cancelled: () -> Boolean = { false },
        onDone: (String) -> Unit
    ) {
        web.evaluateJavascript(OrderTabs.expandAccordionJs()) { raw ->
            if (cancelled()) return@evaluateJavascript
            val obj = parse(raw)
            val tried = obj.optInt("tried")
            val clicked = obj.optInt("clicked")
            val before = obj.optInt("before")
            val note = obj.optString("note")
            if (clicked <= 0) {
                val msg = if (tried <= 0) "아코디언 대상없음"
                else "아코디언 클릭0(시도$tried" + (if (note.isNotBlank()) "·$note" else "") + ")"
                onDone(msg)
                return@evaluateJavascript
            }
            val deadline = System.currentTimeMillis() + maxWaitMs
            fun poll() {
                if (cancelled()) return
                web.evaluateJavascript(OrderTabs.accordionLenJs()) { raw2 ->
                    if (cancelled()) return@evaluateJavascript
                    val len = parse(raw2).optInt("len")
                    if (len > before + 30) {
                        onDone("아코디언 펼침 클릭$clicked" + (if (note.isNotBlank()) "($note)" else "") +
                            "·글자+" + (len - before))
                    } else if (System.currentTimeMillis() >= deadline) {
                        onDone("아코디언 펼침 클릭$clicked" + (if (note.isNotBlank()) "($note)" else "") +
                            "·글자증가없음")
                    } else {
                        handler.postDelayed({ poll() }, 350)
                    }
                }
            }
            handler.postDelayed({ poll() }, 400)
        }
    }
}
