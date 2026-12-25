package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PurchaseStatsTest {

    private val today = LocalDate.of(2026, 12, 25)

    @Test
    fun bucketsClassifyPendingReceivedAndCanceled() {
        assertEquals(PurchaseStats.BUCKET_PENDING, PurchaseStats.bucketOf(Purchase(name = "a", status = "주문완료")))
        assertEquals(PurchaseStats.BUCKET_PENDING, PurchaseStats.bucketOf(Purchase(name = "a", status = "상품이동중")))
        assertEquals(PurchaseStats.BUCKET_RECEIVED, PurchaseStats.bucketOf(Purchase(name = "a", status = "인도완료")))
        assertEquals(PurchaseStats.BUCKET_RECEIVED, PurchaseStats.bucketOf(Purchase(name = "a", status = "수령완료")))
        assertEquals(PurchaseStats.BUCKET_CANCELED, PurchaseStats.bucketOf(Purchase(name = "a", status = "취소완료")))
        assertEquals(PurchaseStats.BUCKET_CANCELED, PurchaseStats.bucketOf(Purchase(name = "a", status = "결제실패")))
    }

    @Test
    fun storeKeysMapToFiveDutyFreeFilters() {
        assertEquals("현대", PurchaseStats.storeKeyOf("현대면세점"))
        assertEquals("신세계", PurchaseStats.storeKeyOf("신세계면세점"))
        assertEquals("롯데", PurchaseStats.storeKeyOf("롯데면세점"))
        assertEquals("신라아이파크", PurchaseStats.storeKeyOf("신라아이파크면세점"))
        assertEquals("신라", PurchaseStats.storeKeyOf("신라면세점"))
        assertEquals("", PurchaseStats.storeKeyOf(""))
        assertEquals("", PurchaseStats.storeKeyOf("기타면세점"))
        assertEquals(listOf("현대", "신세계", "롯데", "신라아이파크", "신라"), PurchaseStats.storeFilters)
        assertEquals("신라아이파크", PurchaseStats.storeLabel("신라아이파크"))
    }

    @Test
    fun limitPercentAndKeysFollowEightHundredDollarRule() {
        assertEquals(1, PurchaseStats.limitPercent(6.0))
        assertEquals(0, PurchaseStats.limitPercent(0.0))
        assertEquals(80, PurchaseStats.limitPercent(640.0))
        assertEquals(100, PurchaseStats.limitPercent(800.0))
        assertEquals(125, PurchaseStats.limitPercent(1000.0))

        // 여유 / 주의(80% 이상) / 한도 초과 / 출국 경과
        assertEquals("ok", PurchaseStats.limitKey(6.0, 52))
        assertEquals("여유", PurchaseStats.limitLabel(6.0, 52))
        assertEquals(794.0, PurchaseStats.remainingUsd(6.0), 0.001)

        assertEquals("warn", PurchaseStats.limitKey(640.0, 10))
        assertEquals("주의", PurchaseStats.limitLabel(640.0, 10))
        assertEquals("warn", PurchaseStats.limitKey(800.0, 10))

        assertEquals("over", PurchaseStats.limitKey(800.01, 10))
        assertEquals("한도 초과", PurchaseStats.limitLabel(800.01, 10))

        assertEquals("past", PurchaseStats.limitKey(6.0, -1))
        assertEquals("출국 경과", PurchaseStats.limitLabel(6.0, -1))
    }

    @Test
    fun departureGroupsGroupByDateAndFlightAndPutUnknownLast() {
        val items = listOf(
            Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0, priceKrw = 2681.0,
                pickupDate = "2027-02-15", flightNo = "MU268", voucherNo = "V1"),
            Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0, priceKrw = 2699.0,
                pickupDate = "2027-02-15", flightNo = "MU268", voucherNo = "V2"),
            Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0, priceKrw = 2701.0,
                pickupDate = "2027-02-15", flightNo = "MU268", voucherNo = "V3"),
            Purchase(name = "립밤", priceUsd = 12.0, pickupDate = "", flightNo = ""),
            Purchase(name = "세럼", priceUsd = 50.0, pickupDate = "2027-03-01", flightNo = "KE703")
        )
        val groups = PurchaseStats.departureGroups(items)
        assertEquals(3, groups.size)
        val feb = groups.first { it.date == "2027-02-15" }
        assertEquals("MU268", feb.flight)
        assertEquals(3, feb.count)
        assertEquals(6.0, feb.totalUsd, 0.001)
        assertEquals("2027-02-15|MU268", feb.key)
        assertEquals("02/15", PurchaseStats.shortDate(feb.date))
        // 출국일 미정은 맨 뒤
        assertEquals("", groups.last().date)
        assertEquals("미정", PurchaseStats.shortDate(groups.last().date))
        // 다른 편명은 따로 묶인다
        assertEquals(1, groups.first { it.flight == "KE703" }.count)
    }

    @Test
    fun nearestDepartureFindsSoonestFutureAndIgnoresPast() {
        val items = listOf(
            Purchase(name = "지난 출국", priceUsd = 2.0, pickupDate = "2026-12-18", flightNo = "MU268"),
            Purchase(name = "먼 출국", priceUsd = 2.0, pickupDate = "2027-03-02", flightNo = "KE1"),
            Purchase(name = "가장 가까운 출국", priceUsd = 2.0, pickupDate = "2027-02-15", flightNo = "MU268")
        )
        val near = PurchaseStats.nearestDeparture(items, today)
        assertEquals("2027-02-15", near?.first)
        assertEquals(52L, near?.second)
        // 오늘 출국도 포함
        assertEquals(0L, PurchaseStats.nearestDeparture(
            listOf(Purchase(name = "오늘", priceUsd = 1.0, pickupDate = "2026-12-25")), today
        )?.second)
        // 지난 출국만 있으면 없음
        assertNull(PurchaseStats.nearestDeparture(
            listOf(Purchase(name = "지난", priceUsd = 1.0, pickupDate = "2026-12-18")), today
        ))
    }

    @Test
    fun dateAndMoneyFormatting() {
        assertEquals("02/15", PurchaseStats.shortDate("2027-02-15"))
        assertEquals("미정", PurchaseStats.shortDate(""))
        assertEquals(52L, PurchaseStats.daysUntil("2027-02-15", today))
        assertEquals(-7L, PurchaseStats.daysUntil("2026-12-18", today))
        assertNull(PurchaseStats.daysUntil("", today))
        assertEquals("$6.00", PurchaseStats.formatUsd(6.0))
        assertEquals("$1,234.50", PurchaseStats.formatUsd(1234.5))
        assertEquals("₩8,081", PurchaseStats.formatKrw(8081.0))
        assertEquals(true, PurchaseStats.isValidDate("2027-02-15"))
        assertEquals(false, PurchaseStats.isValidDate("2027.02.15"))
    }

    @Test
    fun thumbCategoryClassifiesProductsIntoPremiumBadges() {
        assertEquals(ThumbCategory.BEAUTY, ThumbCategory.classify("알로에99%촉촉수딩젤2", ""))
        assertEquals(ThumbCategory.PERFUME, ThumbCategory.classify("잉글리쉬 페어 코롱 30ml", "조말론"))
        assertEquals(ThumbCategory.LIQUOR, ThumbCategory.classify("발베니 12년", ""))
        assertEquals(ThumbCategory.FASHION, ThumbCategory.classify("마몽 미니백", "구찌"))
        assertEquals(ThumbCategory.ELECTRONICS, ThumbCategory.classify("무선 헤드폰", ""))
        assertEquals(ThumbCategory.FOOD, ThumbCategory.classify("홍삼정", ""))
        assertEquals(ThumbCategory.DEFAULT, ThumbCategory.classify("알수없는상품", ""))
        // 모든 카테고리의 그라디언트는 시작·끝 2색
        listOf(ThumbCategory.PERFUME, ThumbCategory.LIQUOR, ThumbCategory.BEAUTY,
            ThumbCategory.FASHION, ThumbCategory.ELECTRONICS, ThumbCategory.FOOD, ThumbCategory.DEFAULT).forEach {
            assertEquals(2, ThumbCategory.gradient(it).size)
        }
        assertEquals("BAG", ThumbCategory.iconKey(ThumbCategory.DEFAULT))
    }

    // ---- v1.25: 사람별 미수령 개수 + 가장 가까운 출국 D-day ----

    @Test
    fun personPendingSummariesCountPendingItemsAndNearestDdayPerPerson() {
        val items = listOf(
            Purchase(name = "알로에", person = "박현주", status = "주문완료", pickupDate = "2027-02-15", flightNo = "MU268"),
            Purchase(name = "립밤", person = "박현주", status = "상품준비", pickupDate = "2027-02-15", flightNo = "MU268"),
            Purchase(name = "세럼", person = "박현주", status = "인도장도착", pickupDate = "2027-03-01", flightNo = "KE703"),
            // 수령완료·취소는 세지 않는다
            Purchase(name = "이미 받음", person = "박현주", status = "수령완료", pickupDate = "2027-01-01"),
            Purchase(name = "취소", person = "박현주", status = "취소완료", pickupDate = "2027-01-02"),
            // 김동원: 미래 출국 1건
            Purchase(name = "향수", person = "김동원", status = "주문완료", pickupDate = "2026-12-30", flightNo = "OZ101")
        )
        val list = PurchaseStats.personPendingSummaries(listOf("박현주", "김동원", "빈사람"), items, today)
        assertEquals(3, list.size)

        val park = list[0]
        assertEquals("박현주", park.name)
        assertEquals(3, park.pendingCount)
        assertEquals("2027-02-15", park.nearestDate)
        assertEquals("MU268", park.nearestFlight)
        assertEquals(52L, park.daysUntil)
        assertEquals("D-52", park.ddayText())
        assertEquals("future", park.ddayTone())
        assertEquals(0, park.undatedCount)
        assertEquals(0, park.pastCount)

        val kim = list[1]
        assertEquals("김동원", kim.name)
        assertEquals(1, kim.pendingCount)
        assertEquals("OZ101", kim.nearestFlight)
        assertEquals(5L, kim.daysUntil)
        assertEquals("D-5", kim.ddayText())

        // 미수령이 없는 사람
        val empty = list[2]
        assertEquals("빈사람", empty.name)
        assertEquals(0, empty.pendingCount)
        assertNull(empty.daysUntil)
        assertEquals("챙길 없음", empty.ddayText())
        assertEquals("none", empty.ddayTone())
    }

    @Test
    fun personPendingSummariesHandleTodayPastAndUndatedDepartures() {
        val items = listOf(
            // 오늘 출국 → D-DAY
            Purchase(name = "오늘", person = "A", status = "주문완료", pickupDate = "2026-12-25"),
            // 지난 출국만 있는 사람 → 출국 경과
            Purchase(name = "지난", person = "B", status = "주문완료", pickupDate = "2026-12-18"),
            // 출국일 미정만 있는 사람
            Purchase(name = "미정", person = "C", status = "주문완료", pickupDate = ""),
            // 미래 + 미정이 섞인 사람 → 미래 D-day 우선, 미정 건수도 함께
            Purchase(name = "미래", person = "D", status = "주문완료", pickupDate = "2026-12-28", flightNo = "KE1"),
            Purchase(name = "미정2", person = "D", status = "주문완료", pickupDate = "")
        )
        val list = PurchaseStats.personPendingSummaries(listOf("A", "B", "C", "D"), items, today)
        val a = list.first { it.name == "A" }
        assertEquals("D-DAY", a.ddayText())
        assertEquals("soon", a.ddayTone())
        assertEquals(0L, a.daysUntil)

        val b = list.first { it.name == "B" }
        assertNull(b.daysUntil)
        assertEquals(1, b.pastCount)
        assertEquals("출국 경과", b.ddayText())
        assertEquals("past", b.ddayTone())

        val c = list.first { it.name == "C" }
        assertEquals(1, c.undatedCount)
        assertEquals("출국일 미정", c.ddayText())
        assertEquals("undated", c.ddayTone())

        val d = list.first { it.name == "D" }
        assertEquals(2, d.pendingCount)
        assertEquals(3L, d.daysUntil)
        assertEquals("D-3", d.ddayText())
        assertEquals("soon", d.ddayTone())
        assertEquals(1, d.undatedCount)
    }

    @Test
    fun personPendingSummariesIncludePeopleMissingFromProfileList() {
        val items = listOf(
            Purchase(name = "x", person = "프로필없는사람", status = "주문완료", pickupDate = "2027-02-15")
        )
        val list = PurchaseStats.personPendingSummaries(listOf("박현주"), items, today)
        assertEquals(listOf("박현주", "프로필없는사람"), list.map { it.name })
        assertEquals(1, list[1].pendingCount)
        assertEquals("D-52", list[1].ddayText())
    }

    @Test
    fun ddayLabelFormatsTodayFutureAndPast() {
        assertEquals("D-DAY", PurchaseStats.ddayLabel(0))
        assertEquals("D-1", PurchaseStats.ddayLabel(1))
        assertEquals("D-52", PurchaseStats.ddayLabel(52))
        assertEquals("D+7", PurchaseStats.ddayLabel(-7))
    }

    // ---- v1.26: 호칭(님) · 면세점별 미수령 개수 · 미수령 전용 목록 ----

    @Test
    fun heroTitleAddsHonorificToPersonButNotToAllAndNeverDoublesNim() {
        assertEquals("박현주님 챙길 면세품 3건", PurchaseStats.heroTitle("박현주", 3))
        assertEquals("전체 챙길 면세품 5건", PurchaseStats.heroTitle("전체", 5))
        assertEquals("챙길 면세품 0건", PurchaseStats.heroTitle("", 0))
        // 이미 '님'으로 끝나는 이름은 '님님'이 되지 않는다
        assertEquals("박현주님", PurchaseStats.honorific("박현주님"))
        assertEquals("박현주님 챙길 면세품 2건", PurchaseStats.heroTitle("박현주님", 2))
        assertEquals("박현주님 챙길 면세품 2건", PurchaseStats.heroTitle(" 박현주님 ", 2))
        assertEquals("전체", PurchaseStats.honorific("전체"))
        assertEquals("", PurchaseStats.honorific("  "))
    }

    @Test
    fun pendingStoreCountsCountOnlyPendingAndOmitZeroStores() {
        val items = listOf(
            Purchase(name = "a", store = "신세계면세점", status = "주문완료"),
            Purchase(name = "b", store = "신세계면세점", status = "상품이동중"),
            Purchase(name = "c", store = "신세계면세점", status = "인도장도착"),
            Purchase(name = "d", store = "롯데면세점", status = "주문완료"),
            Purchase(name = "e", store = "신라면세점", status = "결제완료"),
            Purchase(name = "f", store = "신라면세점", status = "상품준비"),
            // 수령완료·취소는 세지 않는다
            Purchase(name = "g", store = "현대면세점", status = "수령완료"),
            Purchase(name = "h", store = "현대면세점", status = "취소완료"),
            Purchase(name = "i", store = "신라면세점", status = "취소처리중")
        )
        val pending = items.filter { PurchaseStats.bucketOf(it) == PurchaseStats.BUCKET_PENDING }
        val counts = PurchaseStats.pendingStoreCounts(pending)
        // storeFilters 순서(현대·신세계·롯데·신라아이파크·신라) 중 0건인 현대·신라아이파크는 생략
        assertEquals(listOf("신세계", "롯데", "신라"), counts.map { it.name })
        assertEquals(listOf(3, 1, 2), counts.map { it.count })
        assertEquals("신세계 3 · 롯데 1 · 신라 2", PurchaseStats.storeBreakdownText(pending))
        assertEquals("", PurchaseStats.storeBreakdownText(emptyList()))
    }

    @Test
    fun pendingStoreCountsHandleShillaIParkAndUnknownStores() {
        val pending = listOf(
            Purchase(name = "a", store = "신라아이파크면세점", status = "주문완료"),
            Purchase(name = "b", store = "신라면세점", status = "주문완료"),
            Purchase(name = "c", store = "", status = "주문완료"),
            Purchase(name = "d", store = "기타면세점", status = "주문완료")
        )
        assertEquals("신라아이파크 1 · 신라 1 · 기타 2", PurchaseStats.storeBreakdownText(pending))
        // 신라아이파크가 신라로 합쳐지지 않는다
        assertEquals(listOf("신라아이파크", "신라", "기타"), PurchaseStats.pendingStoreCounts(pending).map { it.name })
    }

    @Test
    fun personPendingSummariesCarryPerStoreCountsForEachPerson() {
        val items = listOf(
            Purchase(name = "a", person = "박현주", store = "신세계면세점", status = "주문완료", pickupDate = "2027-02-15"),
            Purchase(name = "b", person = "박현주", store = "신세계면세점", status = "상품준비", pickupDate = "2027-02-15"),
            Purchase(name = "c", person = "박현주", store = "롯데면세점", status = "인도장도착", pickupDate = "2027-02-15"),
            Purchase(name = "d", person = "김동원", store = "신라면세점", status = "주문완료", pickupDate = "2026-12-30"),
            Purchase(name = "e", person = "김동원", store = "현대면세점", status = "수령완료", pickupDate = "2026-12-30")
        )
        val list = PurchaseStats.personPendingSummaries(listOf("박현주", "김동원", "빈사람"), items, today)
        val park = list.first { it.name == "박현주" }
        assertEquals("신세계 2 · 롯데 1", park.storeText())
        val kim = list.first { it.name == "김동원" }
        assertEquals("신라 1", kim.storeText())
        val empty = list.first { it.name == "빈사람" }
        assertEquals("", empty.storeText())
        assertEquals(emptyList<PurchaseStats.StoreCount>(), empty.storeCounts)
    }

    @Test
    fun listModeShowsOnlyPendingByDefaultAndOnlyHistoryWhenRequested() {
        val pending = Purchase(name = "p", status = "주문완료")
        val moving = Purchase(name = "m", status = "상품이동중")
        val received = Purchase(name = "r", status = "인도완료")
        val canceled = Purchase(name = "c", status = "취소완료")
        val failed = Purchase(name = "f", status = "결제실패")
        val items = listOf(pending, moving, received, canceled, failed)

        val main = items.filter { PurchaseStats.matchesListMode(it, history = false) }
        assertEquals(listOf("p", "m"), main.map { it.name })

        val history = items.filter { PurchaseStats.matchesListMode(it, history = true) }
        assertEquals(listOf("r", "c", "f"), history.map { it.name })

        // 미수령 + 지난 내역 = 전체 데이터(내부 데이터는 그대로 보존)
        assertEquals(items.size, main.size + history.size)
    }

    // ---- v1.36: 정렬 · 출국일 빠른 필터 ----

    @Test
    fun sortForModeSupportsPickupPurchasePriceAndRecentInput() {
        val a = Purchase(name = "a", pickupDate = "2026-12-28", flightNo = "MU268", purchaseDate = "2026-12-20", priceUsd = 10.0)
        val b = Purchase(name = "b", pickupDate = "2026-12-25", flightNo = "KE703", purchaseDate = "2026-12-22", priceUsd = 50.0)
        val c = Purchase(name = "c", pickupDate = "", flightNo = "", purchaseDate = "2026-12-21", priceUsd = 30.0)
        val d = Purchase(name = "d", pickupDate = "2026-12-20", flightNo = "CZ318", purchaseDate = "2026-12-19", priceUsd = 5.0)
        val list = listOf(a, b, c, d)
        // 수령일순: 오늘 → 미래 → 지난 → 미정
        assertEquals(listOf("b", "a", "d", "c"), PurchaseStats.sortForMode(list, PurchaseStats.SORT_PICKUP, today).map { it.name })
        assertEquals(listOf("b", "c", "a", "d"), PurchaseStats.sortForMode(list, PurchaseStats.SORT_PURCHASE, today).map { it.name })
        assertEquals(listOf("b", "c", "a", "d"), PurchaseStats.sortForMode(list, PurchaseStats.SORT_PRICE, today).map { it.name })
        // 최근 입력순: 목록 뒤쪽(맨 나중에 추가)부터
        assertEquals(listOf("d", "c", "b", "a"), PurchaseStats.sortForMode(list, PurchaseStats.SORT_RECENT, today).map { it.name })
    }

    @Test
    fun departureFilterOptionsListFutureSoonestFirstThenRecentPastWithCounts() {
        val items = listOf(
            Purchase(name = "a", pickupDate = "2026-12-25", flightNo = "KE703"),
            Purchase(name = "b", pickupDate = "2026-12-25", flightNo = "KE703"),
            Purchase(name = "c", pickupDate = "2026-12-28", flightNo = "MU268"),
            Purchase(name = "d", pickupDate = "2026-12-20", flightNo = "CZ318"),
            Purchase(name = "e", pickupDate = ""),
            Purchase(name = "f", pickupDate = "bad-date", flightNo = "XX999")
        )
        val opts = PurchaseStats.departureFilterOptions(items, today, 6)
        assertEquals(3, opts.size)
        assertEquals("2026-12-25|KE703", opts[0].key)
        assertEquals(2, opts[0].count)
        assertEquals("12/25 KE703 · 2건 · D-DAY", opts[0].label())
        assertEquals("2026-12-28|MU268", opts[1].key)
        assertEquals("12/28 MU268 · 1건 · D-3", opts[1].label())
        assertEquals("12/20 CZ318 · 1건 · D+5", opts[2].label())
        assertEquals(1, PurchaseStats.departureFilterOptions(items, today, 1).size)
        assertEquals(true, PurchaseStats.departureFilterOptions(emptyList(), today).isEmpty())
    }
}
