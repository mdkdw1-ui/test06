package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PurchaseTest {
    private fun p(status: String, pickup: String = "") = Purchase(name = "테스트", status = status, pickupDate = pickup)

    @Test
    fun activeStatusesAreNotReceived() {
        listOf("주문완료", "결제완료", "상품준비중", "상품준비", "인도준비", "배송중", "운송중",
            "인도장도착", "교환권발급", "수령대기", "수령예정", "인도대기", "인도예정", "주문접수",
            "미인도", "미수령", "수령 전", "").forEach {
            assertFalse("$it 는 수령 전이어야 함", p(it).isReceived())
        }
    }

    @Test
    fun receivedAndCanceledStatusesAreReceived() {
        listOf("수령완료", "인도완료", "교환완료", "출국완료", "결제취소", "환불완료",
            "취소완료", "주문취소", "구매취소", "반품완료", "배송완료").forEach {
            assertTrue("$it 는 수령·종료로 숨겨야 함", p(it).isReceived())
        }
        assertTrue(p("주문취소").isCanceled())
        assertTrue(p("환불완료").isCanceled())
        assertFalse(p("주문완료").isCanceled())
        assertTrue(p("주문완료").isPendingPickup())
        assertFalse(p("수령완료").isPendingPickup())
    }

    @Test
    fun shinsegaeNewStatusesAreClassified() {
        // 상품이동중·상품미인도·미인도반입은 아직 받지 않은 주의/진행 상태
        listOf("상품이동중", "상품미인도", "미인도반입").forEach {
            assertFalse("$it 는 수령 전이어야 함", p(it).isReceived())
            assertTrue("$it 는 챙길 주문이어야 함", p(it).isPendingPickup())
        }
        // 취소접수·취소처리중·결제실패는 더 이상 챙길 주문이 아니다
        listOf("취소접수", "취소처리중", "결제실패").forEach {
            assertTrue("$it 는 완료/종료로 숨겨야 함", p(it).isReceived())
            assertFalse("$it 는 수령 대기면 안 됨", p(it).isPendingPickup())
        }
        assertTrue(p("취소접수").isCanceled())
        assertTrue(p("취소처리중").isCanceled())
    }

    @Test
    fun daysUntilPickup() {
        val today = LocalDate.now()
        assertEquals(0L, p("주문완료", today.toString()).daysUntilPickup())
        assertEquals(3L, p("주문완료", today.plusDays(3).toString()).daysUntilPickup())
        assertEquals(-1L, p("주문완료", today.minusDays(1).toString()).daysUntilPickup())
        assertEquals(null, p("주문완료", "").daysUntilPickup())
        assertEquals(null, p("주문완료", "not-a-date").daysUntilPickup())
    }

    @Test
    fun detailLabelIncludesChannelVoucherAndStatus() {
        val item = Purchase(
            name = "마몽 미니백", brand = "구찌", channel = "오프라인", option = "블랙",
            priceUsd = 850.0, listPriceUsd = 980.0, voucherNo = "8801234567", status = "수령대기"
        )
        val label = item.detailLabel()
        assertTrue(label.contains("오프라인"))
        assertTrue(label.contains("구찌"))
        assertTrue(label.contains("교환권 8801234567"))
        assertTrue(label.contains("수령대기"))
        assertTrue(label.contains("정가"))
    }

    @Test
    fun trimNum() {
        assertEquals("1,234", Purchase.trimNum(1234.0))
        assertEquals("12.50", Purchase.trimNum(12.5))
    }

    @Test
    fun manualStatusAndProductUrlDefaultToOffAndEmpty() {
        val legacy = Purchase(name = "립밤", status = "수령완료")
        assertFalse(legacy.manualStatus)
        assertEquals("", legacy.productUrl)

        val item = Purchase(
            name = "알로에99%촉촉수딩젤2", voucherNo = "0526122216700002", status = "수령완료",
            manualStatus = true, productUrl = "https://www.ssgdfs.com/kr/product/123"
        )
        assertTrue(item.manualStatus)
        assertEquals("https://www.ssgdfs.com/kr/product/123", item.productUrl)
    }
}
