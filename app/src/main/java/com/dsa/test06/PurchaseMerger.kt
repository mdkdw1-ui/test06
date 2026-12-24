package com.dsa.test06

import java.time.LocalDate

/**
 * 동기화 결과를 저장된 목록에 병합한다. (Android 의존 없음 — 단위 테스트 대상)
 *
 * 핵심 규칙:
 *  - 예전 버전이 버튼 문구("전자영수증 / 교환권 보기" 등)를 상품명으로 저장해 둔 항목은
 *    같은 교환권/주문번호로 매칭해 진짜 상품명(strong.name)으로 무조건 교체한다.
 *  - 구매일과 같은 값으로 잘못 들어간 출국일은, 새로 읽은 출국일이 구매일과 다른 유효한 날짜면
 *    무조건 교체한다.
 *  - 유효 주문(상품명·가격·교환권 중 2개 이상)만 반영한다.
 */
object PurchaseMerger {
    data class Result(val added: Int, val updated: Int)

    fun merge(
        existing: MutableList<Purchase>,
        personName: String,
        store: String,
        items: List<Purchase>,
        today: LocalDate = LocalDate.now()
    ): Result {
        var added = 0
        var updated = 0
        val todayIso = today.toString()

        for (raw in items) {
            if (ImportParser.isJunkItem(raw)) continue
            if (!ImportParser.isValidOrder(raw)) continue
            if (raw.store.isBlank()) raw.store = store
            val it = raw
            val incomingNameOk = it.name.isNotBlank() && !ImportParser.isUiTextName(it.name)

            fun sameOrder(e: Purchase): Boolean =
                (e.voucherNo.isNotBlank() && e.voucherNo == it.voucherNo) ||
                    (e.orderNo.isNotBlank() && e.orderNo == it.orderNo)

            fun exact(e: Purchase): Boolean =
                e.person == personName && e.store == it.store &&
                    ((e.orderNo.isNotBlank() && e.orderNo == it.orderNo && e.name == it.name) ||
                        (e.voucherNo.isNotBlank() && e.voucherNo == it.voucherNo && e.name == it.name) ||
                        (e.name == it.name && e.priceUsd == it.priceUsd && it.name.isNotBlank() &&
                            (e.orderNo.isBlank() || it.orderNo.isBlank() || e.orderNo == it.orderNo) &&
                            (e.voucherNo.isBlank() || it.voucherNo.isBlank() || e.voucherNo == it.voucherNo)))

            // 같은 주문인데 기존 제목이 비었거나 UI 문구로 잘못 저장된 경우 → 진짜 이름으로 고치기 위해 묶는다
            fun repairMatch(e: Purchase): Boolean =
                e.store == it.store && sameOrder(e) && incomingNameOk &&
                    (e.name.isBlank() || ImportParser.isUiTextName(e.name))

            var match = existing.firstOrNull { exact(it) } ?: existing.firstOrNull { repairMatch(it) }
            if (match == null) {
                // 같은 주문번호/교환권이 다른 사람으로 저장돼 있으면 이 계정 주인으로 옮긴다
                match = existing.firstOrNull { e ->
                    e.store == it.store && e.name == it.name &&
                        ((e.orderNo.isNotBlank() && e.orderNo == it.orderNo) ||
                            (e.voucherNo.isNotBlank() && e.voucherNo == it.voucherNo))
                }
                if (match != null && it.person.isNotBlank() && match.person != personName) {
                    match.person = personName; updated++
                }
            }
            if (match == null) {
                if (it.isReceived()) continue
                it.person = personName
                existing.add(it); added++
                continue
            }

            var changed = false
            fun upd(old: String, new: String): String =
                if (new.isNotBlank() && new != old) { changed = true; new } else old

            // 제목: 비었거나 UI 문구면 진짜 상품명으로 무조건 교체. 사용자가 직접 고친 제목은 유지.
            if (incomingNameOk && match.name != it.name &&
                (match.name.isBlank() || ImportParser.isUiTextName(match.name))) {
                match.name = it.name; changed = true
            }
            match.brand = upd(match.brand, it.brand)
            match.option = upd(match.option, it.option)
            match.channel = upd(match.channel, it.channel)
            match.orderNo = upd(match.orderNo, it.orderNo)
            match.voucherNo = upd(match.voucherNo, it.voucherNo)
            match.location = upd(match.location, it.location)
            match.imageUrl = upd(match.imageUrl, it.imageUrl)
            match.status = upd(match.status, it.status)
            match.flightNo = upd(match.flightNo, it.flightNo)
            match.departureTime = upd(match.departureTime, it.departureTime)
            match.purchaseDate = upd(match.purchaseDate, it.purchaseDate)

            // 출국일: 새 값이 유효하고 구매일과 다르면, 구매일과 같게 잘못 들어간 기존 값은 무조건 교체
            val newPick = it.pickupDate.trim()
            if (newPick.isNotBlank() && PurchaseStats.isValidDate(newPick)) {
                val wrongOld = match.pickupDate.isBlank() ||
                    !PurchaseStats.isValidDate(match.pickupDate) ||
                    match.pickupDate == match.purchaseDate ||
                    match.pickupDate == it.purchaseDate
                val realDeparture = newPick != it.purchaseDate
                if (newPick != match.pickupDate && (realDeparture || wrongOld)) {
                    // 기존 값이 미래의 유효한 출국일이고 새 값이 지난 날짜면 기존 값 유지
                    val keepOldFuture = !wrongOld && match.pickupDate > todayIso && newPick < todayIso
                    if (!keepOldFuture) { match.pickupDate = newPick; changed = true }
                }
            } else if (match.isPendingPickup() && match.pickupDate.isNotBlank() &&
                match.pickupDate == match.purchaseDate &&
                PurchaseStats.isValidDate(match.pickupDate) && match.pickupDate < todayIso) {
                // 구매일과 같은 지난 날짜(잘못 들어간 값)는 비워서 '출국 지남' 오표시를 막는다
                match.pickupDate = ""; changed = true
            }

            if (it.priceUsd > 0 && match.priceUsd <= 0) { match.priceUsd = it.priceUsd; changed = true }
            if (it.priceKrw > 0 && match.priceKrw <= 0) { match.priceKrw = it.priceKrw; changed = true }
            if (it.listPriceUsd > 0 && it.listPriceUsd != match.listPriceUsd) {
                match.listPriceUsd = it.listPriceUsd; changed = true
            }

            if (changed) updated++
        }
        return Result(added, updated)
    }
}
