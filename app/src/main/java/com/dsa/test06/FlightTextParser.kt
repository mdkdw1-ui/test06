package com.dsa.test06

import java.time.LocalDate
import java.util.Locale

/**
 * v1.37: 항공권·e티켓·교환권·예약 문자·영수증 OCR 글자에서 출국 정보를 뽑는다.
 * 외부 API 키 없이 순수 로직으로만 동작하며 단위 테스트 대상이다.
 *
 *  - 출국일: YYYY-MM-DD / YYYY.MM.DD / YYYY/MM/DD / YYYY년 M월 D일,
 *            출국 라벨이 있을 때만 MM/DD·M월 D일(연도는 오늘 기준 가장 가까운 출국일)
 *  - 편명: KE703, TW601, 7C123, OZ102, "KE 703" 등
 *  - 출발 시간: HH:mm, 오전/오후 H:mm, "10:15 출발", "출발 10:15", "출국시간 10:15"
 *  - 터미널: T1/T2, 제1터미널/제2터미널, 1터미널/2터미널, 터미널 1/2, 탑승동
 *  - 공항: 인천공항·김포공항 등
 */
object FlightTextParser {

    data class Extracted(
        val date: String = "",
        val flight: String = "",
        val time: String = "",
        val terminal: String = "",
        val airport: String = "",
        val dateStrong: Boolean = false
    ) {
        fun isEmpty(): Boolean =
            date.isBlank() && flight.isBlank() && time.isBlank() &&
                terminal.isBlank() && airport.isBlank()

        /** 기억·폼에 저장할 터미널/공항 메모 (예: "T2", "김포공항 T1", "인천공항"). */
        fun terminalMemo(): String = memoOf(airport, terminal)

        /** "2027-02-15 · 10:15 · KE703 · T2" */
        fun summaryLabel(): String = listOf(date, time, flight, terminalMemo())
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString(" · ")
    }

    internal fun memoOf(airport: String, terminal: String): String = when {
        terminal.isNotBlank() && airport.isNotBlank() && airport != "인천공항" -> "$airport $terminal"
        terminal.isNotBlank() -> terminal
        else -> airport
    }

    // ---------- 날짜 ----------

    private val fullDateRe = Regex("(20\\d{2})\\s*[-./년]\\s*(\\d{1,2})\\s*[-./월]\\s*(\\d{1,2})\\s*일?")
    private val monthDayRe = Regex("(?<![0-9])(\\d{1,2})\\s*[/월.]\\s*(\\d{1,2})\\s*일?(?![0-9])")
    private val departureDateLabels = listOf(
        "출국일시", "출국일자", "출국일", "출국예정일", "출국예정", "출국정보", "출국 시간", "출국",
        "탑승일시", "탑승일자", "탑승일", "탑승",
        "출발일시", "출발일자", "출발일", "출발 예정", "출발예정",
        "여행일", "가는날", "DEPARTURE DATE", "DEPARTURE", "DEPART", "DATE"
    )
    private val flightLineHints = listOf(
        "편명", "항공편", "출국", "탑승", "출발", "공항", "터미널", "탑승동",
        "FLIGHT", "AIRPORT", "TERMINAL", "BOARDING", "DEPARTURE"
    )

    private fun findDate(text: String, today: LocalDate): Pair<String, Boolean>? {
        val upper = text.uppercase(Locale.ROOT)
        // 1) 전체 날짜 — 출국 라벨 바로 뒤(3점) > 편명·터미널·출발과 같은 줄(2점) > 그 밖(1점)
        var bestDate: String? = null
        var bestScore = 0
        for (m in fullDateRe.findAll(upper)) {
            val d = try {
                LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
            } catch (e: Exception) {
                continue
            }
            val lineStart = upper.lastIndexOf('\n', m.range.first).let { if (it < 0) 0 else it + 1 }
            val lineEnd = upper.indexOf('\n', m.range.last).let { if (it < 0) upper.length else it }
            val line = upper.substring(lineStart, lineEnd)
            val before = upper.substring(maxOf(lineStart, m.range.first - 24), m.range.first)
            var score = 1
            if (departureDateLabels.any { before.contains(it) }) score = 3
            else if (flightLineHints.any { line.contains(it) }) score = 2
            if (score > bestScore) {
                bestScore = score
                bestDate = d.toString()
            }
        }
        if (bestDate != null) return Pair(bestDate, bestScore >= 2)

        // 2) 라벨이 있을 때만 MM/DD·M월 D일 — 연도는 오늘 기준 가장 가까운 출국일(지났으면 내년)
        for (label in departureDateLabels) {
            var from = 0
            while (true) {
                val idx = upper.indexOf(label, from)
                if (idx < 0) break
                val tail = upper.substring(idx + label.length, minOf(upper.length, idx + label.length + 20))
                val line = tail.substringBefore('\n')
                val m = monthDayRe.find(line)
                if (m != null) {
                    val mo = m.groupValues[1].toInt()
                    val dd = m.groupValues[2].toInt()
                    val d = try {
                        var x = LocalDate.of(today.year, mo, dd)
                        if (x.isBefore(today)) x = x.plusYears(1)
                        x
                    } catch (e: Exception) {
                        null
                    }
                    if (d != null) return Pair(d.toString(), true)
                }
                from = idx + label.length
            }
        }
        return null
    }

