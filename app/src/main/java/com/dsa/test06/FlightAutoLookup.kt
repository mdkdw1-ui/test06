package com.dsa.test06

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * v1.39: API 키 없이 '날짜 + 편명'으로 출발 '예정 시각'과 터미널을 자동 조회한다.
 *
 * 2026-12-27 이 작업 환경에서 curl로 직접 검증한 공개 소스만 사용한다(우선순위 순):
 *  1) 인천국제공항 공사 공식 '여객 출발 정기 운항편' JSON — API 키·로그인 없음
 *     GET https://airport.kr/depReg/ap_ko/getPasRegSchList.do?airportCode=ALL  (약 1.4MB, 24시간 캐시)
 *     각 편의 stime(출발시간)·terminal(T1/T2)·gigan(유효기간 2026.12.10~2027.03.27)·
 *     요일별 운항(Y/N)을 내려주므로 2027-02-15 같은 먼 미래 날짜도 '그 날짜에 운항하는 정기편'인지
 *     판정할 수 있다. 실측: MU268 → 16:05 · T1 · 2026.12.10~2027.03.27 · 매일(Y) · 옌타이.
 *  2) 인천국제공항 공식 '여객 출발 시간표' JSON (오늘 ± 약 2주만 제공)
 *     GET https://airport.kr/dep/ap_ko/getDepPasSchList.do?daySel=YYYYMMDD&fromTime=0000&toTime=2359&curDate=YYYYMMDD
 *     실측: 오늘(2026-12-27) MU268 → 16:05 · T1. 2027-02-15는 목록이 비어 있음(정기편으로 커버).
 *  3) Avionio 공개 운항정보 페이지 — HTML, JSON-LD + 터미널 카드 (약 37KB, 오늘 편만)
 *     GET https://www.avionio.com/en/flight/mu-268
 *     실측: MU268 → 2026-12-27T16:05 · 인천(ICN) · 터미널 1. 출발·도착 현지 시각이 모두 있어
 *     자정 넘는 국제선(EK323 23:40 → 다음 날 05:05)의 도착 현지 날짜·시간대·UTC를 함께 보존한다.
 *
 *  참고(실측): 네이버 모바일/PC 검색 HTML은 HTTP GET에 403 "검색 서비스 이용이 제한되었습니다"(자동 조회 차단),
 *  구글 검색 HTML은 JS 리다이렉트만 내려와 앱에서 조용히 파싱할 수 없다. 그래서 쓰지 않고
 *  실패 시에는 빈 칸을 그대로 두고 기존 '✈ 편명 조회' 버튼(외부 브라우저)과 FlightMemory 이전 기록 칩으로 안내한다.
 *
 * 원칙(v1.39):
 *  - 날짜는 '출발 공항 현지 기준 운항일'로 해석한다.
 *  - 편명은 항공사 코드 + 숫자 번호로 분리·정규화한다("mu 268" → MU268, MU + 268).
 *  - 그 날짜에 운항하는 후보가 여러 개(노선·시각이 다름)면 임의로 하나를 고르지 않고 후보 목록을 돌려준다.
 *  - 결과가 없거나 타임아웃·오프라인·파싱 실패면 추측하지 않는다(빈 결과).
 *  - 시각은 '예정 시각'이며 출발/도착의 현지 날짜·IANA 시간대·UTC를 함께 보존한다(단순 '+1일' 규칙 없음).
 *  - 사용자가 직접 고친 칸(USER)은 재조회·새로고침으로 절대 덮어쓰지 않는다.
 *
 * Android 의존 없는 순수 로직(파서·자동입력 규칙·상태 문구)은 단위 테스트 대상이다.
 */

/** 편명 분해 결과: "mu 268" → code=MU, number=268, normalized=MU268. */
data class FlightId(val code: String, val number: String, val normalized: String)

/** 출발/도착 한 지점. localDate·localTime 은 그 공항의 현지 기준이며 zoneId 는 IANA 시간대다. */
data class FlightTimePoint(
    val airportCode: String = "",
    val airportName: String = "",
    val localDate: String = "",
    val localTime: String = "",
    val zoneId: String = "",
    val utc: String = ""
)

