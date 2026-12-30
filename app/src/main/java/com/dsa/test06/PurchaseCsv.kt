package com.dsa.test06

import java.time.LocalDate
import java.util.Locale

/**
 * v1.42: 면세품 구매 내역을 표(스프레드시트)로 내보내기 위한 CSV 문구.
 *
 * - UTF-8 BOM을 붙여 엑셀에서 한글이 깨지지 않게 한다.
 * - 쉼표·따옴표·줄바꿈이 든 칸은 RFC 4180대로 큰따옴표로 감싸고 " 는 "" 로 바꾼다.
 * - Android 클래스에 의존하지 않아 JVM 단위 테스트로 검증한다.
 */
object PurchaseCsv {

    /** 첫 줄 머리글. */
    val HEADER = listOf(
        "사람", "면세점", "수령구분", "상태", "상품명", "브랜드", "옵션", "수량",
        "USD", "원화", "출국일", "편명", "터미널", "수령장소", "교환권", "주문번호", "구매일", "메모"
    )

    /** CSV 한 칸 이스케이프. */
    fun escape(value: String?): String {
        val s = value ?: ""
        val needsQuote = s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuote) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    /** 금액 칸: 0이면 빈 칸, 정수면 소수점 없이, 아니면 소수 둘째 자리. */
    fun money(v: Double): String = when {
        v <= 0.0 -> ""
        v == v.toLong().toDouble() -> v.toLong().toString()
        else -> String.format(Locale.US, "%.2f", v)
    }

    /** 한 건을 머리글 순서의 칸 목록으로. */
    fun row(p: Purchase): List<String> = listOf(
        p.person, p.store, p.channel, p.status, p.name, p.brand, p.option, p.quantity.toString(),
        money(p.priceUsd), if (p.priceKrw > 0) money(p.priceKrw) else "",
        p.pickupDate, p.flightNo, p.terminal, p.location, p.voucherNo, p.orderNo, p.purchaseDate, p.memo
    ).map { escape(it) }

    /** 내보내기 순서: 출국일 → 사람 → 면세점 → 상품명(대소문자 무시). 날짜 없는 건은 맨 뒤. */
    fun sortedForExport(items: List<Purchase>): List<Purchase> =
        items.sortedWith(
            compareBy<Purchase>(
                { it.pickupDate.isBlank() },
                { it.pickupDate.trim() },
                { it.person.lowercase() },
                { it.store.lowercase() },
                { it.name.lowercase() }
            )
        )

    /** 전체 CSV 문구(UTF-8 BOM 포함, CRLF 줄바꿈). */
    fun build(items: List<Purchase>): String {
        val sb = StringBuilder("\uFEFF")
        sb.append(HEADER.joinToString(",") { escape(it) }).append("\r\n")
        for (p in sortedForExport(items)) sb.append(row(p).joinToString(",")).append("\r\n")
        return sb.toString()
    }

    /** 저장 대화상자에 제안할 파일 이름: "HJ면세품_2026-12-31.csv". */
    fun fileName(today: LocalDate = LocalDate.now()): String = "HJ면세품_$today.csv"
}
