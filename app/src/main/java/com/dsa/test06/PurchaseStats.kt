package com.dsa.test06

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * 메인 화면 요약 계산(면세한도·상태 분류·면세점 필터·출국일별 그룹).
 * Android 클래스에 의존하지 않아 JVM 단위 테스트로 그대로 검증한다.
 */
object PurchaseStats {
    /** 입국 시 면세 한도(USD). */
    const val LIMIT_USD = 800.0
    /** 한도의 80% 이상이면 '주의'. */
    const val WARN_RATIO = 0.8

    const val BUCKET_PENDING = "pending"     // 미수령
    const val BUCKET_RECEIVED = "received"   // 구매/수령 완료
    const val BUCKET_CANCELED = "canceled"   // 취소 등

    /** 면세점 필터 칩 순서 (5대 면세점). */
    val storeFilters = listOf("현대", "신세계", "롯데", "신라아이파크", "신라")

    /** 미수령 / 수령완료 / 취소 등 3분류. */
    fun bucketOf(p: Purchase): String = when {
        // 결제실패는 취소와 색을 다르지만 '챙길 주문'은 아니므로 취소 등으로 묶는다
        p.isCanceled() || p.status.replace(" ", "").contains("결제실패") -> BUCKET_CANCELED
        p.isReceived() -> BUCKET_RECEIVED
        else -> BUCKET_PENDING
    }

    fun bucketLabel(bucket: String): String = when (bucket) {
        BUCKET_RECEIVED -> "구매/수령"
        BUCKET_CANCELED -> "취소 등"
        BUCKET_PENDING -> "미수령"
        else -> "전체"
    }

    /** 저장된 면세점 이름에서 필터 키를 뽑는다. (예: "신라아이파크면세점" → "신라아이파크") */
    fun storeKeyOf(store: String): String {
        val s = store.replace(" ", "")
        return when {
            s.isBlank() -> ""
            s.contains("현대") -> "현대"
            s.contains("신세계") -> "신세계"
            s.contains("롯데") -> "롯데"
            s.contains("아이파크") -> "신라아이파크"
            s.contains("신라") -> "신라"
            else -> ""
        }
    }

    fun storeLabel(key: String): String = when (key) {
        "현대" -> "현대면세점"
        "신세계" -> "신세계면세점"
        "롯데" -> "롯데면세점"
        "신라아이파크" -> "신라아이파크"
        "신라" -> "신라면세점"
        else -> "기타"
    }

    fun krwOf(p: Purchase, rate: Double): Double = if (p.priceKrw > 0) p.priceKrw else p.priceUsd * rate
    fun sumUsd(items: List<Purchase>): Double = items.sumOf { it.priceUsd }
    fun sumKrw(items: List<Purchase>, rate: Double): Double = items.sumOf { krwOf(it, rate) }

    /** 면세한도 대비 퍼센트(반올림). $6 / $800 → 1%. */
    fun limitPercent(usd: Double): Int =
        if (usd <= 0) 0 else Math.round(usd / LIMIT_USD * 100.0).toInt()

    /** 한도 상태 키: past(출국 경과) / over(한도 초과) / warn(주의 ≥80%) / ok(여유). */
    fun limitKey(usd: Double, daysUntil: Long?): String = when {
        daysUntil != null && daysUntil < 0L -> "past"
        usd > LIMIT_USD -> "over"
        usd >= LIMIT_USD * WARN_RATIO -> "warn"
        else -> "ok"
    }

    fun limitLabel(usd: Double, daysUntil: Long?): String = when (limitKey(usd, daysUntil)) {
        "past" -> "출국 경과"
        "over" -> "한도 초과"
        "warn" -> "주의"
        else -> "여유"
    }

    fun remainingUsd(usd: Double): Double = LIMIT_USD - usd

    fun daysUntil(date: String, today: LocalDate = LocalDate.now()): Long? = try {
        if (date.isBlank()) null else ChronoUnit.DAYS.between(today, LocalDate.parse(date.trim()))
    } catch (e: Exception) { null }

    fun isValidDate(date: String): Boolean = try {
        if (date.isBlank()) false else { LocalDate.parse(date.trim()); true }
    } catch (e: Exception) { false }

    /** "2027-02-15" → "02/15". 비어 있으면 "미정". */
    fun shortDate(date: String): String = try {
        val d = LocalDate.parse(date.trim())
        String.format(Locale.US, "%02d/%02d", d.monthValue, d.dayOfMonth)
    } catch (e: Exception) { "미정" }

    /** 출국일 + 편명 그룹 키. */
    fun departureKey(p: Purchase): String = p.pickupDate.trim() + "|" + p.flightNo.trim()

    data class DepartureGroup(
        val key: String,
        val date: String,
        val flight: String,
        val items: List<Purchase>
    ) {
        val totalUsd: Double get() = items.sumOf { it.priceUsd }
        val count: Int get() = items.size
    }

    /** 미수령 건을 (출국일, 편명)별로 묶는다. 출국일 미정은 맨 뒤. */
    fun departureGroups(pending: List<Purchase>): List<DepartureGroup> =
        pending.groupBy { departureKey(it) }
            .map { (k, v) ->
                DepartureGroup(k, v[0].pickupDate.trim(), v[0].flightNo.trim(), v)
            }
            .sortedWith(compareBy({ it.date.isBlank() }, { it.date }, { it.flight }))

    /** 가장 가까운 미래(오늘 포함) 출국일과 남은 일수. 지난 출국만 있으면 null. */
    fun nearestDeparture(
        pending: List<Purchase>, today: LocalDate = LocalDate.now()
    ): Pair<String, Long>? =
        pending.mapNotNull { p ->
            val d = daysUntil(p.pickupDate, today) ?: return@mapNotNull null
            if (d < 0L) null else p.pickupDate.trim() to d
        }.minByOrNull { it.second }

    fun formatUsd(usd: Double): String = "$" + String.format(Locale.US, "%,.2f", usd)
    fun formatKrw(krw: Double): String = "₩" + String.format(Locale.KOREA, "%,d", krw.toLong())
}
