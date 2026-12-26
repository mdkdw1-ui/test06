package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** v1.37: 키 없는 편명 조회 · 편명→출발시간/터미널 로컬 기억 · OCR 출국정보 추출 테스트. */
class FlightAssistTest {

    private val today = LocalDate.of(2026, 12, 26)

    // ---------- ① 편명 정규화 · 검색 URL ----------

    @Test
    fun flightNormalizationHandlesSpacesCaseAndDashes() {
        assertEquals("KE703", FlightLookup.normalizeFlight("ke 703"))
        assertEquals("KE703", FlightLookup.normalizeFlight(" Ke-703 "))
        assertEquals("7C123", FlightLookup.normalizeFlight("7c 123"))
        assertEquals("OZ102", FlightLookup.normalizeFlight("oz102"))
        assertEquals("", FlightLookup.normalizeFlight("   "))
        assertTrue(FlightLookup.isFlightLike("ke 703"))
        assertTrue(FlightLookup.isFlightLike("TW601"))
        assertTrue(FlightLookup.isFlightLike("7C123"))
        assertTrue(FlightLookup.isFlightLike("OZ102"))
        assertFalse(FlightLookup.isFlightLike("1234"))
        assertFalse(FlightLookup.isFlightLike("KE70"))
        assertFalse(FlightLookup.isFlightLike(""))
    }

    @Test
    fun dateNormalizationAndSearchUrlsUseNaverByDefaultAndGoogleAsBackup() {
        assertEquals("2027-02-15", FlightLookup.normalizeDate("2027.02.15"))
        assertEquals("2027-02-15", FlightLookup.normalizeDate("2027/2/15"))
        assertEquals("2027-02-15", FlightLookup.normalizeDate("20270215"))
        assertEquals("2027-02-15", FlightLookup.normalizeDate("2027-02-15"))
        assertEquals("", FlightLookup.normalizeDate("  "))

        assertEquals("KE703 2027-02-15", FlightLookup.query("ke 703", "2027.02.15"))
        assertEquals("KE703", FlightLookup.query("ke 703", ""))
        // 네이버 운항정보 (기본)
        assertEquals(
            "https://search.naver.com/search.naver?query=KE703+2027-02-15+%EC%9A%B4%ED%95%AD%EC%A0%95%EB%B3%B4",
            FlightLookup.naverUrl("ke 703", "2027.02.15")
        )
        // 구글 항공편 (보조)
        assertEquals(
            "https://www.google.com/search?q=KE703+2027-02-15+flight",
            FlightLookup.googleUrl("ke 703", "2027.02.15")
        )
        // 날짜가 비어 있으면 편명만으로 검색
        assertEquals(
            "https://search.naver.com/search.naver?query=KE703+%EC%9A%B4%ED%95%AD%EC%A0%95%EB%B3%B4",
            FlightLookup.naverUrl("KE703", "")
        )
        // 편명이 비어 있으면 URL을 만들지 않는다 (화면에서는 안내 토스트만)
        assertEquals("", FlightLookup.naverUrl("  ", "2027-02-15"))
        assertEquals("", FlightLookup.googleUrl("", "2027-02-15"))
    }

    // ---------- ② 편명 → 출발시간·터미널 기억 (LRU · 덮어쓰기 방지) ----------

    @Test
    fun memoryRememberUpdatesEntryAndMovesItToFront() {
        var list = FlightMemory.remember(emptyList(), "ke 703", "10:15", "T2", 100L)
        list = FlightMemory.remember(list, "TW601", "9:05", "1터미널", 200L)
        assertEquals(listOf("TW601", "KE703"), list.map { it.flight })
        assertEquals("09:05", list[0].time)
        assertEquals("T1", list[0].terminal)

        // 같은 편명을 다시 쓰면 새 값으로 갱신되고 맨 앞으로 이동
        list = FlightMemory.remember(list, "KE703", "10:40", "", 300L)
        assertEquals("KE703", list[0].flight)
        assertEquals("10:40", list[0].time)
        assertEquals("T2", list[0].terminal) // 새 터미널이 비면 예전 터미널 유지
        assertEquals(300L, list[0].usedAt)
        assertEquals(2, list.size)

        // 새 편명에 시간·터미널이 모두 비면 아무 것도 바꾸지 않는다
        assertSame(list, FlightMemory.remember(list, "MU268", "", "", 400L))
        // 항공편 형식이 아닌 편명은 기억하지 않는다
        assertSame(list, FlightMemory.remember(list, "abc", "10:15", "T2", 500L))

        // lookup 은 대소문자·공백 차이를 무시한다
        assertEquals("10:40", FlightMemory.lookup(list, "ke 703")!!.time)
        assertNull(FlightMemory.lookup(list, ""))
        assertNull(FlightMemory.lookup(list, "MU268"))
    }

