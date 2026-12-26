package com.dsa.test06

import java.net.URLEncoder
import java.util.Locale

/**
 * v1.37: 외부 API 키·공공데이터 없이 편명·날짜로 실시간 운항정보를 검색 엔진에 바로 연결한다.
 *  - 편명 정규화: "ke 703" / "KE-703" → "KE703"
 *  - 날짜 정규화: "2027.02.15" / "2027/2/15" / "20270215" → "2027-02-15"
 *  - 네이버 운항정보 검색(기본) · 구글 항공편 검색(보조) URL 생성
 * Android 의존 없는 순수 로직(단위 테스트 대상).
 */
object FlightLookup {
    private val flightLike = Regex("^(?=.*[A-Z])[A-Z0-9]{2}\\d{3,4}$")
    private val dateSepRe = Regex("^(20\\d{2})[./-](\\d{1,2})[./-](\\d{1,2})$")
    private val dateCompactRe = Regex("^(20\\d{2})(\\d{2})(\\d{2})$")

    /** "ke 703" · "KE-703" · " ke703 " → "KE703". */
    fun normalizeFlight(raw: String): String =
        raw.uppercase(Locale.ROOT).replace(Regex("[\\s\\-_.]"), "").trim()

    /** 항공사 코드 2자리 + 숫자 3~4자리(KE703·7C123·OZ102 등)인지. */
    fun isFlightLike(flight: String): Boolean = flightLike.matches(normalizeFlight(flight))

    /** "2027.02.15" · "2027/2/15" · "20270215" → "2027-02-15". 형식을 모르면 다듬은 원문 그대로. */
    fun normalizeDate(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return ""
        val m = dateSepRe.find(s)
        if (m != null) {
            return "%04d-%02d-%02d".format(
                Locale.US, m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()
            )
        }
        val c = dateCompactRe.find(s)
        if (c != null) {
            return "%04d-%02d-%02d".format(
                Locale.US, c.groupValues[1].toInt(), c.groupValues[2].toInt(), c.groupValues[3].toInt()
            )
        }
        return s
    }

    /** 검색어에 넣을 "KE703 2027-02-15" (날짜가 비어 있으면 편명만). */
    fun query(flight: String, date: String): String =
        listOf(normalizeFlight(flight), normalizeDate(date))
            .filter { it.isNotBlank() }
            .joinToString(" ")

    private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")

    /** 네이버 운항정보 검색 (기본). 편명이 비어 있으면 "". */
    fun naverUrl(flight: String, date: String): String {
        val f = normalizeFlight(flight)
        if (f.isBlank()) return ""
        val q = listOf(f, normalizeDate(date), "운항정보")
            .filter { it.isNotBlank() }
            .joinToString(" ")
        return "https://search.naver.com/search.naver?query=" + encode(q)
    }

    /** 구글 항공편 검색 (보조). 편명이 비어 있으면 "". */
    fun googleUrl(flight: String, date: String): String {
        val f = normalizeFlight(flight)
        if (f.isBlank()) return ""
        val q = listOf(f, normalizeDate(date), "flight")
            .filter { it.isNotBlank() }
            .joinToString(" ")
        return "https://www.google.com/search?q=" + encode(q)
    }
}
