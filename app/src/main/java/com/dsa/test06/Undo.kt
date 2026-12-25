package com.dsa.test06

/**
 * v1.36: 수령완료/미수령 토글·삭제를 스낵바 '되돌리기'로 되돌리기 위한 순수 도우미.
 * Android 의존 없음 — 단위 테스트 대상.
 */
object Undo {
    /** 상태 토글 직전 값. */
    data class StatusSnapshot(val status: String, val manualStatus: Boolean)

    /** 목록에서 떼어낸 항목과 원래 위치. */
    data class RemovedItem(val purchase: Purchase, val index: Int)

    fun snapshot(p: Purchase): StatusSnapshot = StatusSnapshot(p.status, p.manualStatus)

    fun restore(p: Purchase, s: StatusSnapshot) {
        p.status = s.status
        p.manualStatus = s.manualStatus
    }

    /** 목록에서 항목 하나를 떼어내고 원래 위치를 기억한다. 목록에 없으면 null. */
    fun remove(list: MutableList<Purchase>, p: Purchase): RemovedItem? {
        var idx = list.indexOfFirst { it === p }
        if (idx < 0) idx = list.indexOf(p)
        if (idx < 0) return null
        list.removeAt(idx)
        return RemovedItem(p, idx)
    }

    /** 떼어낸 항목을 원래 위치(범위를 벗어나면 끝)에 되돌려 놓는다. 이미 있으면 아무 것도 안 한다. */
    fun reinsert(list: MutableList<Purchase>, removed: RemovedItem) {
        if (list.any { it === removed.purchase }) return
        list.add(removed.index.coerceIn(0, list.size), removed.purchase)
    }
}
