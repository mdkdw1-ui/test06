package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * v1.39: 날짜+편명 → 출발 예정 시각·터미널 자동 조회 테스트.
 * 실제 내려받은 표본(app/src/test/resources)으로 파싱을 검증하고,
 * 시간대·DST·자정 넘는 국제선·후보 여럿·일정 변경·타임아웃·수동 수정 보호를 확인한다.
 */
class FlightAutoLookupTest {

    private val icnRegular by lazy { resource("icn_regular_sample.json") }
    private val icnLive by lazy { resource("icn_live_sample.json") }
    private val avMu268 by lazy { resource("avionio_mu268.html") }
    private val avEk323 by lazy { resource("avionio_ek323.html") }
    private val avKe2101 by lazy { resource("avionio_ke2101_gmp.html") }

    private fun resource(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!.bufferedReader(Charsets.UTF_8).use { it.readText() }

    private fun syntheticRegular(vararg rows: String): String =
        "{\"scheduleList\":[" + rows.joinToString(",") + "]}"

    private fun regularRow(
        fnumber: String,
        stime: String,
        terminal: String,
        p1Code: String,
        airportKname: String,
        gigan: String,
        days: String = "YYYYYYY"
    ): String = """
        {"fnumber":"$fnumber","stime":"$stime","terminal":"$terminal","p1Code":"$p1Code",
         "airportKname":"$airportKname","gigan":"$gigan","airlineNameKo":"테스트항공",
         "monday":"${days[0]}","tuesday":"${days[1]}","wednesday":"${days[2]}","thursday":"${days[3]}",
         "friday":"${days[4]}","saturday":"${days[5]}","sunday":"${days[6]}"}
    """.trimIndent()

    // ---------- ① 입력: 편명 분해 · 날짜(출발 공항 현지 운항일) ----------

    @Test
    fun flightIdSplitsAirlineCodeAndNumber() {
        val a = FlightAutoLookup.parseFlight("mu 268")!!
        assertEquals("MU", a.code)
        assertEquals("268", a.number)
        assertEquals("MU268", a.normalized)

        val b = FlightAutoLookup.parseFlight(" Ke-703 ")!!
        assertEquals("KE", b.code)
        assertEquals("703", b.number)
        assertEquals("KE703", b.normalized)

        val c = FlightAutoLookup.parseFlight("7c 123")!!
        assertEquals("7C", c.code)
        assertEquals("123", c.number)

        val d = FlightAutoLookup.parseFlight("oz102")!!
        assertEquals("OZ", d.code)
        assertEquals("102", d.number)

        assertNull(FlightAutoLookup.parseFlight("1234"))
        assertNull(FlightAutoLookup.parseFlight("KE70"))
        assertNull(FlightAutoLookup.parseFlight(""))
        assertNull(FlightAutoLookup.parseFlight("abc"))
    }

    @Test
    fun dateParsingHandlesLeapYearAndRejectsInvalidDates() {
        assertEquals(LocalDate.of(2027, 2, 15), FlightAutoLookup.parseDateOrNull("2027.02.15"))
        assertEquals(LocalDate.of(2027, 2, 15), FlightAutoLookup.parseDateOrNull("20270215"))
        assertEquals(LocalDate.of(2028, 2, 29), FlightAutoLookup.parseDateOrNull("2028-02-29")) // 윤년
        assertEquals(LocalDate.of(2024, 2, 29), FlightAutoLookup.parseDateOrNull("20240229"))

        assertNull(FlightAutoLookup.parseDateOrNull("2027-02-29")) // 평년 2월 29일 없음
        assertNull(FlightAutoLookup.parseDateOrNull("2027-13-01"))
        assertNull(FlightAutoLookup.parseDateOrNull("2027-02-30"))
        assertNull(FlightAutoLookup.parseDateOrNull(""))
        assertNull(FlightAutoLookup.parseDateOrNull("내일"))

        assertTrue(FlightAutoLookup.isReady("2027.2.15", "mu 268"))
        assertFalse(FlightAutoLookup.isReady("2027-02-29", "MU268")) // 잘못된 날짜
        assertFalse(FlightAutoLookup.isReady("2027-02-15", "1234"))
        assertFalse(FlightAutoLookup.isReady("", "MU268"))
    }

    @Test
    fun debounceConstantSitsInRequestedRange() {
        assertEquals(800L, FlightAutoLookup.DEBOUNCE_MS)
        assertTrue(FlightAutoLookup.DEBOUNCE_MS in 700L..900L)
    }

    // ---------- ② 인천공항 공식 정기 운항편 파싱 ----------

    @Test
    fun icnRegularFindsMu268OnFutureDateWithLocalZoneAndUtc() {
        val list = FlightAutoLookup.parseIcnRegularAll(icnRegular, "mu 268", "2027-02-15")
        assertEquals(1, list.size)
        val r = list[0]
        assertEquals("MU268", r.flight)
        assertEquals("MU", r.airlineCode)
        assertEquals("268", r.flightNumber)
        assertEquals("16:05", r.time)
        assertEquals("T1", r.terminal)
        assertEquals("인천공항", r.airport)
        assertEquals("ICN", r.airportCode)
        assertEquals("옌타이", r.destination)
        assertEquals("YNT", r.destinationCode)
        assertEquals("중국동방항공", r.airline)
        assertEquals(FlightAutoSource.ICN_REGULAR, r.source)
        assertTrue(r.regular)
        assertTrue(r.dateMatched)

        // 날짜는 출발 공항(인천) 현지 기준 운항일, 시간대는 IANA, UTC까지 함께 보존
        assertEquals("2027-02-15", r.departure.localDate)
        assertEquals("16:05", r.departure.localTime)
        assertEquals("Asia/Seoul", r.departure.zoneId)
        assertEquals("2027-02-15T07:05:00Z", r.departure.utc)
        assertNull(r.arrival) // 정기편 표에는 도착 정보가 없다 — 추측해서 채우지 않는다
    }

    @Test
    fun icnRegularUsesValidityPeriodAndWeekdayFlags() {
        // KE703: 2027-02-15(월) → 매일 운항 구간 09:55 · T2 · 나리타
        val feb15 = FlightAutoLookup.parseIcnRegularAll(icnRegular, "KE703", "2027-02-15")
        assertEquals(1, feb15.size)
        assertEquals("09:55", feb15[0].time)
        assertEquals("T2", feb15[0].terminal)
        assertEquals("NRT", feb15[0].destinationCode)

        // KE703: 2027-02-05(금) → 보통 구간 + 금요일 전용 구간 두 행이지만 같은 시각·터미널이라 후보 1개로 합쳐진다
        val feb05 = FlightAutoLookup.parseIcnRegularAll(icnRegular, "KE703", "2027-02-05")
        assertEquals(1, feb05.size)
        assertEquals("09:55", feb05[0].time)

        // TW237: 2027-01-30(토)은 15:00 전용 행, 2027-01-25(월)은 15:05 행
        val jan30 = FlightAutoLookup.parseIcnRegularAll(icnRegular, "TW237", "2027-01-30")
        assertEquals(1, jan30.size)
        assertEquals("15:00", jan30[0].time)
        assertEquals("T1", jan30[0].terminal)

        val jan25 = FlightAutoLookup.parseIcnRegularAll(icnRegular, "TW237", "2027-01-25")
        assertEquals(1, jan25.size)
        assertEquals("15:05", jan25[0].time)
    }

    @Test
    fun icnRegularReturnsNothingForNonOperatingDayOrOutOfRange() {
        // TW237은 표본에 2026.12.29~2026.12.31 과 2027.01.15~31 일별 행만 있다 → 2027-02-10 은 운항일 행이 없다(추측 금지)
        assertTrue(FlightAutoLookup.parseIcnRegularAll(icnRegular, "TW237", "2027-02-10").isEmpty())
        // KE703 유효기간(2026.12.18~2027.03.27) 밖
        assertTrue(FlightAutoLookup.parseIcnRegularAll(icnRegular, "KE703", "2027-04-01").isEmpty())
        // MU268 유효기간(2026.12.10~2027.03.27) 밖
        assertTrue(FlightAutoLookup.parseIcnRegularAll(icnRegular, "MU268", "2027-05-01").isEmpty())
        // 잘못된 날짜
        assertTrue(FlightAutoLookup.parseIcnRegularAll(icnRegular, "MU268", "2027-02-29").isEmpty())
        // 깨진 응답
        assertTrue(FlightAutoLookup.parseIcnRegularAll("not json", "MU268", "2027-02-15").isEmpty())
        assertTrue(FlightAutoLookup.parseIcnRegularAll("", "MU268", "2027-02-15").isEmpty())
    }

    @Test
    fun icnRegularReturnsMultipleCandidatesWhenRoutesDiffer() {
        // 같은 편명이 같은 날짜에 서로 다른 노선·시각으로 겹치는(코드셰어·시즌 겹침) 상황
        val json = syntheticRegular(
            regularRow("MU268", "16:05", "T1", "YNT", "옌타이", "2027.01.01~2027.03.27"),
            regularRow("MU268", "08:10", "T1", "PVG", "상하이", "2027.01.01~2027.03.27"),
            regularRow("MU268", "16:05", "T1", "YNT", "옌타이", "2027.02.01~2027.02.28") // 중복 행
        )
        val list = FlightAutoLookup.parseIcnRegularAll(json, "MU268", "2027-02-15")
        assertEquals(2, list.size)
        assertEquals("08:10", list[0].time) // 시각 순 정렬
        assertEquals("상하이", list[0].destination)
        assertEquals("16:05", list[1].time)
        assertEquals("옌타이", list[1].destination)
        assertEquals("인천공항 → 옌타이 · 16:05 · T1", list[1].routeLabel())

        val outcome = FlightLookupOutcome(list)
        assertTrue(outcome.ambiguous)
        assertNull(outcome.single)
        assertEquals(
            "편명 후보 2개 · 노선을 선택하세요 · 인천공항 정기 운항편 · 11:12 조회",
            FlightAutoLookup.statusCandidates(outcome, "11:12")
        )
    }

    // ---------- ③ 인천공항 공식 출발 시간표(오늘 근처) ----------

    @Test
    fun icnLiveParsesOnlyTheRequestedOperatingDate() {
        val list = FlightAutoLookup.parseIcnLiveAll(icnLive, "MU268", "2026-12-27")
        assertEquals(1, list.size)
        assertEquals("16:05", list[0].time)
        assertEquals("T1", list[0].terminal)
        assertEquals(FlightAutoSource.ICN_LIVE, list[0].source)
        assertFalse(list[0].regular)
        assertTrue(list[0].dateMatched)
        assertEquals("20261227", FlightAutoLookup.compactDate(list[0].departure.localDate))

        // 같은 표본에 다른 날짜를 물으면 없다(오늘 날짜만)
        assertTrue(FlightAutoLookup.parseIcnLiveAll(icnLive, "MU268", "2026-12-28").isEmpty())
        assertTrue(FlightAutoLookup.parseIcnLiveAll(icnLive, "MU268", "2027-02-15").isEmpty())
        assertTrue(FlightAutoLookup.parseIcnLiveAll("oops", "MU268", "2026-12-27").isEmpty())
    }

    // ---------- ④ Avionio (오늘 편 보조 · 도착 현지 시각/시간대) ----------

    @Test
    fun avionioParsesMu268WithTerminalArrivalZoneAndUtc() {
        val today = LocalDate.of(2026, 12, 27)
        val r = FlightAutoLookup.parseAvionio(avMu268, "MU268", "2026-12-27", today)!!
        assertEquals("MU268", r.flight)
        assertEquals("16:05", r.time)
        assertEquals("T1", r.terminal)
        assertEquals("ICN", r.airportCode)
        assertEquals("인천공항", r.airport)
        assertEquals("YNT", r.destinationCode)
        assertEquals("옌타이", r.destination)
        assertEquals("China Eastern Airlines", r.airline)
        assertFalse(r.regular) // 오늘 편 실시간
        assertTrue(r.dateMatched)
        assertEquals("Asia/Seoul", r.departure.zoneId)
        assertEquals("2026-12-27T07:05:00Z", r.departure.utc)

        val arr = r.arrival!!
        assertEquals("2026-12-27", arr.localDate)
        assertEquals("16:40", arr.localTime)
        assertEquals("Asia/Shanghai", arr.zoneId)
        assertEquals("2026-12-27T08:40:00Z", arr.utc)
    }

    @Test
    fun avionioOvernightInternationalKeepsLocalDatesAndUtc() {
        // EK323: 인천 23:40 출발 → 두바이 다음 날 05:05 도착
        val today = LocalDate.of(2026, 12, 26)
        val r = FlightAutoLookup.parseAvionio(avEk323, "ek 323", "2026-12-26", today)!!
        assertEquals("23:40", r.time)
        assertEquals("인천공항", r.airport)
        assertEquals("DXB", r.destinationCode)
        assertEquals("2026-12-26", r.departure.localDate)
        assertEquals("Asia/Seoul", r.departure.zoneId)
        assertEquals("2026-12-26T14:40:00Z", r.departure.utc)

        val arr = r.arrival!!
        assertEquals("2026-12-27", arr.localDate) // 도착 공항 현지 날짜는 다음 날
        assertEquals("05:05", arr.localTime)
        assertEquals("Asia/Dubai", arr.zoneId)
        assertEquals("2026-12-27T01:05:00Z", arr.utc)
        // UTC 기준 도착이 출발보다 뒤(약 10시간 25분)
        assertTrue(arr.utc > r.departure.utc)
        assertTrue(arr.localDate > r.departure.localDate)
    }

    @Test
    fun avionioMapsGimpoInternationalTerminal() {
        val today = LocalDate.of(2026, 12, 27)
        val r = FlightAutoLookup.parseAvionio(avKe2101, "KE2101", "2026-12-27", today)!!
        assertEquals("09:00", r.time)
        assertEquals("GMP", r.airportCode)
        assertEquals("김포공항", r.airport)
        assertEquals("김포공항 국제선", r.terminal)
        assertEquals("Asia/Seoul", r.departure.zoneId)
    }

    @Test
    fun avionioNeverGuessesForAnotherDate() {
        val today = LocalDate.of(2026, 12, 27)
        // 페이지는 2026-12-27 편만 보여 준다 → 2027-02-15 날짜로는 결과 없음
        assertNull(FlightAutoLookup.parseAvionio(avMu268, "MU268", "2027-02-15", today))
        // 오늘 날짜라도 페이지의 운항 날짜가 어제면 결과 없음
        assertNull(FlightAutoLookup.parseAvionio(avEk323, "EK323", "2026-12-27", today))
        assertNull(FlightAutoLookup.parseAvionio("<html></html>", "MU268", "2026-12-27", today))
    }

    // ---------- ⑤ 시간대 · DST · 자정 · 날짜 변경 ----------

    @Test
    fun utcConversionHandlesDstTransitionBoundaries() {
        // 미국 동부 2027-03-14 02:00 → 03:00 (서머타임 시작)
        assertEquals("2027-03-14T06:30:00Z", FlightAutoLookup.utcInstant("2027-03-14", "01:30", "America/New_York"))
        assertEquals("2027-03-14T07:30:00Z", FlightAutoLookup.utcInstant("2027-03-14", "02:30", "America/New_York"))
        assertEquals("2027-03-14T07:30:00Z", FlightAutoLookup.utcInstant("2027-03-14", "03:30", "America/New_York"))
        // 영국 2027-03-28 01:00 → 02:00 (BST 시작)
        assertEquals("2027-03-28T00:30:00Z", FlightAutoLookup.utcInstant("2027-03-28", "00:30", "Europe/London"))
        assertEquals("2027-03-28T01:30:00Z", FlightAutoLookup.utcInstant("2027-03-28", "02:30", "Europe/London"))
        // 미국 동부 2027-11-07 02:00 → 01:00 (서머타임 해제, 01:30은 두 번)
        assertEquals("2027-11-07T05:30:00Z", FlightAutoLookup.utcInstant("2027-11-07", "01:30", "America/New_York"))
        // 알 수 없는 공항·잘못된 시각은 빈 값
        assertEquals("", FlightAutoLookup.utcInstant("2027-03-14", "01:30", ""))
        assertEquals("", FlightAutoLookup.utcInstant("2027-02-30", "01:30", "Asia/Seoul"))
        assertEquals("", FlightAutoLookup.utcInstant("2027-03-14", "25:99", "Asia/Seoul"))
    }

    @Test
    fun westboundArrivalWithEarlierLocalClockIsStillLaterInUtc() {
        // 같은 현지 날짜에 18:00 인천 출발 → 15:30 로스앤젤레스 도착 (현지 시각은 더 이르지만 UTC는 뒤)
        val dep = FlightAutoLookup.timePoint("ICN", "인천공항", "2027-02-15", "18:00")
        val arr = FlightAutoLookup.timePoint("LAX", "로스앤젤레스", "2027-02-15", "15:30")
        assertEquals("2027-02-15T09:00:00Z", dep.utc)
        assertEquals("2027-02-15T23:30:00Z", arr.utc)
        assertTrue(arr.localTime < dep.localTime) // 현지 시각만 비교하면 도착이 먼저로 보인다
        assertTrue(arr.utc > dep.utc)             // UTC로는 정상적으로 도착이 뒤
        assertEquals(dep.localDate, arr.localDate) // 단순 '+1일' 규칙을 적용했다면 날짜가 틀어진다
    }

    // ---------- ⑥ 자동 입력 규칙: 빈 칸만 · 사용자 수정 보호 · 일정 변경 ----------

    private fun regularMu268(date: String = "2027-02-15"): FlightAutoResult =
        FlightAutoLookup.parseIcnRegularAll(icnRegular, "MU268", date).first()

    @Test
    fun applyFillsOnlyEmptyFieldsAndNeverOverwritesUserEditedValue() {
        val r = regularMu268()
        // 빈 칸 → 자동 입력(AUTO)
        val first = FlightAutoLookup.apply("", "", FlightAutoLookup.AutoFields(), r, explicit = false)
        assertEquals("16:05", first.time)
        assertEquals("T1", first.terminal)
        assertEquals(FlightAutoLookup.FieldOwner.AUTO, first.owners.time)
        assertEquals(FlightAutoLookup.FieldOwner.AUTO, first.owners.terminal)
        assertTrue(first.changed)
        assertFalse(first.suggestion)
        assertFalse(first.scheduleChanged)

        // 사용자가 시간을 16:10으로 직접 수정 → USER(고정)
        val editedOwner = FlightAutoLookup.ownerAfterUserEdit("16:10")
        assertEquals(FlightAutoLookup.FieldOwner.USER, editedOwner)
        assertEquals(FlightAutoLookup.FieldOwner.EMPTY, FlightAutoLookup.ownerAfterUserEdit("  "))
        val owners = FlightAutoLookup.AutoFields(time = editedOwner, terminal = first.owners.terminal)

        // 다시 조회해도(자동) 사용자가 고친 16:10은 절대 덮어쓰지 않는다
        val again = FlightAutoLookup.apply("16:10", "T1", owners, r, explicit = false)
        assertEquals("16:10", again.time)
        assertEquals("T1", again.terminal)
        assertFalse(again.changed)
        assertTrue(again.suggestion) // 대신 '탭하면 적용' 제안
        assertEquals(FlightAutoLookup.FieldOwner.USER, again.owners.time)

        // 제안을 사용자가 직접 탭(explicit=true)하면 조회 값으로 바꾼다
        val explicit = FlightAutoLookup.apply("16:10", "T1", owners, r, explicit = true)
        assertEquals("16:05", explicit.time)
        assertEquals("T1", explicit.terminal)
        assertEquals(FlightAutoLookup.FieldOwner.AUTO, explicit.owners.time)
        assertFalse(explicit.suggestion)
    }

    @Test
    fun applyRefreshesAutoFilledFieldWhenScheduleChanges() {
        val old = regularMu268()
        val newTime = old.copy(time = "16:30")
        val autoOwners = FlightAutoLookup.AutoFields(
            FlightAutoLookup.FieldOwner.AUTO, FlightAutoLookup.FieldOwner.AUTO
        )
        val fill = FlightAutoLookup.apply("16:05", "T1", autoOwners, newTime, explicit = false)
        assertEquals("16:30", fill.time)
        assertEquals("T1", fill.terminal)
        assertTrue(fill.changed)
        assertTrue(fill.scheduleChanged)
        assertFalse(fill.suggestion)
        assertEquals(
            "✓ 예정 시각 16:30 · T1 일정 변경 반영 · 인천공항 정기 운항편 · 11:12 조회 (정기편 기준 · 확인 권장)",
            FlightAutoLookup.statusFound(newTime, fill, "11:12")
        )

        // 사용자가 직접 고친 칸은 일정이 바뀌어도 그대로 유지 + 제안
        val userOwners = FlightAutoLookup.AutoFields(
            FlightAutoLookup.FieldOwner.USER, FlightAutoLookup.FieldOwner.USER
        )
        val keep = FlightAutoLookup.apply("16:05", "T1", userOwners, newTime, explicit = false)
        assertEquals("16:05", keep.time)
        assertFalse(keep.changed)
        assertFalse(keep.scheduleChanged)
        assertTrue(keep.suggestion)
    }

    @Test
    fun applyKeepsExistingValueWhenResultFieldIsBlank() {
        val partial = regularMu268().copy(terminal = "")
        val fill = FlightAutoLookup.apply("", "T2", FlightAutoLookup.AutoFields(), partial, explicit = false)
        assertEquals("16:05", fill.time)
        assertEquals("T2", fill.terminal) // 결과에 터미널이 없으면 기존 값 유지
        assertEquals(FlightAutoLookup.FieldOwner.AUTO, fill.owners.time)
        assertEquals(FlightAutoLookup.FieldOwner.EMPTY, fill.owners.terminal)
    }

    // ---------- ⑦ 상태 문구(예정 시각 · 출처 · 마지막 조회 시각) ----------

    @Test
    fun statusTextsCarryScheduledTimeSourceAndLookupClock() {
        val r = regularMu268()
        val filled = FlightAutoLookup.apply("", "", FlightAutoLookup.AutoFields(), r, explicit = false)
        assertEquals("⏳ MU268 시간·터미널 조회 중...", FlightAutoLookup.statusLoading("mu 268"))
        assertEquals(
            "✓ 예정 시각 16:05 · T1 자동 입력 · 인천공항 정기 운항편 · 11:12 조회 (정기편 기준 · 확인 권장)",
            FlightAutoLookup.statusFound(r, filled, "11:12")
        )
        val same = FlightAutoLookup.apply("16:05", "T1", FlightAutoLookup.AutoFields(
            FlightAutoLookup.FieldOwner.AUTO, FlightAutoLookup.FieldOwner.AUTO
        ), r, explicit = false)
        assertEquals(
            "✓ 예정 시각 16:05 · T1 확인 · 인천공항 정기 운항편 · 11:12 조회 (정기편 기준 · 확인 권장)",
            FlightAutoLookup.statusFound(r, same, "11:12")
        )
        val sug = FlightAutoLookup.apply("17:00", "T1", FlightAutoLookup.AutoFields(
            FlightAutoLookup.FieldOwner.USER, FlightAutoLookup.FieldOwner.AUTO
        ), r, explicit = false)
        assertEquals(
            "✓ 예정 시각 16:05 · T1 조회됨 · 입력값 유지(탭하면 적용) · 인천공항 정기 운항편 · 11:12 조회 (정기편 기준 · 확인 권장)",
            FlightAutoLookup.statusFound(r, sug, "11:12")
        )
        assertEquals("자동 조회 결과 없음 · '편명 조회'로 확인하세요", FlightAutoLookup.statusNotFound())

        // 오늘 편 실시간(Avionio)은 '오늘 운항정보 기준'
        val live = FlightAutoLookup.parseAvionio(avMu268, "MU268", "2026-12-27", LocalDate.of(2026, 12, 27))!!
        val liveFill = FlightAutoLookup.apply("", "", FlightAutoLookup.AutoFields(), live, explicit = false)
        assertEquals(
            "✓ 예정 시각 16:05 · T1 자동 입력 · Avionio · 11:12 조회 (오늘 운항정보 기준)",
            FlightAutoLookup.statusFound(live, liveFill, "11:12")
        )
    }

    // ---------- ⑧ 소스 선택 · 실패(타임아웃/오프라인/깨진 응답) 시 추측 금지 ----------

    @Test
    fun decidePrefersAvionioForTodayThenOfficialRegularSchedule() {
        val today = LocalDate.of(2026, 12, 27)
        var regularCalled = false
        // 오늘 날짜 + Avionio가 오늘 편을 주면 그것으로 끝(1.4MB 정기편을 안 받아도 됨)
        val todayOutcome = FlightAutoLookup.decide(
            flight = "MU268",
            date = "2026-12-27",
            today = today,
            fetchRegular = { regularCalled = true; icnRegular },
            fetchLive = { error("live should not be called") },
            fetchAvionio = { avMu268 }
        )
        assertFalse(regularCalled)
        val t = todayOutcome.single!!
        assertEquals(FlightAutoSource.AVIONIO, t.source)
        assertEquals("16:05", t.time)
        assertEquals("T1", t.terminal)

        // Avionio가 실패(빈 응답·오프라인)하면 공식 정기 운항편으로
        val fallback = FlightAutoLookup.decide(
            flight = "MU268",
            date = "2026-12-27",
            today = today,
            fetchRegular = { icnRegular },
            fetchLive = { error("live should not be called") },
            fetchAvionio = { "" }
        )
        val f = fallback.single!!
        assertEquals(FlightAutoSource.ICN_REGULAR, f.source)
        assertEquals("16:05", f.time)
        assertEquals("T1", f.terminal)

        // 먼 미래 날짜는 Avionio를 부르지 않고 공식 정기편만 사용
        var avionioCalled = false
        val future = FlightAutoLookup.decide(
            flight = "MU268",
            date = "2027-02-15",
            today = today,
            fetchRegular = { icnRegular },
            fetchLive = { error("live should not be called") },
            fetchAvionio = { avionioCalled = true; avMu268 }
        )
        assertFalse(avionioCalled)
        assertEquals("16:05", future.single!!.time)
        assertEquals("Asia/Seoul", future.single!!.departure.zoneId)
    }

    @Test
    fun decideTriesLiveScheduleNearTodayWhenRegularHasNothing() {
        val today = LocalDate.of(2026, 12, 27)
        // 정기편에 없는 편명이라도 오늘 근처면 공식 출발 시간표에서 찾는다
        val liveJson = icnLive.replace("\"sdate\": \"20261227\"", "\"sdate\": \"20261230\"")
            .replace("\"sdate\":\"20261227\"", "\"sdate\":\"20261230\"")
        var liveDate = ""
        val outcome = FlightAutoLookup.decide(
            flight = "MU268",
            date = "2026-12-30",
            today = today,
            fetchRegular = { syntheticRegular() },
            fetchLive = { iso -> liveDate = iso; liveJson },
            fetchAvionio = { error("avionio is only for today") }
        )
        assertEquals("2026-12-30", liveDate)
        val r = outcome.single!!
        assertEquals(FlightAutoSource.ICN_LIVE, r.source)
        assertEquals("16:05", r.time)
        assertEquals("T1", r.terminal)
    }

    @Test
    fun decideNeverGuessesWhenSourcesFailOrReturnNothing() {
        val today = LocalDate.of(2026, 12, 27)
        // 타임아웃·오프라인처럼 예외가 나도 조용히 '결과 없음'
        val thrown = FlightAutoLookup.decide(
            flight = "MU268",
            date = "2027-02-15",
            today = today,
            fetchRegular = { throw java.net.SocketTimeoutException("timeout") },
            fetchLive = { throw java.io.IOException("offline") },
            fetchAvionio = { throw RuntimeException("boom") }
        )
        assertTrue(thrown.isEmpty)
        assertNull(thrown.single)

        // 빈 응답·깨진 응답도 '결과 없음' (임의 시각을 만들지 않는다)
        val broken = FlightAutoLookup.decide(
            flight = "MU268",
            date = "2027-02-15",
            today = today,
            fetchRegular = { "not json" },
            fetchLive = { "" },
            fetchAvionio = { "<html>blocked</html>" }
        )
        assertTrue(broken.isEmpty)

        // 운항일이 아닌 날짜도 결과 없음
        val nonOperating = FlightAutoLookup.decide(
            flight = "MU268",
            date = "2027-05-01",
            today = today,
            fetchRegular = { icnRegular },
            fetchLive = { "" },
            fetchAvionio = { "" }
        )
        assertTrue(nonOperating.isEmpty)

        // 잘못된 입력
        assertTrue(FlightAutoLookup.decide("", "2027-02-15", today, { icnRegular }, { "" }, { "" }).isEmpty)
        assertTrue(FlightAutoLookup.decide("MU268", "2027-02-29", today, { icnRegular }, { "" }, { "" }).isEmpty)
    }

    // ---------- ⑨ URL · 시간 표기 ----------

    @Test
    fun urlsAndClockLabel() {
        assertEquals("https://www.avionio.com/en/flight/mu-268", FlightAutoLookup.avionioUrl("mu 268"))
        assertEquals("https://www.avionio.com/en/flight/7c-123", FlightAutoLookup.avionioUrl("7C123"))
        assertEquals("", FlightAutoLookup.avionioUrl("1234"))
        assertEquals(
            "https://airport.kr/dep/ap_ko/getDepPasSchList.do?daySel=20261227&fromTime=0000&toTime=2359&curDate=20261227",
            FlightAutoLookup.icnLiveUrl("2026-12-27")
        )
        assertEquals("11:12", FlightAutoLookup.clockLabel(java.time.Instant.parse("2026-12-27T02:12:30Z")))
        assertTrue(FlightAutoLookup.shouldTryLive(LocalDate.of(2027, 1, 5), LocalDate.of(2026, 12, 27)))
        assertFalse(FlightAutoLookup.shouldTryLive(LocalDate.of(2027, 2, 15), LocalDate.of(2026, 12, 27)))
        assertNotNull(FlightAutoLookup.zoneFor("ICN"))
        assertEquals("", FlightAutoLookup.zoneFor("ZZZ"))
    }
}