    // ---------- 편명 ----------

    private val flightRe = Regex("(?<![A-Z0-9])([A-Z0-9]{2})\\s?-?(\\d{3,4})(?![A-Z0-9])")
    private val badDesignators = setOf("NO", "T1", "T2", "T3", "TV", "PC", "KT", "ID", "IP")
    private val airlineLabels = listOf("편명", "항공편", "FLIGHT NO", "FLIGHT", "항공기")
    private val flightHints = listOf(
        "출국", "탑승", "출발", "공항", "터미널", "탑승동",
        "AIRPORT", "TERMINAL", "ICN", "GMP", "BOARDING", "DEPARTURE"
    )

    private fun findFlight(text: String): String {
        val upper = text.uppercase(Locale.ROOT)
        var bestCode = ""
        var bestScore = -1
        for (m in flightRe.findAll(upper)) {
            val des = m.groupValues[1]
            val code = des + m.groupValues[2]
            if (des in badDesignators) continue
            if (des[0].isDigit() && des[1].isDigit()) continue
            if (!FlightLookup.isFlightLike(code)) continue
            val lineStart = upper.lastIndexOf('\n', m.range.first).let { if (it < 0) 0 else it + 1 }
            val lineEnd = upper.indexOf('\n', m.range.last).let { if (it < 0) upper.length else it }
            val line = upper.substring(lineStart, lineEnd)
            val before = upper.substring(maxOf(lineStart, m.range.first - 20), m.range.first)
            var score = 0
            if (airlineLabels.any { line.contains(it) }) score += 100
            if (airlineLabels.any { before.contains(it) }) score += 50
            if (flightHints.any { line.contains(it) }) score += 30
            if (Regex("\\d{1,2}:\\d{2}").containsMatchIn(line)) score += 20
            if (fullDateRe.containsMatchIn(line) || monthDayRe.containsMatchIn(line)) score += 20
            if (score > bestScore) {
                bestScore = score
                bestCode = code
            }
        }
        return bestCode
    }

    // ---------- 시간 ----------

    private val timeTokenRe =
        Regex("(?<![0-9])(오전|오후|AM|PM|A\\.M\\.|P\\.M\\.)?[ \\t]*([01]?\\d|2[0-3])[ \\t]*[:시][ \\t]*([0-5]\\d)[ \\t]*분?(?![0-9:])")
    private val departTimeLabels = listOf("출발", "출국", "DEPART", "DEP ", "DEP:", "TAKEOFF", "이륙")
    private val boardingTimeLabels = listOf("탑승", "BOARDING", "BOARD")
    private val arrivalHints = listOf("도착", "ARRIVAL", "ARRIVE")
    private val durationHints = listOf("비행", "소요", "DURATION", "FLIGHT TIME")

    private data class TimeHit(val time: String, val score: Int, val index: Int)

    private fun tokenToTime(meridiem: String, h: Int, m: Int): String {
        var hh = h
        when {
            meridiem.startsWith("오전") || meridiem == "AM" || meridiem.startsWith("A.") -> if (hh == 12) hh = 0
            meridiem.startsWith("오후") || meridiem == "PM" || meridiem.startsWith("P.") -> if (hh < 12) hh += 12
        }
        if (hh !in 0..23) return ""
        return "%02d:%02d".format(Locale.US, hh, m)
    }

    /** 문자열 전체가 시간 토큰이면 "HH:mm". "오전 9:05"·"9:05"·"21:30" 지원, 아니면 "". */
    fun normalizeTimeToken(raw: String): String {
        val s = raw.trim()
        if (s.isBlank()) return ""
        val m = timeTokenRe.matchEntire(s.uppercase(Locale.ROOT)) ?: return ""
        return tokenToTime(m.groupValues[1], m.groupValues[2].toInt(), m.groupValues[3].toInt())
    }