    @Test
    fun memoryKeepsOnlyFiftyMostRecentEntries() {
        var list = emptyList<FlightMemory.Entry>()
        for (i in 1..55) {
            list = FlightMemory.remember(list, "KE" + (700 + i), "10:0" + (i % 10), "T1", i.toLong())
        }
        assertEquals(50, list.size)
        // 가장 최근(55번째)이 맨 앞, 가장 오래된 5개는 밀려난다
        assertEquals("KE755", list.first().flight)
        assertEquals("KE706", list.last().flight)
        assertNull(FlightMemory.lookup(list, "KE705"))
        assertNotNull(FlightMemory.lookup(list, "KE706"))
        // 같은 편명을 다시 쓰면 목록은 늘지 않고 맨 앞으로 온다
        val again = FlightMemory.remember(list, "KE706", "11:00", "T1", 999L)
        assertEquals(50, again.size)
        assertEquals("KE706", again.first().flight)
        assertEquals("11:00", again.first().time)
    }

    @Test
    fun memorySuggestionLabelAndSafeApplyNeverOverwritesTypedTime() {
        val e = FlightMemory.Entry("KE703", "10:15", "T2", 1L)
        assertEquals("이전 기록: 10:15 · T2 적용", FlightMemory.suggestionLabel(e))
        assertEquals("이전 기록: 10:15 적용", FlightMemory.suggestionLabel(e.copy(terminal = "")))
        assertEquals("이전 기록: T2 적용", FlightMemory.suggestionLabel(e.copy(time = "")))
        assertEquals("", FlightMemory.suggestionLabel(e.copy(time = "", terminal = "")))

        // 빈 칸일 때만 자동 채움
        assertEquals(Pair("10:15", "T2"), FlightMemory.apply("", "", e, explicit = false))
        // 사용자가 이미 직접 입력한 시간·터미널은 자동 적용에서 덮어쓰지 않는다
        assertEquals(Pair("08:30", "T2"), FlightMemory.apply("08:30", "", e, explicit = false))
        assertEquals(Pair("10:15", "T1"), FlightMemory.apply("", "T1", e, explicit = false))
        assertEquals(Pair("08:30", "T1"), FlightMemory.apply("08:30", "T1", e, explicit = false))
        // 추천 칩을 직접 탭(explicit=true)하면 기억 값으로 채운다
        assertEquals(Pair("10:15", "T2"), FlightMemory.apply("08:30", "T1", e, explicit = true))
        // 기억 값이 비어 있는 항목은 기존 값 유지
        assertEquals(
            Pair("08:30", "T1"),
            FlightMemory.apply("08:30", "T1", e.copy(time = "", terminal = ""), explicit = true)
        )
    }

    @Test
    fun memorySerializeRoundTripsAndSkipsBrokenLines() {
        val list = listOf(
            FlightMemory.Entry("KE703", "10:15", "T2", 300L),
            FlightMemory.Entry("TW601", "09:05", "김포공항 T1", 200L)
        )
        assertEquals(list, FlightMemory.decode(FlightMemory.encode(list)))

        // 깨진 줄·형식이 아닌 편명·빈 값은 버린다
        val messy = "KE703\t10:15\tT2\t300\nBROKEN\tabc\nXYZ\t\t\t1\nTW601\t9:05\t제1터미널\t200"
        val decoded = FlightMemory.decode(messy)
        assertEquals(listOf("KE703", "TW601"), decoded.map { it.flight })
        assertEquals("09:05", decoded[1].time)
        assertEquals("T1", decoded[1].terminal)
        assertTrue(FlightMemory.decode("").isEmpty())
    }

    // ---------- ③ 항공권·e티켓·예약 문자 출국 정보 추출 ----------

    @Test
    fun eticketTextExtractsDateFlightTimeTerminal() {
        val text = """
            KE 703
            인천국제공항 → 도쿄 나리타
            출국일 2027.02.15
            출발 10:15
            제2여객터미널
        """.trimIndent()
        val info = FlightTextParser.extract(text, today)
        assertEquals("2027-02-15", info.date)
        assertEquals("KE703", info.flight)
        assertEquals("10:15", info.time)
        assertEquals("T2", info.terminal)
        assertEquals("인천공항", info.airport)
        assertEquals("T2", info.terminalMemo())
        assertTrue(info.dateStrong)
        assertEquals("2027-02-15 · 10:15 · KE703 · T2", info.summaryLabel())
    }

