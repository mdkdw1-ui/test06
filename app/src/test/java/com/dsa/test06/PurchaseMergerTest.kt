package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PurchaseMergerTest {

    private val today = LocalDate.of(2026, 12, 25)
    private val todayIso = today.toString()

    private fun oldFake(voucher: String, purchaseDate: String, krw: Double) = Purchase(
        id = "old-$voucher",
        name = "전자영수증 / 교환권 보기",
        store = "신세계면세점",
        channel = "오프라인",
        voucherNo = voucher,
        priceUsd = 2.0,
        priceKrw = krw,
        purchaseDate = purchaseDate,
        pickupDate = purchaseDate,
        status = "주문완료",
        person = "박현주"
    )

    private fun fresh(voucher: String, purchaseDate: String, krw: Double) = Purchase(
        name = "알로에99%촉촉수딩젤2",
        store = "신세계면세점",
        channel = "오프라인",
        voucherNo = voucher,
        priceUsd = 2.0,
        priceKrw = krw,
        purchaseDate = purchaseDate,
        pickupDate = "2027-02-15",
        departureTime = "16:05",
        flightNo = "MU268",
        location = "명동점",
        status = "주문완료"
    )

    @Test
    fun oldFakeButtonTitleIsReplacedWithRealProductNameAndWrongDepartureDateIsFixed() {
        val existing = mutableListOf(
            oldFake("0526122216700002", "2026-12-22", 2681.0),
            oldFake("0526122016700005", "2026-12-20", 2699.0),
            oldFake("0526121816700003", "2026-12-18", 2701.0)
        )
        val incoming = listOf(
            fresh("0526122216700002", "2026-12-22", 2681.0),
            fresh("0526122016700005", "2026-12-20", 2699.0),
            fresh("0526121816700003", "2026-12-18", 2701.0)
        )
        val result = PurchaseMerger.merge(existing, "박현주", "신세계면세점", incoming, today)

        // 새 항목을 늘리지 않고 기존 3건을 교정한다
        assertEquals(3, existing.size)
        assertEquals(0, result.added)
        assertEquals(3, result.updated)
        existing.forEach { p ->
            assertEquals("알로에99%촉촉수딩젤2", p.name)
            assertEquals("2027-02-15", p.pickupDate)
            assertEquals("MU268", p.flightNo)
            assertEquals("16:05", p.departureTime)
            assertEquals("명동점", p.location)
            assertEquals("주문완료", p.status)
            assertFalse(ImportParser.isUiTextName(p.name))
            assertTrue(p.isPendingPickup())
        }
        // 구매일은 각각 보존
        assertEquals("2026-12-22", existing.first { it.voucherNo == "0526122216700002" }.purchaseDate)
        assertEquals("2026-12-20", existing.first { it.voucherNo == "0526122016700005" }.purchaseDate)
        assertEquals("2026-12-18", existing.first { it.voucherNo == "0526121816700003" }.purchaseDate)
    }

    @Test
    fun sanitizedRowsWithBlankNameAreRepairedByVoucher() {
        val existing = mutableListOf(
            oldFake("0526122216700002", "2026-12-22", 2681.0),
            oldFake("0526122016700005", "2026-12-20", 2699.0),
            oldFake("0526121816700003", "2026-12-18", 2701.0)
        )
        // 앱 시작 시 로드 마이그레이션: UI 문구 제목은 비워지고, 구매일과 같은 지난 출국일도 비워진다
        assertTrue(ImportParser.sanitizeStored(existing, today))
        existing.forEach { p ->
            assertEquals("", p.name)
            assertEquals("", p.pickupDate)
        }
        val incoming = listOf(
            fresh("0526122216700002", "2026-12-22", 2681.0),
            fresh("0526122016700005", "2026-12-20", 2699.0),
            fresh("0526121816700003", "2026-12-18", 2701.0)
        )
        val result = PurchaseMerger.merge(existing, "박현주", "신세계면세점", incoming, today)
        assertEquals(3, existing.size)
        assertEquals(0, result.added)
        assertEquals(3, result.updated)
        existing.forEach { p ->
            assertEquals("알로에99%촉촉수딩젤2", p.name)
            assertEquals("2027-02-15", p.pickupDate)
            assertEquals("MU268", p.flightNo)
        }
    }

    @Test
    fun sameRealNameIsNotCountedAsUpdatedAndDuplicatesAreMerged() {
        val existing = mutableListOf(
            Purchase(name = "알로에99%촉촉수딩젤2", store = "신세계면세점", channel = "오프라인",
                voucherNo = "V1", priceUsd = 2.0, priceKrw = 2681.0, purchaseDate = "2026-12-22",
                pickupDate = "2027-02-15", flightNo = "MU268", departureTime = "16:05",
                location = "명동점", status = "주문완료", person = "박현주")
        )
        val incoming = listOf(
            Purchase(name = "알로에99%촉촉수딩젤2", store = "신세계면세점", channel = "오프라인",
                voucherNo = "V1", priceUsd = 2.0, priceKrw = 2681.0, purchaseDate = "2026-12-22",
                pickupDate = "2027-02-15", flightNo = "MU268", departureTime = "16:05",
                location = "명동점", status = "주문완료")
        )
        val result = PurchaseMerger.merge(existing, "박현주", "신세계면세점", incoming, today)
        assertEquals(1, existing.size)
        assertEquals(0, result.added)
        assertEquals(0, result.updated)
        assertEquals("2027-02-15", existing[0].pickupDate)
    }

    @Test
    fun receivedAndInvalidItemsAreNotAdded() {
        val existing = mutableListOf<Purchase>()
        val items = listOf(
            // 인도완료는 처음 보는 주문이라 추가하지 않는다
            Purchase(name = "알로에99%촉촉수딩젤2", store = "신세계면세점", voucherNo = "R1",
                priceUsd = 2.0, priceKrw = 2681.0, status = "인도완료"),
            // 유효 주문 아님: 상품명만 있고 가격·교환권이 없다 (빈 li.frmSel 한 건)
            Purchase(name = "알로에99%촉촉수딩젤2", store = "신세계면세점", status = "주문완료"),
            // 진짜 미수령 주문
            fresh("P1", "2026-12-22", 2681.0)
        )
        val result = PurchaseMerger.merge(existing, "박현주", "신세계면세점", items, today)
        assertEquals(1, existing.size)
        assertEquals(1, result.added)
        assertEquals("P1", existing[0].voucherNo)
        assertEquals("박현주", existing[0].person)
    }

    @Test
    fun futureDepartureIsNotOverwrittenByPastDate() {
        val existing = mutableListOf(
            Purchase(name = "알로에99%촉촉수딩젤2", store = "신세계면세점", voucherNo = "V9",
                priceUsd = 2.0, priceKrw = 2681.0, purchaseDate = "2026-12-22",
                pickupDate = "2027-02-15", flightNo = "MU268", status = "주문완료", person = "박현주")
        )
        val stale = Purchase(name = "알로에99%촉촉수딩젤2", store = "신세계면세점", voucherNo = "V9",
            priceUsd = 2.0, priceKrw = 2681.0, purchaseDate = "2026-12-22",
            pickupDate = "2026-12-22", flightNo = "MU268", status = "주문완료")
        PurchaseMerger.merge(existing, "박현주", "신세계면세점", listOf(stale), today)
        assertEquals("2027-02-15", existing[0].pickupDate)
    }

    @Test
    fun sameDayDepartureInThePastIsKeptForCompletedItems() {
        val existing = mutableListOf(
            Purchase(name = "카드홀더", store = "신세계면세점", voucherNo = "D1", priceUsd = 90.0,
                purchaseDate = "2026-12-01", pickupDate = "2026-12-01", status = "인도완료", person = "박현주")
        )
        assertFalse(ImportParser.sanitizeStored(existing, today))
        assertEquals("2026-12-01", existing[0].pickupDate)
    }
}
