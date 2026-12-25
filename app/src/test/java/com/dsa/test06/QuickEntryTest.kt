package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** v1.35: 100% 수기·영수증 전용 초간편 입력 도우미 테스트. */
class QuickEntryTest {

    private val today = LocalDate.of(2026, 12, 26)

    // ---- 면세점: 입력이 아니라 칩 선택 ----

    @Test
    fun storeChipsAreFixedAndResolveToFullStoreNames() {
        assertEquals(listOf("신세계", "롯데", "신라", "현대", "기타"), QuickEntry.storeChips)
        assertEquals("신세계면세점", QuickEntry.resolveStore("신세계"))
        assertEquals("롯데면세점", QuickEntry.resolveStore("롯데"))
        assertEquals("신라면세점", QuickEntry.resolveStore("신라"))
        assertEquals("현대면세점", QuickEntry.resolveStore("현대"))
        // 기타는 직접 입력한 이름 그대로, 비어 있으면 "기타"
        assertEquals("동화면세점", QuickEntry.resolveStore("기타", " 동화면세점 "))
        assertEquals("기타", QuickEntry.resolveStore("기타", "   "))
        assertEquals("", QuickEntry.resolveStore(""))
    }

    @Test
    fun existingStoreMapsBackToItsChipSoEditingNeedsNoTyping() {
        assertEquals("신세계", QuickEntry.storeChipFor("신세계면세점"))
        assertEquals("롯데", QuickEntry.storeChipFor("롯데면세점"))
        assertEquals("신라", QuickEntry.storeChipFor("신라면세점"))
        assertEquals("현대", QuickEntry.storeChipFor("현대면세점"))
        // 신라아이파크는 신라 칩에 넣지 않고 기타(직접 입력 유지)로 둔다
        assertEquals("기타", QuickEntry.storeChipFor("신라아이파크면세점"))
        assertEquals("기타", QuickEntry.storeChipFor("동화면세점"))
        assertEquals("", QuickEntry.storeChipFor(""))
    }

    @Test
    fun channelChipsAreThreeAndUnknownChannelsAreLeftUntouched() {
        assertEquals(listOf("온라인", "오프라인", "입국장"), QuickEntry.channels)
        assertEquals("온라인", QuickEntry.channelChipFor("온라인"))
        assertEquals("오프라인", QuickEntry.channelChipFor("오프라인"))
        assertEquals("입국장", QuickEntry.channelChipFor("입국장"))
        // 예전 값 (출국장·오프라인 입국장)은 칩이 없으므로 "" → 편집 시 사용자가 누르지 않으면 기존 값 유지
        assertEquals("", QuickEntry.channelChipFor("출국장"))
        assertEquals("", QuickEntry.channelChipFor("오프라인 입국장"))
    }

    // ---- 출국일·시간·편명 원탭 자동완성 칩 ----

    @Test
    fun departureSuggestionsSortNearestFutureFirstThenRecentPastAndDedupe() {
        val list = listOf(
            Purchase(pickupDate = "2027-02-15", departureTime = "16:05", flightNo = "MU268"),
            Purchase(pickupDate = "2027-02-15", departureTime = "16:05", flightNo = "MU268"), // 중복
            Purchase(pickupDate = "2026-12-28", departureTime = "10:15", flightNo = "KE703"),
            Purchase(pickupDate = "2026-12-26", departureTime = "", flightNo = ""),           // 오늘
            Purchase(pickupDate = "2026-12-20", departureTime = "09:00", flightNo = "CZ318"), // 지난 날짜
            Purchase(pickupDate = "2026-12-10", departureTime = "09:00", flightNo = "CZ318"), // 더 지난 날짜
            Purchase(pickupDate = "", departureTime = "11:11", flightNo = "XX111"),           // 날짜 없음 제외
            Purchase(pickupDate = "not-a-date", flightNo = "YY222")                            // 잘못된 날짜 제외
        )
        val out = QuickEntry.departureSuggestions(list, today, limit = 8)
        assertEquals(
            listOf(
                "2026-12-26",
                "2026-12-28 · 10:15 · KE703",
                "2027-02-15 · 16:05 · MU268",
                "2026-12-20 · 09:00 · CZ318",
                "2026-12-10 · 09:00 · CZ318"
            ),
            out.map { it.label() }
        )
        // limit 적용
        assertEquals(2, QuickEntry.departureSuggestions(list, today, limit = 2).size)
        // 저장소에 아무 것도 없으면 빈 목록
        assertTrue(QuickEntry.departureSuggestions(emptyList(), today).isEmpty())
    }

