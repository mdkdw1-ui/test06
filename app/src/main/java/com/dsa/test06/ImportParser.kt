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
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.length < 3) continue
            val m = priceRe.find(line) ?: continue
            val price = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: continue
            if (price <= 0) continue
            var name = line.replace(priceRe, "").replace(Regex("[|*·]"), " ")
                .replace(Regex("\\s+"), " ").trim(' ', '-', ':')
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
