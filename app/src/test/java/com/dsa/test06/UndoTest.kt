package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.36: 수령완료 토글·삭제 되돌리기(Undo) 테스트. */
class UndoTest {

    @Test
    fun statusToggleSnapshotRestoresStatusAndManualFlag() {
        val p = Purchase(name = "립밤", status = "주문완료", manualStatus = false)
        val snap = Undo.snapshot(p)
        // 토글: 수령완료로 표시
        p.status = "수령완료"
        p.manualStatus = true
        assertEquals(PurchaseStats.BUCKET_RECEIVED, PurchaseStats.bucketOf(p))
        // 되돌리기
        Undo.restore(p, snap)
        assertEquals("주문완료", p.status)
        assertFalse(p.manualStatus)
        assertEquals(PurchaseStats.BUCKET_PENDING, PurchaseStats.bucketOf(p))
    }

    @Test
    fun cancelUndoRestoresCanceledItem() {
        val p = Purchase(name = "크림", status = "취소완료", manualStatus = true)
        val snap = Undo.snapshot(p)
        p.status = "주문완료"
        p.manualStatus = true
        assertEquals(PurchaseStats.BUCKET_PENDING, PurchaseStats.bucketOf(p))
        Undo.restore(p, snap)
        assertEquals("취소완료", p.status)
        assertTrue(p.manualStatus)
        assertEquals(PurchaseStats.BUCKET_CANCELED, PurchaseStats.bucketOf(p))
    }

    @Test
    fun removedItemReinsertsAtItsOriginalIndex() {
        val a = Purchase(id = "a", name = "A")
        val b = Purchase(id = "b", name = "B")
        val c = Purchase(id = "c", name = "C")
        val list = mutableListOf(a, b, c)
        val removed = Undo.remove(list, b)!!
        assertEquals(1, removed.index)
        assertEquals(listOf("a", "c"), list.map { it.id })
        Undo.reinsert(list, removed)
        assertEquals(listOf("a", "b", "c"), list.map { it.id })
    }

    @Test
    fun removeMissingReturnsNullAndReinsertIsIdempotent() {
        val a = Purchase(id = "a", name = "A")
        val list = mutableListOf(a)
        assertNull(Undo.remove(list, Purchase(id = "x", name = "X")))
        val removed = Undo.remove(list, a)!!
        Undo.reinsert(list, removed)
        Undo.reinsert(list, removed) // 두 번 눌러도 복제되지 않는다
        assertEquals(1, list.size)
        assertTrue(list[0] === a)
    }

    @Test
    fun reinsertClampsIndexWhenListShrank() {
        val a = Purchase(id = "a", name = "A")
        val b = Purchase(id = "b", name = "B")
        val removed = Undo.RemovedItem(b, 5)
        val list = mutableListOf(a)
        Undo.reinsert(list, removed)
        assertEquals(listOf("a", "b"), list.map { it.id })
    }
}