    // ---- 수량 스텝퍼 ----

    @Test
    fun quantityStepperNeverGoesBelowOne() {
        assertEquals(1, QuickEntry.qtyStep(1, -1))
        assertEquals(1, QuickEntry.qtyStep(1, 0))
        assertEquals(2, QuickEntry.qtyStep(1, 1))
        assertEquals(5, QuickEntry.qtyStep(4, 1))
        assertEquals(3, QuickEntry.qtyStep(4, -1))
        assertEquals(1, QuickEntry.buildPurchase(null, QuickEntry.Draft(name = "립밤", quantity = 0), 1400.0)!!.quantity)
    }

    // ---- 금액: $ / ₩ 토글 ----

    @Test
    fun usdAmountAlsoFillsKrwWithRateAndKrwAmountLeavesUsdEmpty() {
        assertEquals(Pair(12.5, 17500.0), QuickEntry.priceFor(12.5, QuickEntry.CURRENCY_USD, 1400.0))
        assertEquals(Pair(0.0, 15000.0), QuickEntry.priceFor(15000.0, QuickEntry.CURRENCY_KRW, 1400.0))
        assertEquals(Pair(0.0, 0.0), QuickEntry.priceFor(0.0, QuickEntry.CURRENCY_USD, 1400.0))
        assertEquals(Pair(10.0, 0.0), QuickEntry.priceFor(10.0, QuickEntry.CURRENCY_USD, 0.0))

        // 통화 토글 환산
        assertEquals(14000.0, QuickEntry.convertAmount(10.0, QuickEntry.CURRENCY_USD, QuickEntry.CURRENCY_KRW, 1400.0), 0.01)
        assertEquals(12.5, QuickEntry.convertAmount(17500.0, QuickEntry.CURRENCY_KRW, QuickEntry.CURRENCY_USD, 1400.0), 0.001)
        assertEquals(17500.0, QuickEntry.convertAmount(17500.0, QuickEntry.CURRENCY_KRW, QuickEntry.CURRENCY_KRW, 1400.0), 0.001)

        assertEquals("12.5", QuickEntry.formatAmountInput(12.5, QuickEntry.CURRENCY_USD))
        assertEquals("10", QuickEntry.formatAmountInput(10.0, QuickEntry.CURRENCY_USD))
        assertEquals("17500", QuickEntry.formatAmountInput(17500.0, QuickEntry.CURRENCY_KRW))
        assertEquals("", QuickEntry.formatAmountInput(0.0, QuickEntry.CURRENCY_USD))
    }

    // ---- 상품명만 입력해도 저장 / 저장 & 하나 더 ----

    @Test
    fun nameOnlyManualEntryIsSavedAsPendingWithDefaults() {
        val p = QuickEntry.buildPurchase(
            null,
            QuickEntry.Draft(name = "  설화수 자음생세럼  ", person = "박현주", store = "신세계면세점", channel = "온라인"),
            rate = 1400.0, today = today
        )
        assertNotNull(p)
        assertEquals("설화수 자음생세럼", p!!.name)
        assertEquals("박현주", p.person)
        assertEquals("신세계면세점", p.store)
        assertEquals("온라인", p.channel)
        assertEquals(1, p.quantity)
        assertEquals(0.0, p.priceUsd, 0.001)
        assertEquals(0.0, p.priceKrw, 0.001)
        assertEquals("", p.voucherNo)
        assertEquals("주문완료", p.status)
        assertEquals("2026-12-26", p.purchaseDate)
        assertTrue(p.manualStatus)
        assertEquals(PurchaseStats.BUCKET_PENDING, PurchaseStats.bucketOf(p))
        // 새 항목 id가 채워진다
        assertTrue(p.id.isNotBlank())
        // 상품명이 없으면 저장하지 않는다
        assertNull(QuickEntry.buildPurchase(null, QuickEntry.Draft(name = "   "), 1400.0, today))
    }

    @Test
    fun manualEntryAppliesUsdOrKrwAmountAndFlightUppercase() {
        val usd = QuickEntry.buildPurchase(
            null,
            QuickEntry.Draft(
                name = "구찌 마몽 미니백", person = "박현주", store = "롯데면세점", channel = "오프라인",
                pickupDate = "2027-02-15", departureTime = "16:05", flightNo = "mu268",
                quantity = 2, amount = 85.5, currency = QuickEntry.CURRENCY_USD, voucherNo = " V-123 "
            ),
            rate = 1400.0, today = today
        )!!
        assertEquals(85.5, usd.priceUsd, 0.001)
        assertEquals(85.5 * 1400.0, usd.priceKrw, 0.001)
        assertEquals("MU268", usd.flightNo)
        assertEquals("V-123", usd.voucherNo)
        assertEquals(2, usd.quantity)
        assertEquals("2027-02-15", usd.pickupDate)

        val krw = QuickEntry.buildPurchase(
            null,
            QuickEntry.Draft(
                name = "향초", person = "박현주", store = "기타", channel = "입국장",
                amount = 23000.0, currency = QuickEntry.CURRENCY_KRW
            ),
            rate = 1400.0, today = today
        )!!
        assertEquals(0.0, krw.priceUsd, 0.001)
        assertEquals(23000.0, krw.priceKrw, 0.001)
    }

