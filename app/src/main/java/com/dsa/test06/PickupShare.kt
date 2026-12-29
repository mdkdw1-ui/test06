package com.dsa.test06

import java.time.LocalDate

/**
 * v1.41: 챙길(미수령) 면세품을 공유·복사용 체크리스트 문구로 만든다.
 *
 * 공항에서 카카오톡·메모 등에 붙여넣어 사람별·출국일별로 하나씩 확인할 수 있게 하는 용도다.
 * 수기·영수증으로 입력된 데이터만 사용하며 외부 통신·면세점 연동은 하지 않는다.
 */
object PickupShare {
    /**
     * @param purchases 전체 구매 목록(미수령만 골라 쓴다)
     * @param person "전체" 또는 특정 사람 이름
     * @param today D-day 계산 기준일
     * @param includePrice 금액(USD) 표시 여부
     * @return 미수령이 없으면 ""
     */
    fun checklist(
        purchases: List<Purchase>,
        person: String = "전체",
        today: LocalDate = LocalDate.now(),
        includePrice: Boolean = true
    ): String {
        val whoAll = person.isBlank() || person == "전체"
        val scoped = purchases
            .filter { PurchaseStats.bucketOf(it) == PurchaseStats.BUCKET_PENDING }
            .filter { whoAll || it.person == person }
        if (scoped.isEmpty()) return ""

        val sb = StringBuilder()
        sb.append("🧳 HJ 면세품 수령 체크리스트")
        if (!whoAll) sb.append(" · ").append(person)
        sb.append("\n")

        for (g in PurchaseStats.departureGroups(scoped)) {
            sb.append("\n▸ ")
            if (g.date.isBlank()) {
                sb.append("출국일 미정")
            } else {
                sb.append(PurchaseStats.shortDate(g.date))
                if (g.flight.isNotBlank()) sb.append(" ").append(g.flight)
                PurchaseStats.daysUntil(g.date, today)?.let { d ->
                    sb.append(" (").append(PurchaseStats.ddayLabel(d)).append(")")
                }
            }
            sb.append(" · ").append(g.count).append("건")
            if (includePrice && g.totalUsd > 0) sb.append(" · ").append(PurchaseStats.formatUsd(g.totalUsd))
            sb.append("\n")
            for (p in g.items) {
                sb.append("  ☐ ")
                if (whoAll && p.person.isNotBlank()) sb.append(p.person.trim()).append(" · ")
                if (p.store.isNotBlank()) sb.append(p.store.trim()).append(" · ")
                sb.append(p.name.ifBlank { "(상품명 없음)" })
                if (p.quantity > 1) sb.append(" ×").append(p.quantity)
                if (p.voucherNo.isNotBlank()) sb.append(" · 교환권 ").append(p.voucherNo.trim())
                if (p.terminal.isNotBlank()) sb.append(" · ").append(p.terminal.trim())
                if (includePrice && p.priceUsd > 0) sb.append(" · ").append(PurchaseStats.formatUsd(p.priceUsd))
                sb.append("\n")
            }
        }

        val totalUsd = PurchaseStats.sumUsd(scoped)
        sb.append("\n총 ").append(scoped.size).append("건")
        if (includePrice && totalUsd > 0) sb.append(" · ").append(PurchaseStats.formatUsd(totalUsd))
        return sb.toString().trimEnd()
    }

    /** 공유 시트 제목. */
    fun shareTitle(person: String = "전체"): String =
        if (person.isBlank() || person == "전체") "HJ 면세품 수령 체크리스트"
        else "$person 님 면세품 수령 체크리스트"
}
