package com.dsa.test06

import java.time.LocalDate

/**
 * v1.36: 백업 내보내기/가져오기 UX 개선용 순수 로직.
 *  - 가져오기에서 '기존에 합치기'를 기본으로 제공하고, '덮어쓰기'는 화면에서 한 번 더 확인받는다.
 *  - 백업 파일 이름에 날짜를 넣어 여러 파일이 헷갈리지 않게 한다.
 * Android 의존 없음 — 단위 테스트 대상.
 */
object BackupMerge {
    data class Result(
        val items: List<Purchase>,
        val added: Int,
        val updated: Int,
        val skipped: Int
    )

    /** 예: HJ면세품백업-2026-12-26.json */
    fun exportFileName(today: LocalDate = LocalDate.now()): String =
        "HJ면세품백업-" + today.toString() + ".json"

    /** 중복 판정용 키(교환권/주문번호 + 사람 + 면세점). 신세계 등에서 쓰던 기준과 같다. */
    fun identityKey(p: Purchase): String? = when {
        p.voucherNo.isNotBlank() -> "V|" + p.person + "|" + p.store + "|" + p.voucherNo
        p.orderNo.isNotBlank() -> "O|" + p.person + "|" + p.store + "|" + p.orderNo
        else -> null
    }

    /**
     * 기존 목록에 백업 항목을 합친다.
     *  - 같은 id → 백업 내용으로 갱신(updated)
     *  - 다른 id지만 같은 교환권/주문번호(사람·면세점 포함) → 자동수집 항목이면 갱신, 수기 항목이면
     *    이름·금액까지 같을 때만 중복으로 건너뛰고 다르면 같은 주문의 다른 상품으로 보고 추가한다.
     *  - 그 밖에는 새로 추가(added)
     */
    fun merge(existing: List<Purchase>, incoming: List<Purchase>): Result {
        val out = existing.toMutableList()
        var added = 0
        var updated = 0
        var skipped = 0
        for (inc in incoming) {
            val byId = if (inc.id.isNotBlank()) out.indexOfFirst { it.id == inc.id } else -1
            if (byId >= 0) {
                out[byId] = inc
                updated++
                continue
            }
            val key = identityKey(inc)
            val byKey = if (key != null) out.indexOfFirst { identityKey(it) == key } else -1
            if (byKey >= 0) {
                val cur = out[byKey]
                if (cur.manualStatus || inc.manualStatus) {
                    val same = cur.name.trim().equals(inc.name.trim(), ignoreCase = true) &&
                        cur.priceUsd == inc.priceUsd && cur.priceKrw == inc.priceKrw
                    if (same) skipped++ else { out.add(inc); added++ }
                } else {
                    out[byKey] = inc
                    updated++
                }
                continue
            }
            out.add(inc)
            added++
        }
        return Result(out, added, updated, skipped)
    }
}