    @Test
    fun editingExistingReusesQuickFormAndKeepsFieldsNotInForm() {
        val existing = Purchase(
            id = "keep-id", name = "예전 이름", brand = "설화수", option = "50ml", store = "신세계면세점",
            channel = "출국장", orderNo = "ORD-9", voucherNo = "V-1", quantity = 1,
            priceUsd = 10.0, priceKrw = 14000.0, pickupDate = "2027-02-15", flightNo = "MU268",
            location = "인천 T1", status = "주문완료", memo = "메모", purchaseDate = "2026-12-20",
            person = "박현주", departureTime = "16:05", imageUrl = "https://img/x.jpg",
            manualStatus = false, productUrl = "https://product/1"
        )
        val p = QuickEntry.buildPurchase(
            existing,
            QuickEntry.Draft(
                name = "새 이름", person = "박현주", store = "신세계면세점", channel = "출국장",
                pickupDate = "2027-02-15", departureTime = "16:05", flightNo = "MU268",
                quantity = 3, amount = 20.0, currency = QuickEntry.CURRENCY_USD, voucherNo = "V-1",
                status = "수령완료", purchaseDate = "2026-12-20",
                brand = "설화수", option = "50ml", location = "인천 T1", memo = "메모",
                orderNo = "ORD-9"
            ),
            rate = 1400.0, today = today
        )
        assertSame(existing, p)
        assertEquals("keep-id", p!!.id)
        assertEquals("새 이름", p.name)
        assertEquals(3, p.quantity)
        assertEquals(20.0, p.priceUsd, 0.001)
        assertEquals("수령완료", p.status)
        assertTrue(p.manualStatus) // 상태가 바뀌었으니 수동 변경 표시
        // 폼에서 건드리지 않은 필드 보존
        assertEquals("https://img/x.jpg", p.imageUrl)
        assertEquals("https://product/1", p.productUrl)
        assertEquals("ORD-9", p.orderNo)
        assertEquals("인천 T1", p.location)
    }

    @Test
    fun manualEntriesWithSameVoucherAreNotMergedAwayOnLoad() {
        // 한 주문에 여러 상품을 같은 교환권/주문번호로 수기 등록해도 저장된 기록 정리가 합치지 않는다
        val a = QuickEntry.buildPurchase(
            null,
            QuickEntry.Draft(name = "상품 A", person = "박현주", store = "신세계면세점", voucherNo = "V-SAME"),
            1400.0, today
        )!!
        val b = QuickEntry.buildPurchase(
            null,
            QuickEntry.Draft(name = "상품 B", person = "박현주", store = "신세계면세점", voucherNo = "V-SAME"),
            1400.0, today
        )!!
        val list = mutableListOf(a, b)
        ImportParser.sanitizeStored(list, today)
        assertEquals(2, list.size)
        assertEquals(listOf("상품 A", "상품 B"), list.map { it.name })
    }

    // ---- 마지막 선택값 / 기본값 ----

    @Test
    fun defaultsPreferLastUsedThenCurrentSelectionThenFirstProfile() {
        val profiles = listOf("박현주", "김동원")
        assertEquals("김동원", QuickEntry.defaultPerson(QuickEntry.LastUsed(person = "김동원"), "박현주", profiles))
        // 마지막 사람이 프로필에서 사라졌으면 현재 화면 선택 사람
        assertEquals("박현주", QuickEntry.defaultPerson(QuickEntry.LastUsed(person = "지운사람"), "박현주", profiles))
        // 현재 선택이 "전체"면 첫 사람
        assertEquals("박현주", QuickEntry.defaultPerson(QuickEntry.LastUsed(), "전체", profiles))
        assertEquals("사람 1", QuickEntry.defaultPerson(QuickEntry.LastUsed(), "전체", emptyList()))

        assertEquals("롯데", QuickEntry.defaultStoreChip(QuickEntry.LastUsed(store = "롯데")))
        assertEquals("", QuickEntry.defaultStoreChip(QuickEntry.LastUsed(store = "없는칩")))
        assertEquals("", QuickEntry.defaultStoreChip(QuickEntry.LastUsed()))

        assertEquals("오프라인", QuickEntry.defaultChannelFor(QuickEntry.LastUsed(channel = "오프라인")))
        assertEquals("온라인", QuickEntry.defaultChannelFor(QuickEntry.LastUsed()))
        assertEquals("온라인", QuickEntry.defaultChannelFor(QuickEntry.LastUsed(channel = "출국장")))
    }