/** 자동 조회 후보 한 건. */
data class FlightAutoResult(
    val flight: String,
    val airlineCode: String,
    val flightNumber: String,
    /** 예정 출발 시각 HH:MM (출발 공항 현지). */
    val time: String,
    val terminal: String,
    val airport: String = "",
    val airportCode: String = "",
    val airline: String = "",
    val destination: String = "",
    val destinationCode: String = "",
    val departure: FlightTimePoint = FlightTimePoint(),
    /** 도착 정보가 소스에 있을 때만 채운다(인천공항 정기편 JSON에는 없음). */
    val arrival: FlightTimePoint? = null,
    val source: FlightAutoSource = FlightAutoSource.ICN_REGULAR,
    /** true = 정기 스케줄 기반 → 화면에 "정기편 기준 · 확인 권장"을 붙인다. */
    val regular: Boolean = true,
    /** 요청한 날짜가 그 편의 운항일(유효기간·요일·운항 날짜)과 정확히 맞았는지. */
    val dateMatched: Boolean = false
) {
    /** 후보 목록 문구: "인천공항 → 옌타이 · 16:05 · T1". */
    fun routeLabel(): String {
        val from = airport.ifBlank { airportCode }
        val to = destination.ifBlank { destinationCode }
        val route = listOf(from, to).filter { it.isNotBlank() }.joinToString(" → ")
        val t = listOf(time, terminal).filter { it.isNotBlank() }.joinToString(" · ")
        return listOf(route, t).filter { it.isNotBlank() }.joinToString(" · ")
    }

    /** 같은 후보인지 비교하는 키 (중복 행 제거용). */
    fun signature(): String = listOf(time, terminal, airportCode, destinationCode, destination).joinToString("|")
}

enum class FlightAutoSource(val label: String, val liveLabel: String, val priority: Int) {
    ICN_REGULAR("인천공항 정기 운항편", "인천공항 정기 운항편", 1),
    ICN_LIVE("인천공항 출발 시간표", "인천공항 오늘 출항 정보", 2),
    AVIONIO("Avionio", "오늘 운항정보", 3)
}

/** 조회 결과: 후보가 0개(없음) / 1개(확정) / 2개 이상(노선 선택 필요). */
data class FlightLookupOutcome(val candidates: List<FlightAutoResult> = emptyList()) {
    val isEmpty: Boolean get() = candidates.isEmpty()
    val ambiguous: Boolean get() = candidates.size > 1
    val single: FlightAutoResult? get() = if (candidates.size == 1) candidates[0] else null
}

object FlightAutoLookup {
    /** 입력이 멈춘 뒤 자동 조회까지 기다리는 시간(ms). */
    const val DEBOUNCE_MS = 800L

    const val ICN_REGULAR_URL = "https://airport.kr/depReg/ap_ko/getPasRegSchList.do?airportCode=ALL"
    const val ICN_LIVE_BASE = "https://airport.kr/dep/ap_ko/getDepPasSchList.do"
    const val AVIONIO_BASE = "https://www.avionio.com/en/flight/"
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    /** 정기편 JSON을 다시 받지 않고 쓰는 기간(24시간). */
    const val CACHE_TTL_MS = 24L * 60 * 60 * 1000

    /** 실시간 출발 시간표를 시도할 날짜 범위(오늘 기준 ±14일). */
    const val LIVE_WINDOW_DAYS = 14L

    // ===================== 공항 IANA 시간대 =====================

    private val airportZones = mapOf(
        // 한국
        "ICN" to "Asia/Seoul", "GMP" to "Asia/Seoul", "CJU" to "Asia/Seoul", "PUS" to "Asia/Seoul",
        "TAE" to "Asia/Seoul", "CJJ" to "Asia/Seoul", "KWJ" to "Asia/Seoul", "RSU" to "Asia/Seoul",
        // 중국·홍콩·대만
        "YNT" to "Asia/Shanghai", "PVG" to "Asia/Shanghai", "SHA" to "Asia/Shanghai", "PEK" to "Asia/Shanghai",
        "PKX" to "Asia/Shanghai", "CAN" to "Asia/Shanghai", "SZX" to "Asia/Shanghai", "TAO" to "Asia/Shanghai",
        "DLC" to "Asia/Shanghai", "SHE" to "Asia/Shanghai", "HRB" to "Asia/Shanghai", "CGO" to "Asia/Shanghai",
        "TSN" to "Asia/Shanghai", "NKG" to "Asia/Shanghai", "HGH" to "Asia/Shanghai", "CTU" to "Asia/Shanghai",
        "KMG" to "Asia/Shanghai", "XIY" to "Asia/Shanghai", "CSX" to "Asia/Shanghai", "XMN" to "Asia/Shanghai",
        "HKG" to "Asia/Hong_Kong", "MFM" to "Asia/Macau", "TPE" to "Asia/Taipei", "KHH" to "Asia/Taipei",
        // 일본
        "NRT" to "Asia/Tokyo", "HND" to "Asia/Tokyo", "KIX" to "Asia/Tokyo", "FUK" to "Asia/Tokyo",
        "NGO" to "Asia/Tokyo", "CTS" to "Asia/Tokyo", "OKA" to "Asia/Tokyo", "KOJ" to "Asia/Tokyo",
        "KMJ" to "Asia/Tokyo", "KMQ" to "Asia/Tokyo", "HIJ" to "Asia/Tokyo", "SDJ" to "Asia/Tokyo",
        // 동남아시아
        "BKK" to "Asia/Bangkok", "CNX" to "Asia/Bangkok", "SIN" to "Asia/Singapore", "KUL" to "Asia/Kuala_Lumpur",
        "MNL" to "Asia/Manila", "CEB" to "Asia/Manila", "CGK" to "Asia/Jakarta", "DPS" to "Asia/Makassar",
        "SGN" to "Asia/Ho_Chi_Minh", "HAN" to "Asia/Ho_Chi_Minh", "DAD" to "Asia/Ho_Chi_Minh",
        "CXR" to "Asia/Ho_Chi_Minh", "PQC" to "Asia/Ho_Chi_Minh", "VTE" to "Asia/Vientiane",
        "PNH" to "Asia/Phnom_Penh", "RGN" to "Asia/Yangon",
        // 중동·유럽
        "DXB" to "Asia/Dubai", "AUH" to "Asia/Dubai", "DOH" to "Asia/Qatar", "IST" to "Europe/Istanbul",
        "LHR" to "Europe/London", "CDG" to "Europe/Paris", "FRA" to "Europe/Berlin", "MUC" to "Europe/Berlin",
        "AMS" to "Europe/Amsterdam", "FCO" to "Europe/Rome", "MAD" to "Europe/Madrid", "PRG" to "Europe/Prague",
        "ZRH" to "Europe/Zurich", "VIE" to "Europe/Vienna", "HEL" to "Europe/Helsinki", "ARN" to "Europe/Stockholm",
        "WAW" to "Europe/Warsaw", "BUD" to "Europe/Budapest",
        // 미주·오세아니아
        "LAX" to "America/Los_Angeles", "SFO" to "America/Los_Angeles", "SEA" to "America/Los_Angeles",
        "JFK" to "America/New_York", "EWR" to "America/New_York", "BOS" to "America/New_York",
        "IAD" to "America/New_York", "ATL" to "America/New_York", "ORD" to "America/Chicago",
        "DFW" to "America/Chicago", "YVR" to "America/Vancouver", "YYZ" to "America/Toronto",
        "HNL" to "Pacific/Honolulu", "GUM" to "Pacific/Guam", "SYD" to "Australia/Sydney",
        "MEL" to "Australia/Melbourne", "BNE" to "Australia/Brisbane", "AKL" to "Pacific/Auckland"
    )