    private fun timeHits(text: String): List<TimeHit> {
        val upper = text.uppercase(Locale.ROOT)
        val out = mutableListOf<TimeHit>()
        for (m in timeTokenRe.findAll(upper)) {
            val mer = m.groupValues[1]
            val afterPeek = upper.substring(m.range.last + 1, minOf(upper.length, m.range.last + 6)).trimStart()
            val trail = when {
                afterPeek.startsWith("AM") || afterPeek.startsWith("A.M") -> "AM"
                afterPeek.startsWith("PM") || afterPeek.startsWith("P.M") -> "PM"
                afterPeek.startsWith("오전") -> "오전"
                afterPeek.startsWith("오후") -> "오후"
                else -> ""
            }
            val time = tokenToTime(mer.ifBlank { trail }, m.groupValues[2].toInt(), m.groupValues[3].toInt())
            if (time.isBlank()) continue
            val lineStart = upper.lastIndexOf('\n', m.range.first).let { if (it < 0) 0 else it + 1 }
            val lineEnd = upper.indexOf('\n', m.range.last).let { if (it < 0) upper.length else it }
            val line = upper.substring(lineStart, lineEnd)
            val before = upper.substring(maxOf(lineStart, m.range.first - 12), m.range.first)
            val after = upper.substring(m.range.last + 1, minOf(lineEnd, m.range.last + 12))
            val near = before + " " + after
            var score = 0
            if (durationHints.any { before.contains(it) }) {
                // "비행시간 2:05"·"소요시간"은 출발 시각이 아니다
                score = -1
            } else {
                if (departTimeLabels.any { near.contains(it) }) score += 100
                else if (boardingTimeLabels.any { near.contains(it) }) score += 60
                if (arrivalHints.any { near.contains(it) }) score -= 30
                if (flightRe.containsMatchIn(line)) score += 40
                if (fullDateRe.containsMatchIn(line)) score += 20
            }
            out.add(TimeHit(time, score, m.range.first))
        }
        return out
    }

    /** 출발·탑승 라벨이나 편명·날짜 줄에 붙은(강한) 출발 시간만. 없으면 "". */
    fun timeOf(text: String): String {
        if (text.isBlank()) return ""
        return timeHits(ImportParser.normalizeReceiptText(text))
            .filter { it.score > 0 }
            .maxByOrNull { it.score }?.time ?: ""
    }

    // ---------- 터미널·공항 ----------

    private val terminalKorRe =
        Regex("(?:제\\s*)?([12])\\s*(?:여객\\s*)?터미널|터미널\\s*(?:제\\s*)?([12])(?![0-9])")
    private val terminalTRe = Regex("(?<![A-Z0-9])T\\s?([12])(?![0-9])")
    private val concourseRe = Regex("탑승동")

    /** "T1"·"T2"·"탑승동" 중 하나, 없으면 "". */
    fun terminalOf(text: String): String {
        val upper = text.uppercase(Locale.ROOT)
        terminalKorRe.find(upper)?.let { m ->
            val n = m.groupValues[1].ifBlank { m.groupValues[2] }.toIntOrNull()
            if (n == 1 || n == 2) return "T$n"
        }
        terminalTRe.find(upper)?.let { m -> return "T" + m.groupValues[1] }
        if (concourseRe.containsMatchIn(upper)) return "탑승동"
        return ""
    }

    private val airports = listOf(
        "인천국제공항" to "인천공항", "인천공항" to "인천공항", "INCHEON" to "인천공항", "ICN" to "인천공항",
        "김포국제공항" to "김포공항", "김포공항" to "김포공항", "GIMPO" to "김포공항", "GMP" to "김포공항",
        "김해국제공항" to "김해공항", "김해공항" to "김해공항", "PUS" to "김해공항",
        "제주국제공항" to "제주공항", "제주공항" to "제주공항", "CJU" to "제주공항",
        "대구국제공항" to "대구공항", "대구공항" to "대구공항", "TAE" to "대구공항",
        "청주국제공항" to "청주공항", "청주공항" to "청주공항", "CJJ" to "청주공항"
    )

    /** "인천공항"·"김포공항" 등, 없으면 "". */
    fun airportOf(text: String): String {
        val upper = text.uppercase(Locale.ROOT)
        for ((k, v) in airports) if (upper.contains(k)) return v
        return ""
    }

    /** 터미널/공항 메모: "T2", "김포공항 T1", "인천공항". */
    fun terminalMemoOf(text: String): String {
        if (text.isBlank()) return ""
        val t = ImportParser.normalizeReceiptText(text)
        return memoOf(airportOf(t), terminalOf(t))
    }

    /** 사용자가 입력한 터미널/공항 메모 정규화: "t2"→"T2", "인천공항 제2터미널"→"T2", "김포공항 1터미널"→"김포공항 T1". */
    fun normalizeTerminalMemo(raw: String): String {
        val s = raw.replace(Regex("\\s+"), " ").trim()
        if (s.isBlank()) return ""
        return terminalMemoOf(s).ifBlank { s.take(40) }
    }

    // ---------- 전체 추출 ----------

    /**
     * 항공권·e티켓·교환권·예약 문자·영수증 글자에서 출국일·편명·출발시간·터미널·공항을 한꺼번에 뽑는다.
     * @param today MM/DD 형식의 연도를 정할 기준 날짜 (기본 오늘)
     */
    fun extract(raw: String, today: LocalDate = LocalDate.now()): Extracted {
        if (raw.isBlank()) return Extracted()
        val text = ImportParser.normalizeReceiptText(raw)
        val date = findDate(text, today)
        val flight = findFlight(text)
        val hits = timeHits(text)
        val strongTime = hits.filter { it.score > 0 }.maxByOrNull { it.score }?.time
        val time = strongTime ?: hits.firstOrNull()?.time ?: ""
        return Extracted(
            date = date?.first ?: "",
            flight = flight,
            time = time,
            terminal = terminalOf(text),
            airport = airportOf(text),
            dateStrong = date?.second ?: false
        )
    }
}