    @Test
    fun bookingSmsWithMeridiemAndMonthDayRollsYearForward() {
        val text = "[HJ면세품] 출국 안내\n" +
            "출국일 12/31(목)\n" +
            "오전 9:05 출발 · TW601\n" +
            "인천공항 T1 27번 게이트"
        val info = FlightTextParser.extract(text, today)
        assertEquals("2026-12-31", info.date)
        assertEquals("TW601", info.flight)
        assertEquals("09:05", info.time)
        assertEquals("T1", info.terminal)
        assertEquals("인천공항", info.airport)

        // 1월 날짜는 내년으로 넘긴다
        val jan = FlightTextParser.extract("출국일 01/05\n7C123 오후 1:30 출발\n김포공항 1터미널", today)
        assertEquals("2027-01-05", jan.date)
        assertEquals("7C123", jan.flight)
        assertEquals("13:30", jan.time)
        assertEquals("김포공항 T1", jan.terminalMemo())
    }

    @Test
    fun dateFormatsAndTerminalVariantsAreRecognized() {
        assertEquals("2027-02-15", FlightTextParser.extract("출국일시 2027-02-15 16:05 KE703", today).date)
        assertEquals("2027-02-15", FlightTextParser.extract("출국일 2027/2/15", today).date)
        assertEquals("2027-02-15", FlightTextParser.extract("탑승일 2027년 2월 15일", today).date)
        assertEquals(
            "2027-04-02",
            FlightTextParser.extract("출국일 | 2027.04.02 | 출국정보 | 18:40 / OZ 102 / 인천공항 T1", today).date
        )

        assertEquals("T1", FlightTextParser.terminalOf("인천공항 제1터미널"))
        assertEquals("T2", FlightTextParser.terminalOf("제2여객터미널"))
        assertEquals("T2", FlightTextParser.terminalOf("2터미널"))
        assertEquals("T1", FlightTextParser.terminalOf("터미널 1"))
        assertEquals("T1", FlightTextParser.terminalOf("ICN T1"))
        assertEquals("탑승동", FlightTextParser.terminalOf("인천공항 탑승동"))
        assertEquals("", FlightTextParser.terminalOf("홍대입구역"))

        // 사용자가 입력한 터미널/공항 메모도 같은 규칙으로 정규화
        assertEquals("T2", FlightTextParser.normalizeTerminalMemo("t2"))
        assertEquals("T2", FlightTextParser.normalizeTerminalMemo("인천공항 제2터미널"))
        assertEquals("김포공항 T1", FlightTextParser.normalizeTerminalMemo("김포공항 1터미널"))
        assertEquals("인천공항", FlightTextParser.normalizeTerminalMemo("인천공항"))
        assertEquals("힐튼호텔", FlightTextParser.normalizeTerminalMemo("  힐튼호텔 "))
        assertEquals("", FlightTextParser.normalizeTerminalMemo("   "))
    }

    @Test
    fun departureTimeVariantsIncludingMeridiemAndReverseOrder() {
        assertEquals("16:05", FlightTextParser.extract("출국일: 2027-02-15 16:05 KE703", today).time)
        assertEquals("10:15", FlightTextParser.extract("KE703 10:15 출발", today).time)
        assertEquals("10:15", FlightTextParser.extract("출발시간 10:15\nKE703", today).time)
        assertEquals("13:30", FlightTextParser.extract("오후 1:30 출발", today).time)
        assertEquals("12:30", FlightTextParser.extract("오후 12:30 출발", today).time)
        assertEquals("00:10", FlightTextParser.extract("오전 12:10 출발", today).time)
        assertEquals("09:05", FlightTextParser.extract("출발 9:05", today).time)
        assertEquals("10:15", FlightTextParser.timeOf("2027-02-15 10:15 KE703"))
        // "비행시간"(소요 시간)은 출발 시각으로 보지 않는다
        assertEquals("", FlightTextParser.timeOf("비행시간 2:05"))
        // 도착 시각보다 출발 시각을 고른다
        assertEquals("10:15", FlightTextParser.extract("출발 10:15 도착 12:30 KE703", today).time)
        // 토큰 단위 정규화
        assertEquals("09:05", FlightTextParser.normalizeTimeToken("오전 9:05"))
        assertEquals("21:30", FlightTextParser.normalizeTimeToken("21:30"))
        assertEquals("", FlightTextParser.normalizeTimeToken("abc"))
    }

