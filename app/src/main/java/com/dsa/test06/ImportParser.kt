package com.dsa.test06

import java.util.UUID

object ImportParser {
    private val stores = listOf("롯데면세점", "신라면세점", "신세계면세점", "현대면세점")
    private val storeKeys = listOf("롯데", "신라", "신세계", "현대")

    fun detectStore(text: String, hint: String = ""): String {
        if (hint.isNotBlank()) return hint
        for (i in stores.indices) if (text.contains(storeKeys[i])) return stores[i]
        return ""
    }

    fun parse(text: String, storeHint: String = ""): List<Purchase> {
        val store = detectStore(text, storeHint)
        val orderNo = Regex("(?:주문번호|주문\\s*No|ORDER\\s*NO)[:\\s]*([A-Za-z0-9-]{6,})", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1)
            ?: Regex("\\b([A-Z]{1,3}\\d{8,})\\b").find(text)?.groupValues?.get(1) ?: ""
        val date = Regex("(20\\d{2})[-./](\\d{1,2})[-./](\\d{1,2})").find(text)?.let {
            "%04d-%02d-%02d".format(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt())
        } ?: ""
        val flight = Regex("\\b([A-Z]{2}\\d{3,4})\\b").find(text)?.groupValues?.get(1) ?: ""

        val priceRe = Regex("(?:US\\$|USD|\\$)\\s*([0-9,]+(?:\\.[0-9]{1,2})?)", RegexOption.IGNORE_CASE)
        val items = mutableListOf<Purchase>()
        val seen = mutableSetOf<String>()
        val lines = text.lines().map { it.trim() }
        val skipWords = listOf(
            "주문번호", "주문일", "수령", "인도장", "인도", "출국", "항공편", "편명",
            "결제", "할인", "적립금", "쿠폰", "상태", "주문완료", "상품준비",
            "수량", "옵션", "브랜드", "교환권", "취소", "반품", "조회", "상세"
        )
        for ((idx, line) in lines.withIndex()) {
            if (line.length < 3) continue
            val m = priceRe.find(line) ?: continue
            val price = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: continue
            if (price <= 0) continue
            var name = line.replace(priceRe, "").replace(Regex("[|*·]"), " ")
                .replace(Regex("\\s+"), " ").trim(' ', '-', ':')
            // 주문내역 화면은 상품명과 가격이 다른 줄에 있는 경우가 많다.
            // 같은 줄에 쓸 만한 이름이 없으면 위쪽 줄에서 상품명을 찾는다.
            if (name.length < 2 || skipWords.any { name == it || name.startsWith(it) }) {
                name = ""
                var back = idx - 1
                var steps = 0
                while (back >= 0 && steps < 4) {
                    val cand = lines[back]
                    back--; steps++
                    if (cand.length < 2) continue
                    if (priceRe.containsMatchIn(cand)) continue
                    if (Regex("^20\\d{2}[-./]").containsMatchIn(cand)) continue
                    if (skipWords.any { cand.contains(it) }) continue
                    if (cand.all { it.isDigit() || it in ".,-:/ " }) continue
                    name = cand
                    break
                }
            }
            if (name.length < 2) continue
            if (listOf("합계", "총액", "총금액", "결제금액", "TOTAL", "소계").any { name.contains(it, true) }) continue
            val key = name.lowercase() + "|" + price
            if (!seen.add(key)) continue
            val qty = Regex("(?:x|×|수량\\s*)\\s*(\\d+)").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            items.add(Purchase(
                id = UUID.randomUUID().toString(), name = name, store = store,
                orderNo = orderNo, quantity = qty, priceUsd = price,
                pickupDate = date, flightNo = flight
            ))
            if (items.size >= 50) break
        }
        if (items.isEmpty()) {
            val total = priceRe.findAll(text).mapNotNull { it.groupValues[1].replace(",", "").toDoubleOrNull() }.maxOrNull()
            if (total != null && total > 0) {
                items.add(Purchase(
                    id = UUID.randomUUID().toString(),
                    name = if (store.isNotBlank()) store + " 구매" else "면세점 구매",
                    store = store, orderNo = orderNo, priceUsd = total,
                    pickupDate = date, flightNo = flight
                ))
            }
        }
        return items
    }
}
