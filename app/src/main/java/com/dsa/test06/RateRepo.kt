package com.dsa.test06

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object RateRepo {
var rate: Double = 1350.0
private set

fun fetch(onResult: (Double) -> Unit) {
Thread {
var result = rate
try {
val url = URL("https://open.er-api.com/v6/latest/USD")
val conn = url.openConnection() as HttpURLConnection
conn.connectTimeout = 8000
conn.readTimeout = 8000
val text = conn.inputStream.bufferedReader().use { it.readText() }
val krw = JSONObject(text).getJSONObject("rates").getDouble("KRW")
result = krw
rate = krw
} catch (e: Exception) {
// 실패 시 기존 환율 유지
}
Handler(Looper.getMainLooper()).post { onResult(result) }
}.start()
}
}
