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
}