    // ---- 저장 직후 썸네일 자동 검색 트리거 ----

    @Test
    fun manualEntryWithBlankThumbTriggersAutoThumbnailSearch() {
        val p = QuickEntry.buildPurchase(
            null, QuickEntry.Draft(name = "알로에99%촉촉수딩젤", person = "박현주", store = "신세계면세점"), 1400.0, today
        )!!
        assertTrue(ThumbSearch.needsAutoSearch(p.name, p.brand, p.imageUrl, p.productUrl))
        // 이미 썸네일 주소가 있으면 검색하지 않는다
        assertFalse(ThumbSearch.needsAutoSearch("알로에 젤", "", "https://img/a.jpg", ""))
        // 상품명이 비어 검색어를 만들 수 없으면 검색하지 않는다
        assertFalse(ThumbSearch.needsAutoSearch("  ", "", "", ""))
        // 검색어 후보는 상품명·브랜드만 쓴다 (교환권·사람 이름 등 개인정보 없음)
        val queries = ThumbSearch.queryCandidates(p.name, "토니모리")
        assertTrue(queries.isNotEmpty())
        assertTrue(queries.all { !it.contains("박현주") && !it.contains("V-SAME") })
        assertTrue(queries.any { it.contains("토니모리") })
    }

    // ---- v1.36: 최근 입력·품목 자동완성 제안 ----

    @Test
    fun itemSuggestionsPreferRecentMatchesAndSkipUiOrPlaceholderNames() {
        val list = listOf(
            Purchase(name = "설화수 윤조에센스 50ml", brand = "설화수", option = "50ml"),
            Purchase(name = "전자영수증 / 교환권 보기"),
            Purchase(name = "롯데면세점 주문 #2609650000000001 (인도완료)"),
            Purchase(name = "   "),
            Purchase(name = "라네즈 립 마스크", brand = "라네즈"),
            Purchase(name = "설화수 윤조에센스 50ml", brand = "설화수", option = "50ml"), // 중복
            Purchase(name = "설화수 자음생세럼")
        )
        // 빈 검색어: 최근 입력 순(뒤쪽부터), 중복·UI 문구·placeholder·빈 이름 제외
        assertEquals(
            listOf("설화수 자음생세럼", "설화수 윤조에센스 50ml", "라네즈 립 마스크"),
            QuickEntry.recentItemNames(list, 8)
        )
        assertEquals(
            listOf("설화수 자음생세럼", "설화수 윤조에센스 50ml"),
            QuickEntry.itemSuggestions(list, "설화수")
        )
        assertEquals(listOf("설화수 윤조에센스 50ml"), QuickEntry.itemSuggestions(list, "윤조"))
        // 이미 이름을 완전히 입력했으면 같은 이름은 제안에서 뺀다
        assertTrue(QuickEntry.itemSuggestions(list, "설화수 윤조에센스 50ml").isEmpty())
        assertEquals(listOf("라네즈 립 마스크"), QuickEntry.itemSuggestions(list, "립 마스크", 1))
        assertTrue(QuickEntry.itemSuggestions(list, "없는상품").isEmpty())
        // 가장 최근 같은 이름의 기록 → 브랜드·옵션 자동 채움
        val prior = QuickEntry.findPrior(list, "설화수 윤조에센스 50ml")!!
        assertEquals("설화수", prior.brand)
        assertEquals("50ml", prior.option)
        assertNull(QuickEntry.findPrior(list, "없는상품"))
    }

    // ---- v1.36 디자인·편의 연결 가드 ----