    /** IATA 공항 코드 → IANA 시간대. 모르면 "". */
    fun zoneFor(airportCode: String): String =
        airportZones[airportCode.trim().uppercase(Locale.ROOT)] ?: ""

    /** 현지 날짜·시각과 IANA 시간대로 UTC ISO-8601(예: 2027-02-15T07:05:00Z)을 계산한다. */
    fun utcInstant(localDate: String, localTime: String, zoneId: String): String {
        if (localDate.isBlank() || localTime.isBlank() || zoneId.isBlank()) return ""
        return try {
            val d = LocalDate.parse(localDate)
            val t = LocalTime.parse(localTime)
            d.atTime(t).atZone(ZoneId.of(zoneId)).toInstant().toString()
        } catch (e: Exception) {
            ""
        }
    }

    /** 공항 코드·이름·현지 날짜·현지 시각 → FlightTimePoint (시간대는 코드로 찾는다). */
    fun timePoint(airportCode: String, airportName: String, localDate: String, localTime: String): FlightTimePoint {
        val code = airportCode.trim().uppercase(Locale.ROOT)
        val zone = zoneFor(code)
        return FlightTimePoint(
            airportCode = code,
            airportName = airportName,
            localDate = localDate,
            localTime = localTime,
            zoneId = zone,
            utc = utcInstant(localDate, localTime, zone)
        )
    }

    // ===================== 입력 판정 · 편명 분해 · URL =====================

    /** "mu 268"·"KE-703"·"7c 123" → FlightId(code, number, normalized). 형식이 아니면 null. */
    fun parseFlight(raw: String): FlightId? {
        val f = FlightLookup.normalizeFlight(raw)
        val m = Regex("^([A-Z0-9]{2})(\\d{3,4})$").find(f) ?: return null
        return FlightId(code = m.groupValues[1], number = m.groupValues[2], normalized = f)
    }

    /** "2027.02.15"·"20270215" 등을 날짜로. 형식이 틀리거나 없는 날짜(2027-02-29 등)면 null. */
    fun parseDateOrNull(raw: String): LocalDate? {
        val iso = FlightLookup.normalizeDate(raw)
        if (iso.isBlank()) return null
        return try {
            LocalDate.parse(iso)
        } catch (e: Exception) {
            null
        }
    }

    /** 자동 조회를 시작할 수 있는 입력인가 (날짜 유효 + 편명이 MU268 같은 형식). */
    fun isReady(date: String, flight: String): Boolean =
        parseDateOrNull(date) != null && parseFlight(flight) != null

    /** "2027-02-15" → "20270215" (인천공항 시간표 파라미터 형식). */
    fun compactDate(date: String): String = date.replace("-", "").trim()