    @Test
    fun plainProductTextWithoutFlightInfoStaysEmpty() {
        assertTrue(FlightTextParser.extract("   ", today).isEmpty())
        assertTrue(FlightTextParser.extract("상품명: 향수\n${'$'}50.00", today).isEmpty())
    }

    // ---------- 기존 영수증 파서와의 연결 ----------

    @Test
    fun receiptParserCarriesTerminalAndStrengthenedDepartureInfo() {
        val text = """
            신세계면세점
            상품명: 설화수 윤조에센스 50ml
            수량 1 ${'$'}89.00
            출국일: 2027-02-15
            KE 703 오후 1:30 출발
            인천공항 제2터미널 인도장
        """.trimIndent()
        val items = ImportParser.parse(text, channelHint = "오프라인", today = today)
        assertEquals(1, items.size)
        val p = items[0]
        assertEquals("설화수 윤조에센스 50ml", p.name)
        assertEquals("2027-02-15", p.pickupDate)
        assertEquals("KE703", p.flightNo)
        assertEquals("13:30", p.departureTime)
        assertEquals("T2", p.terminal)
    }

    @Test
    fun manualDraftNormalizesFlightTimeAndTerminal() {
        val p = QuickEntry.buildPurchase(
            null,
            QuickEntry.Draft(
                name = "구찌 마몽 미니백", person = "박현주", store = "롯데면세점", channel = "오프라인",
                pickupDate = "2027.02.15", departureTime = "9:05", flightNo = "ke 703", terminal = "인천공항 제2터미널"
            ),
            rate = 1400.0, today = today
        )!!
        assertEquals("KE703", p.flightNo)
        assertEquals("09:05", p.departureTime)
        assertEquals("T2", p.terminal)
    }

    // ---------- v1.37 연결·제약 가드 ----------

    private fun repoFile(rel: String): java.io.File {
        val candidates = listOf(rel, "../$rel", "app/$rel", "../app/$rel")
        for (c in candidates) {
            val f = java.io.File(c)
            if (f.exists()) return f
        }
        throw AssertionError("테스트에서 파일을 찾지 못했습니다: $rel (cwd=" + java.io.File(".").absolutePath + ")")
    }

    @Test
    fun v137UiResourcesAndBackupExclusionAreWired() {
        val dialog = repoFile("app/src/main/res/layout/dialog_quick_entry.xml").readText()
        listOf("quickFlightLookup", "quickTerminal", "quickFlightMemoryGroup", "편명 조회", "길게 누르기").forEach {
            assertTrue("v1.37 레이아웃 누락: $it", dialog.contains(it))
        }
        val mainKt = repoFile("app/src/main/java/com/dsa/test06/MainActivity.kt").readText()
        listOf(
            "FlightLookup.naverUrl", "FlightLookup.googleUrl", "setOnLongClickListener",
            "FlightMemory.lookup", "FlightMemory.apply", "FlightMemoryPrefs.remember",
            "FlightTextParser.extract", "이전 기록: ", "편명 조회", "prefill"
        ).forEach { assertTrue("v1.37 MainActivity 연결 누락: $it", mainKt.contains(it)) }
        // 외부 API 키·공공데이터포털·자동 조회는 쓰지 않는다
        listOf("data.go.kr", "serviceKey", "apis.data", "공공데이터").forEach {
            assertFalse("외부 API 흔적이 있으면 안 됨: $it", mainKt.contains(it))
        }
        val memoryKt = repoFile("app/src/main/java/com/dsa/test06/FlightMemory.kt").readText()
        assertTrue(memoryKt.contains("\"flight_memory\""))
        assertFalse(memoryKt.contains("https://"))

        val build = repoFile("app/build.gradle.kts").readText()
        // v1.38: 버전은 0.01씩 올라간다 (v1.37 가드 → 최신 버전 기준으로 갱신)
        assertTrue(build.contains("versionCode = 138"))
        assertTrue(build.contains("versionName = \"1.38\""))

        // 편명 기억은 백업에서 제외 (클라우드·기기 이전 모두)
        val backup = repoFile("app/src/main/res/xml/backup_rules.xml").readText()
        assertTrue(backup.contains("flight_memory.xml"))
        val extraction = repoFile("app/src/main/res/xml/data_extraction_rules.xml").readText()
        assertEquals(2, Regex("path=\"flight_memory.xml\"").findAll(extraction).count())

        // 메인 화면 가드: 면세점 로그인·자동동기화는 여전히 없다
        assertFalse(mainKt.contains("로그인"))
    }
}