    @Test
    fun v136DesignAndUxWiringIsPresent() {
        val main = repoFile("app/src/main/res/layout/activity_main.xml").readText()
        assertTrue(main.contains("heroStoreBadges"))
        assertTrue(main.contains("departureFilterGroup"))
        assertTrue(main.contains("@color/pink"))
        val dialog = repoFile("app/src/main/res/layout/dialog_quick_entry.xml").readText()
        assertTrue(dialog.contains("quickSuggestGroup"))
        assertTrue(dialog.contains("quickThumbButton"))
        val colors = repoFile("app/src/main/res/values/colors.xml").readText()
        assertTrue(colors.contains("#F472B6"))
        val mainKt = repoFile("app/src/main/java/com/dsa/test06/MainActivity.kt").readText()
        listOf(
            "heroStoreBadges", "departureFilterGroup", "quickSuggestGroup", "quickThumbButton",
            "Snackbar", "되돌리기", "Undo.", "BackupMerge", "force = true", "최근 입력순",
            "buildDepartureFilterChips", "renderNameSuggestions", "retryThumb", "bg_pill_store"
        ).forEach { assertTrue("v1.36 연결 누락: $it", mainKt.contains(it)) }
        // 로그인·자동동기화는 여전히 없다
        assertFalse(mainKt.contains("StoreLoginActivity"))
        assertFalse(mainKt.contains("로그인"))
    }

    // ---- 로그인·자동 동기화 진입점 완전 제거 (리소스/화면 가드) ----

    private fun repoFile(rel: String): java.io.File {
        val candidates = listOf(rel, "../$rel", "app/$rel", "../app/$rel")
        for (c in candidates) {
            val f = java.io.File(c)
            if (f.exists()) return f
        }
        throw AssertionError("테스트에서 파일을 찾지 못했습니다: $rel (cwd=" + java.io.File(".").absolutePath + ")")
    }

    @Test
    fun loginAndAutoSyncEntryPointsAreRemovedFromMenuLayoutAndManifest() {
        val menu = repoFile("app/src/main/res/menu/main_menu.xml").readText()
        listOf("action_login", "action_sync", "action_diag", "면세점 로그인", "자동 동기화", "진단 로그", "실시간 동기화")
            .forEach { assertFalse("메뉴에 남아 있으면 안 됨: $it", menu.contains(it)) }
        assertTrue(menu.contains("action_manual"))
        assertTrue(menu.contains("action_receipt"))
        assertTrue(menu.contains("직접 입력"))

        val layout = repoFile("app/src/main/res/layout/activity_main.xml").readText()
        listOf("loginButton", "syncStatus", "syncProgress", "scanButton", "면세점 로그인", "실시간 동기화", "로그인 만료", "진단")
            .forEach { assertFalse("메인 화면에 남아 있으면 안 됨: $it", layout.contains(it)) }
        assertTrue(layout.contains("quickManualButton"))
        assertTrue(layout.contains("quickReceiptButton"))
        assertTrue(layout.contains("fab"))

        val manifest = repoFile("app/src/main/AndroidManifest.xml").readText()
        assertFalse(manifest.contains("StoreLoginActivity"))
        assertTrue(manifest.contains("android:label=\"@string/app_name\""))

        val main = repoFile("app/src/main/java/com/dsa/test06/MainActivity.kt").readText()
        listOf(
            "StoreLoginActivity", "PersonSessions", "AutoSync.syncOnLaunch", "AutoSync.syncAll",
            "AutoSync.scheduleDaily", "showLoginChoice", "runManualSync", "showDiagnostics",
            "action_login", "action_sync", "action_diag", "로그인", "만료", "진단"
        ).forEach { assertFalse("MainActivity에 남아 있으면 안 됨: $it", main.contains(it)) }
        // 수기·영수증 2가지 선택과 저장 & 하나 더가 연결되어 있다
        assertTrue(main.contains("직접 입력 (수기)"))
        assertTrue(main.contains("영수증으로 넣기"))
        assertTrue(main.contains("저장 & 하나 더"))
        assertTrue(main.contains("ThumbLoader.prefetch"))
    }

    @Test
    fun appNameAndPinkIconResourcesAreWired() {
        val strings = repoFile("app/src/main/res/values/strings.xml").readText()
        assertTrue(strings.contains("HJ 면세품 수령"))

        val launcher = repoFile("app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml").readText()
        assertTrue(launcher.contains("@drawable/ic_launcher_foreground"))
        assertTrue(launcher.contains("@drawable/ic_launcher_background"))
        assertTrue(repoFile("app/src/main/res/drawable-xxxhdpi/ic_launcher_foreground.png").length() > 0)
        assertTrue(repoFile("app/src/main/res/mipmap-xxxhdpi/ic_launcher.png").length() > 0)
        assertTrue(repoFile("app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png").length() > 0)

        val bg = repoFile("app/src/main/res/drawable/ic_launcher_background.xml").readText()
        assertTrue(bg.contains("#FA9BA6"))
        assertTrue(bg.contains("#D92778"))
    }
}