    /** 인천공항 오늘(근처) 출발 시간표 JSON 주소. */
    fun icnLiveUrl(dateIso: String): String {
        val c = compactDate(dateIso)
        return "$ICN_LIVE_BASE?daySel=$c&fromTime=0000&toTime=2359&curDate=$c"
    }

    /** Avionio 편명 페이지 주소: "MU268" → ".../en/flight/mu-268". */
    fun avionioUrl(flight: String): String {
        val id = parseFlight(flight) ?: return ""
        return AVIONIO_BASE + id.code.lowercase(Locale.ROOT) + "-" + id.number
    }

    /** 오늘 근처 날짜면 공식 실시간 출발 시간표를 한 번 더 확인한다. */
    fun shouldTryLive(date: LocalDate, today: LocalDate): Boolean =
        kotlin.math.abs(ChronoUnit.DAYS.between(today, date)) <= LIVE_WINDOW_DAYS

    /** 결과 시각 표시(한국 시간 HH:mm). */
    fun clockLabel(now: Instant = Instant.now()): String =
        DateTimeFormatter.ofPattern("HH:mm", Locale.US).withZone(ZoneId.of("Asia/Seoul")).format(now)

    // ===================== ① 인천공항 공식 정기 운항편 =====================

    private val giganRe = Regex(
        "(\\d{4})\\s*\\.\\s*(\\d{1,2})\\s*\\.\\s*(\\d{1,2})\\s*~\\s*(\\d{4})\\s*\\.\\s*(\\d{1,2})\\s*\\.\\s*(\\d{1,2})"
    )
    private val weekdayKeys = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")

