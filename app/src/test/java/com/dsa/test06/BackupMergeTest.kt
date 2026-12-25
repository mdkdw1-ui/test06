package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** v1.36: 백업 파일 이름·가져오기 합치기(BackupMerge) 테스트. */
class BackupMergeTest {

    @Test
    fun exportFileNameIncludesDate() {
        assertEquals("HJ면세품백업-2026-12-26.json", BackupMerge.exportFileName(LocalDate.of(2026, 12, 26)))
    }

    @Test
    fun mergeAddsNewItemsWithoutChangingExisting() {
        val old = Purchase(id = "1", name = "립밤", voucherNo = "V1", person = "박현주", store = "신세계면세점")
        val inc = Purchase(id = "2", name = "향수", voucherNo = "V2", person = "박현주", store = "신세계면세점")
        val res = BackupMerge.merge(listOf(old), listOf(inc))
        assertEquals(listOf("1", "2"), res.items.map { it.id })
        assertEquals(1, res.added)
        assertEquals(0, res.updated)
        assertEquals(0, res.skipped)
        assertSame(old, res.items[0])
    }

    @Test
    fun mergeUpdatesWhenIdMatches() {
        val old = Purchase(id = "same", name = "립밤", priceUsd = 10.0, status = "주문완료")
        val inc = Purchase(id = "same", name = "립밤", priceUsd = 12.0, status = "수령완료")
        val res = BackupMerge.merge(listOf(old), listOf(inc))
        assertEquals(1, res.items.size)
        assertEquals(12.0, res.items[0].priceUsd, 0.001)
        assertEquals("수령완료", res.items[0].status)
        assertEquals(0, res.added)
        assertEquals(1, res.updated)
    }

    @Test
    fun mergeSkipsDuplicateManualItemWithSameVoucherAndSameContent() {
        val old = Purchase(id = "a", name = "립밤", voucherNo = "V1", person = "박현주",
            store = "신세계면세점", manualStatus = true, priceUsd = 10.0)
        val dup = Purchase(id = "b", name = " 립밤 ", voucherNo = "V1", person = "박현주",
            store = "신세계면세점", manualStatus = true, priceUsd = 10.0)
        val res = BackupMerge.merge(listOf(old), listOf(dup))
        assertEquals(1, res.items.size)
        assertEquals(1, res.skipped)
        assertEquals(0, res.added)
        assertEquals(0, res.updated)
    }

    @Test
    fun mergeKeepsDifferentManualProductWithSameVoucherAsAnotherItem() {
        // 같은 주문에 서로 다른 상품을 수기로 넣은 경우는 중복이 아니다
        val old = Purchase(id = "a", name = "설화수 세럼", voucherNo = "V1", person = "박현주",
            store = "신세계면세점", manualStatus = true, priceUsd = 95.0)
        val other = Purchase(id = "b", name = "라네즈 마스크", voucherNo = "V1", person = "박현주",
            store = "신세계면세점", manualStatus = true, priceUsd = 24.0)
        val res = BackupMerge.merge(listOf(old), listOf(other))
        assertEquals(2, res.items.size)
        assertEquals(1, res.added)
    }

    @Test
    fun mergeUpdatesAutoCollectedItemWithSameOrderNoAndDifferentId() {
        val old = Purchase(id = "old-id", name = "구찌 벨트", orderNo = "ORD123456",
            person = "김동원", store = "롯데면세점", priceUsd = 45.0, manualStatus = false)
        val inc = Purchase(id = "new-id", name = "구찌 벨트", orderNo = "ORD123456",
            person = "김동원", store = "롯데면세점", priceUsd = 45.0, manualStatus = false, status = "수령완료")
        val res = BackupMerge.merge(listOf(old), listOf(inc))
        assertEquals(1, res.items.size)
        assertEquals("new-id", res.items[0].id)
        assertEquals("수령완료", res.items[0].status)
        assertEquals(1, res.updated)
        assertEquals(0, res.added)
    }

    @Test
    fun mergeOnEmptyExistingJustAddsEverything() {
        val incoming = listOf(
            Purchase(id = "1", name = "A"),
            Purchase(id = "2", name = "B")
        )
        val res = BackupMerge.merge(emptyList(), incoming)
        assertEquals(2, res.added)
        assertEquals(2, res.items.size)
        assertTrue(res.items.map { it.name } == listOf("A", "B"))
    }
}