    private fun parseGigan(raw: String): Pair<LocalDate, LocalDate>? {
        val m = giganRe.find(raw) ?: return null
        return try {
            val a = m.groupValues
            Pair(
                LocalDate.of(a[1].toInt(), a[2].toInt(), a[3].toInt()),
                LocalDate.of(a[4].toInt(), a[5].toInt(), a[6].toInt())
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun daysMask(o: JSONObject): Int {
        var mask = 0
        for (i in weekdayKeys.indices) {
            if (o.optString(weekdayKeys[i]).equals("Y", ignoreCase = true)) mask = mask or (1 shl i)
        }
        return mask
    }

    /** "T1"·"T2"·"1"·"2"·"제1터미널" → "T1"/"T2", 그 밖은 다듬은 원문. */
    fun normalizeTerminal(raw: String): String {
        val s = raw.trim().uppercase(Locale.ROOT)
        if (s.isBlank()) return ""
        val kor = Regex("(?:제\\s*)?([12])\\s*(?:여객\\s*)?터미널|터미널\\s*([12])").find(s)
        if (kor != null) {
            val n = kor.groupValues[1].ifBlank { kor.groupValues[2] }
            return "T$n"
        }
        val t = Regex("^T\\s?([12])$").find(s)
        if (t != null) return "T" + t.groupValues[1]
        if (s == "1" || s == "2") return "T$s"
        return raw.trim().take(40)
    }

    /**
     * 인천공항 공식 정기 운항편 JSON에서 '그 날짜(출발 공항 현지 운항일)'에 실제로 운항하는 행만 고른다.
     *  - 유효기간(gigan) 안 + 그 요일 운항(Y) 둘 다 맞아야 후보.
     *  - 유효기간이 없거나 날짜가 틀리면 후보가 아니다(추측 금지).
     *  - 노선·시각·터미널이 같은 중복 행(같은 편의 기간 분할 행)은 하나로 합친다.
     *  - 노선·시각이 다른 후보가 여러 개면 모두 돌려준다(사용자가 선택).
     */
    fun parseIcnRegularAll(jsonText: String, flight: String, date: String): List<FlightAutoResult> {
        val id = parseFlight(flight) ?: return emptyList()
        val d = parseDateOrNull(date) ?: return emptyList()
        if (jsonText.isBlank()) return emptyList()
        val arr = try {
            JSONObject(jsonText).optJSONArray("scheduleList")
        } catch (e: Exception) {
            null
        } ?: return emptyList()

        val out = LinkedHashMap<String, FlightAutoResult>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (FlightLookup.normalizeFlight(o.optString("fnumber")) != id.normalized) continue
            val time = FlightMemory.normalizeTime(o.optString("stime"))
            if (time.isBlank()) continue
            val range = parseGigan(o.optString("gigan")) ?: continue
            if (d.isBefore(range.first) || d.isAfter(range.second)) continue
            val mask = daysMask(o)
            if ((mask and (1 shl (d.dayOfWeek.value - 1))) == 0) continue
            val terminal = normalizeTerminal(o.optString("terminal"))
            val destCode = o.optString("p1Code").trim().uppercase(Locale.ROOT)
            // 정기편 표는 airportKname, 실시간 표는 airportName1Ko 를 쓴다
            val destName = o.optString("airportKname").trim().ifBlank { o.optString("airportName1Ko").trim() }
            val r = FlightAutoResult(
                flight = id.normalized,
                airlineCode = id.code,
                flightNumber = id.number,
                time = time,
                terminal = terminal,
                airport = "인천공항",
                airportCode = "ICN",
                airline = o.optString("airlineNameKo"),
                destination = destName.ifBlank { destCode },
                destinationCode = destCode,
                departure = timePoint("ICN", "인천공항", d.toString(), time),
                arrival = null,
                source = FlightAutoSource.ICN_REGULAR,
                regular = true,
                dateMatched = true
            )
            if (!out.containsKey(r.signature())) out[r.signature()] = r
        }
        return out.values.sortedWith(compareBy({ it.time }, { it.terminal }, { it.destinationCode }))
    }

    // ===================== ② 인천공항 공식 오늘 출발 시간표 =====================

    /** 인천공항 출발 시간표 JSON에서 그 날짜(sdate)·편명 행만 찾는다. (오늘 근처 날짜만 데이터 있음) */
    fun parseIcnLiveAll(jsonText: String, flight: String, date: String): List<FlightAutoResult> {
        val id = parseFlight(flight) ?: return emptyList()
        val d = parseDateOrNull(date) ?: return emptyList()
        if (jsonText.isBlank()) return emptyList()
        val arr = try {
            JSONObject(jsonText).optJSONArray("scheduleList")
        } catch (e: Exception) {
            null
        } ?: return emptyList()
        val compact = compactDate(d.toString())
        val out = LinkedHashMap<String, FlightAutoResult>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (FlightLookup.normalizeFlight(o.optString("fnumber")) != id.normalized) continue
            val sdate = o.optString("sdate").trim()
            if (sdate != compact) continue
            val time = FlightMemory.normalizeTime(o.optString("stime"))
            if (time.isBlank()) continue
            val destCode = o.optString("p1code").trim().uppercase(Locale.ROOT)
            val destName = o.optString("airportName1Ko").trim()
            val r = FlightAutoResult(
                flight = id.normalized,
                airlineCode = id.code,
                flightNumber = id.number,
                time = time,
                terminal = normalizeTerminal(o.optString("terminal")),
                airport = "인천공항",
                airportCode = "ICN",
                airline = o.optString("airlineNameKo"),
                destination = destName.ifBlank { destCode },
                destinationCode = destCode,
                departure = timePoint("ICN", "인천공항", d.toString(), time),
                arrival = null,
                source = FlightAutoSource.ICN_LIVE,
                regular = false,
                dateMatched = true
            )
            if (!out.containsKey(r.signature())) out[r.signature()] = r
        }
        return out.values.sortedWith(compareBy({ it.time }, { it.terminal }, { it.destinationCode }))
    }

    // ===================== ③ Avionio (오늘 편 보조) =====================

    private val avDepTimeRe = Regex("\"departureTime\"\\s*:\\s*\"(\\d{4}-\\d{2}-\\d{2})T(\\d{2}:\\d{2})")
    private val avArrTimeRe = Regex("\"arrivalTime\"\\s*:\\s*\"(\\d{4}-\\d{2}-\\d{2})T(\\d{2}:\\d{2})")
    private val avDepAirportRe = Regex(
        "\"departureAirport\"\\s*:\\s*\\{[^}]*?\"name\"\\s*:\\s*\"([^\"]*)\"[^}]*?\"iataCode\"\\s*:\\s*\"([A-Z]{3})\"",
        RegexOption.DOT_MATCHES_ALL
    )
    private val avArrAirportRe = Regex(
        "\"arrivalAirport\"\\s*:\\s*\\{[^}]*?\"name\"\\s*:\\s*\"([^\"]*)\"[^}]*?\"iataCode\"\\s*:\\s*\"([A-Z]{3})\"",
        RegexOption.DOT_MATCHES_ALL
    )
    private val avAirlineRe = Regex("\"provider\"\\s*:\\s*\\{[^}]*?\"name\"\\s*:\\s*\"([^\"]+)\"", RegexOption.DOT_MATCHES_ALL)
    private val avTerminalRe = Regex("<p class=\"h1 no-margin\">([^<]+)</p>\\s*<p>\\s*Terminal\\s*</p>")
    private val avDestNameRe = Regex("<h2 class=\"h1\"><a[^>]*>([^<]+)</a></h2>")

    private fun avionioTerminal(airportCode: String, raw: String, airportKo: String): String {
        val t = raw.trim().uppercase(Locale.ROOT)
        if (t.isBlank() || t == "--" || t == "-") return airportKo
        return when {
            airportCode == "GMP" && t == "I" -> "김포공항 국제선"
            airportCode == "GMP" && t == "D" -> "김포공항 국내선"
            t == "1" -> "T1"
            t == "2" -> "T2"
            t.matches(Regex("T[0-9]")) -> t
            airportKo.isNotBlank() -> "$airportKo $t"
            else -> t
        }
    }

    private fun airportNameKo(code: String, nameEn: String): String = when (code) {
        "ICN" -> "인천공항"
        "GMP" -> "김포공항"
        "YNT" -> "옌타이"
        else -> nameEn.ifBlank { code }
    }

    /**
     * Avionio 편명 페이지 HTML에서 출발/도착 현지 시각·공항·터미널을 뽑는다.
     * 이 페이지는 '지금(오늘) 운항편'만 보여 주므로, 요청 날짜가 페이지의 운항 날짜이면서 오늘일 때만
     * 확정(실시간)으로 본다. 날짜가 다르면 결과 없음(다른 날짜 추측 금지).
     */
    fun parseAvionio(html: String, flight: String, date: String, today: LocalDate = LocalDate.now()): FlightAutoResult? {
        if (html.isBlank()) return null
        val id = parseFlight(flight) ?: return null
        val d = parseDateOrNull(date) ?: return null
        val dt = avDepTimeRe.find(html) ?: return null
        val depDate = dt.groupValues[1]
        val depTime = dt.groupValues[2]
        if (depDate != d.toString() || d != today) return null

        val depAp = avDepAirportRe.find(html)
        val depCode = depAp?.groupValues?.getOrNull(2)?.uppercase(Locale.ROOT) ?: ""
        val depNameEn = depAp?.groupValues?.getOrNull(1)?.trim() ?: ""
        val depName = airportNameKo(depCode, depNameEn)
        val rawTerm = avTerminalRe.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()

        val arrAp = avArrAirportRe.find(html)
        val arrCode = arrAp?.groupValues?.getOrNull(2)?.uppercase(Locale.ROOT) ?: ""
        val arrNameEn = arrAp?.groupValues?.getOrNull(1)?.trim() ?: ""
        val arrName = airportNameKo(arrCode, arrNameEn)
        val arrTimeMatch = avArrTimeRe.find(html)
        val arrival = if (arrTimeMatch != null) {
            timePoint(arrCode, arrName, arrTimeMatch.groupValues[1], arrTimeMatch.groupValues[2])
        } else {
            null
        }

        return FlightAutoResult(
            flight = id.normalized,
            airlineCode = id.code,
            flightNumber = id.number,
            time = depTime,
            terminal = avionioTerminal(depCode, rawTerm, depName),
            airport = depName,
            airportCode = depCode,
            airline = avAirlineRe.find(html)?.groupValues?.getOrNull(1) ?: "",
            destination = arrName.ifBlank { arrCode },
            destinationCode = arrCode,
            departure = timePoint(depCode, depName, depDate, depTime),
            arrival = arrival,
            source = FlightAutoSource.AVIONIO,
            regular = false,
            dateMatched = true
        )
    }

    // ===================== 소스 선택 규칙 =====================

    /**
     * 소스 우선순위 규칙(네트워크 없이 단위 테스트 가능).
     *  - 오늘 날짜: Avionio(가벼움·오늘 편) → 정확히 오늘 편이면 즉시 반환
     *  - 인천공항 공식 정기 운항편: 그 날짜에 운항하는 행이 있으면 반환(없으면 다음 소스)
     *  - 오늘 ±14일: 인천공항 공식 출발 시간표에서 한 번 더 확인
     *  - 그 밖의 날짜/공항은 결과 없음(추측하지 않는다)
     *  - 어떤 소스든 예외(타임아웃·오프라인·파싱 실패)는 조용히 '없음'으로 처리한다.
     */
    fun decide(
        flight: String,
        date: String,
        today: LocalDate,
        fetchRegular: () -> String?,
        fetchLive: (String) -> String?,
        fetchAvionio: () -> String?
    ): FlightLookupOutcome {
        val id = parseFlight(flight) ?: return FlightLookupOutcome()
        val d = parseDateOrNull(date) ?: return FlightLookupOutcome()
        val isToday = d == today

        if (isToday && avionioUrl(id.normalized).isNotBlank()) {
            val av = try {
                fetchAvionio()?.let { parseAvionio(it, id.normalized, date, today) }
            } catch (e: Exception) {
                null
            }
            if (av != null) return FlightLookupOutcome(listOf(av))
        }

        val reg = try {
            fetchRegular()?.let { parseIcnRegularAll(it, id.normalized, date) } ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        if (reg.isNotEmpty()) return FlightLookupOutcome(reg)

        if (shouldTryLive(d, today)) {
            val live = try {
                fetchLive(d.toString())?.let { parseIcnLiveAll(it, id.normalized, date) } ?: emptyList()
            } catch (e: Exception) {
                emptyList()
            }
            if (live.isNotEmpty()) return FlightLookupOutcome(live)
        }
        return FlightLookupOutcome()
    }

    // ===================== 자동 입력 규칙 · 상태 문구 =====================

    /** 칸의 값 출처: 비어 있음 / 자동 조회로 채움 / 사용자가 직접 입력·수정함(고정). */
    enum class FieldOwner { EMPTY, AUTO, USER }

    data class AutoFields(val time: FieldOwner = FieldOwner.EMPTY, val terminal: FieldOwner = FieldOwner.EMPTY)

    data class Fill(
        val time: String,
        val terminal: String,
        val owners: AutoFields,
        /** 값이 바뀌었는지. */
        val changed: Boolean,
        /** 자동으로 채운 값이 새 조회 결과(일정 변경)로 갱신되었는지. */
        val scheduleChanged: Boolean,
        /** 사용자가 직접 고친 값과 달라 '탭하면 적용' 제안을 보여야 하는지. */
        val suggestion: Boolean
    )

    /** 사용자가 칸을 직접 고친 직후의 소유권: 값이 있으면 USER(고정), 비웠으면 EMPTY. */
    fun ownerAfterUserEdit(text: String): FieldOwner =
        if (text.isBlank()) FieldOwner.EMPTY else FieldOwner.USER

    /**
     * 조회 결과 적용 규칙.
     *  - USER(사용자가 직접 입력·수정) 칸은 explicit=false(자동)로 절대 바꾸지 않는다.
     *  - EMPTY(빈 칸)는 채운다 → AUTO.
     *  - AUTO(자동으로 채운 칸)는 새 조회 결과가 다르면 일정 변경으로 갱신한다 → scheduleChanged.
     *  - explicit=true(사용자가 제안 문구·후보 칩을 탭)면 USER 칸도 조회 값으로 바꾼다 → AUTO.
     *  - 결과의 해당 값이 비어 있으면 기존 값을 유지한다.
     */
    fun apply(
        curTime: String,
        curTerminal: String,
        owners: AutoFields,
        r: FlightAutoResult,
        explicit: Boolean
    ): Fill {
        var nt = curTime.trim()
        var nterm = curTerminal.trim()
        var ntOwner = owners.time
        var ntermOwner = owners.terminal
        var changed = false
        var scheduleChanged = false

        if (r.time.isNotBlank()) {
            val canChange = explicit || when (ntOwner) {
                FieldOwner.USER -> false
                FieldOwner.EMPTY -> nt.isBlank()
                FieldOwner.AUTO -> true
            }
            if (canChange && nt != r.time) {
                val wasAuto = ntOwner == FieldOwner.AUTO && !explicit
                nt = r.time
                ntOwner = FieldOwner.AUTO
                changed = true
                if (wasAuto) scheduleChanged = true
            } else if (explicit) {
                ntOwner = FieldOwner.AUTO
            }
        }
        if (r.terminal.isNotBlank()) {
            val canChange = explicit || when (ntermOwner) {
                FieldOwner.USER -> false
                FieldOwner.EMPTY -> nterm.isBlank()
                FieldOwner.AUTO -> true
            }
            if (canChange && nterm != r.terminal) {
                val wasAuto = ntermOwner == FieldOwner.AUTO && !explicit
                nterm = r.terminal
                ntermOwner = FieldOwner.AUTO
                changed = true
                if (wasAuto) scheduleChanged = true
            } else if (explicit) {
                ntermOwner = FieldOwner.AUTO
            }
        }

        val timeDiff = r.time.isNotBlank() && ntOwner == FieldOwner.USER && nt.isNotBlank() &&
            FlightMemory.normalizeTime(nt).ifBlank { nt } != r.time
        val curTermNorm = FlightTextParser.normalizeTerminalMemo(nterm).ifBlank { nterm }
        val termDiff = r.terminal.isNotBlank() && ntermOwner == FieldOwner.USER && nterm.isNotBlank() &&
            curTermNorm != r.terminal
        val suggestion = !explicit && (timeDiff || termDiff)

        return Fill(nt, nterm, AutoFields(ntOwner, ntermOwner), changed, scheduleChanged, suggestion)
    }

    /** "16:05 · T1" 처럼 비어 있지 않은 값만 이어 붙인다. */
    fun summary(r: FlightAutoResult): String =
        listOf(r.time, r.terminal).map { it.trim() }.filter { it.isNotBlank() }.joinToString(" · ")

    /** 괄호 안 근거: 정기편이면 "정기편 기준 · 확인 권장", 오늘이면 "오늘 운항정보 기준". */
    fun basisLabel(r: FlightAutoResult): String =
        if (r.regular) "정기편 기준 · 확인 권장" else "${r.source.liveLabel} 기준"

    fun statusLoading(flight: String): String {
        val id = parseFlight(flight)
        val label = id?.normalized ?: FlightLookup.normalizeFlight(flight)
        return "⏳ $label 시간·터미널 조회 중..."
    }

    fun statusNotFound(): String = "자동 조회 결과 없음 · '편명 조회'로 확인하세요"

    /**
     * 성공 한 줄(출처 + 마지막 조회 시각 포함):
     *  - 빈 칸을 채움: "✓ 예정 시각 16:05 · T1 자동 입력 · 인천공항 정기 운항편 · 11:12 조회 (정기편 기준 · 확인 권장)"
     *  - 일정 변경 자동 갱신: "✓ 예정 시각 16:30 · T1 일정 변경 반영 · ..."
     *  - 이미 직접 고친 값 유지: "✓ 예정 시각 16:05 · T1 조회됨 · 입력값 유지(탭하면 적용) · ..."
     *  - 이미 같은 값: "✓ 예정 시각 16:05 · T1 확인 · ..."
     */
    fun statusFound(r: FlightAutoResult, fill: Fill, clock: String): String {
        val head = "✓ 예정 시각 " + summary(r)
        val tail = "${r.source.label} · $clock 조회 (${basisLabel(r)})"
        return when {
            fill.changed && fill.scheduleChanged -> "$head 일정 변경 반영 · $tail"
            fill.changed -> "$head 자동 입력 · $tail"
            fill.suggestion -> "$head 조회됨 · 입력값 유지(탭하면 적용) · $tail"
            else -> "$head 확인 · $tail"
        }
    }

    /** 후보 여러 개: 임의로 채우지 않고 노선을 고르게 한다. */
    fun statusCandidates(outcome: FlightLookupOutcome, clock: String): String {
        val n = outcome.candidates.size
        val src = outcome.candidates.firstOrNull()?.source?.label ?: ""
        val tail = if (src.isNotBlank()) "$src · $clock 조회" else "$clock 조회"
        return "편명 후보 ${n}개 · 노선을 선택하세요 · $tail"
    }
}

/** 인천공항 정기편 JSON 디스크 캐시 (24시간) + HTTP GET. */
object FlightAutoCache {
    private const val FILE_NAME = "flight_icn_regular.json"
    private const val PREF = "flight_auto"
    private const val KEY_AT = "icn_regular_at"

    /** 캐시가 신선하면 파일에서, 아니면 내려받아 저장한다. 네트워크 실패 시 오래된 캐시라도 쓴다. */
    fun loadIcnRegular(context: Context, now: Long = System.currentTimeMillis()): String? {
        val file = File(context.filesDir, FILE_NAME)
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val at = prefs.getLong(KEY_AT, 0L)
        val fresh = file.exists() && now - at in 0 until FlightAutoLookup.CACHE_TTL_MS
        if (fresh) {
            val cached = try {
                file.readText()
            } catch (e: Exception) {
                ""
            }
            if (cached.isNotBlank()) return cached
        }
        val fetched = try {
            httpGetText(FlightAutoLookup.ICN_REGULAR_URL, 6000, 20000)
        } catch (e: Exception) {
            ""
        }
        if (fetched.isNotBlank()) {
            try {
                file.writeText(fetched)
            } catch (_: Exception) {
            }
            prefs.edit().putLong(KEY_AT, now).apply()
            return fetched
        }
        return try {
            if (file.exists()) file.readText().ifBlank { null } else null
        } catch (e: Exception) {
            null
        }
    }

    /** 평문 GET. 2xx가 아니면 "". gzip 응답이면 풀어서 돌려준다. */
    fun httpGetText(url: String, connectMs: Int = 5000, readMs: Int = 12000): String {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectMs
                readTimeout = readMs
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", FlightAutoLookup.USER_AGENT)
                setRequestProperty("Accept", "application/json, text/html;q=0.9, */*;q=0.5")
                setRequestProperty("Accept-Language", "ko-KR,ko;q=0.9,en;q=0.8")
            }
            if (conn.responseCode !in 200..299) return ""
            val enc = conn.contentEncoding
            val raw = conn.inputStream
            val stream = if (enc != null && enc.contains("gzip", ignoreCase = true)) GZIPInputStream(raw) else raw
            return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn?.disconnect()
        }
    }
}

/** 화면에서 부르는 실제 조회 진입점 (캐시 + 3개 소스). */
object FlightAutoLookupClient {
    fun lookup(
        context: Context,
        flight: String,
        date: String,
        today: LocalDate = LocalDate.now()
    ): FlightLookupOutcome {
        val f = FlightLookup.normalizeFlight(flight)
        return FlightAutoLookup.decide(
            flight = f,
            date = date,
            today = today,
            fetchRegular = { FlightAutoCache.loadIcnRegular(context) },
            fetchLive = { iso ->
                try {
                    FlightAutoCache.httpGetText(FlightAutoLookup.icnLiveUrl(iso), 5000, 15000)
                } catch (e: Exception) {
                    ""
                }
            },
            fetchAvionio = {
                try {
                    FlightAutoCache.httpGetText(FlightAutoLookup.avionioUrl(f), 4000, 8000)
                } catch (e: Exception) {
                    ""
                }
            }
        )
    }
}
