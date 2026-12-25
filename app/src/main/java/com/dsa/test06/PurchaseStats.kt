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

    /** 면세점별 미수령 건수(화면 표시용 짧은 이름 + 건수). */
    data class StoreCount(val name: String, val count: Int) {
        fun text(): String = name + " " + count
    }

    /**
     * 미수령 건을 면세점별로 센다.
     * - 순서는 storeFilters(현대·신세계·롯데·신라아이파크·신라)
     * - 0건인 면세점은 생략한다
     * - 면세점 이름이 없거나 목록에 없는 건은 맨 뒤 '기타'로 묶는다
     */
    fun pendingStoreCounts(pending: List<Purchase>): List<StoreCount> {
        val counts = LinkedHashMap<String, Int>()
        storeFilters.forEach { counts[it] = 0 }
        var other = 0
        pending.forEach { p ->
            val key = storeKeyOf(p.store)
            if (counts.containsKey(key)) counts[key] = counts[key]!! + 1 else other++
        }
        val out = counts.filterValues { it > 0 }.map { StoreCount(it.key, it.value) }.toMutableList()
        if (other > 0) out.add(StoreCount("기타", other))
        return out
    }

    /** "신세계 3 · 롯데 1 · 신라 2" 형태의 면세점별 미수령 개수 문구. 미수령이 없으면 "". */
    fun storeBreakdownText(pending: List<Purchase>): String =
        pendingStoreCounts(pending).joinToString(" · ") { it.text() }

    /**
     * 호칭 '님'을 붙인다. 이미 '님'으로 끝나면 중복으로 붙이지 않는다("박현주님님" 방지).
     * '전체'와 빈 이름에는 붙이지 않는다.
     */
    fun honorific(name: String): String {
        val n = name.trim()
        if (n.isBlank() || n == "전체" || n.endsWith("님")) return n
        return n + "님"
    }

    /** 최상단 제목: "박현주님 챙길 면세품 3건" / "전체 챙길 면세품 3건" / "챙길 면세품 0건". */
    fun heroTitle(who: String, count: Int): String {
        val h = honorific(who)
        return (if (h.isBlank()) "" else h + " ") + "챙길 면세품 " + count + "건"
    }

    /**
     * 목록에 보여줄 상태인지.
     * - 첫 화면 기본(history=false): 미수령만
     * - 지난 내역 보기(history=true): 수령완료·취소 등 미수령이 아닌 것만
     */
    fun matchesListMode(p: Purchase, history: Boolean): Boolean =
        if (history) bucketOf(p) != BUCKET_PENDING else bucketOf(p) == BUCKET_PENDING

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

    /** D-day 문구: 오늘 출국은 D-DAY, 미래는 D-N, 지난 날짜는 D+N. */
    fun ddayLabel(days: Long): String = when {
        days == 0L -> "D-DAY"
        days > 0L -> "D-" + days
        else -> "D+" + (-days)
    }

    /**
     * 사람별로 아직 받지 않은(미수령) 면세품 개수와 가장 가까운 출국 D-day.
     * - pendingCount: 미수령 건수(행 수)
     * - daysUntil: 그 사람의 가장 가까운 미래(오늘 포함) 출국일까지 남은 일수. 없으면 null
     * - unknownDateCount: 출국일이 비어 있거나 잘못된 미수령 건수
     * - pastCount: 출국일이 이미 지난 미수령 건수
     */
    data class PersonPending(
        val name: String,
        val pendingCount: Int,
        val nearestDate: String?,
        val nearestFlight: String?,
        val daysUntil: Long?,
        val undatedCount: Int,
        val pastCount: Int,
        /** 면세점별 미수령 건수(0건인 면세점은 제외). */
        val storeCounts: List<StoreCount> = emptyList()
    ) {
        /** 타일 면세점 줄: "신세계 2 · 롯데 1". 미수령이 없으면 "". */
        fun storeText(): String = storeCounts.joinToString(" · ") { it.text() }

        /** 타일 D-day 문구 */
        fun ddayText(): String = when {
            pendingCount <= 0 -> "챙길 없음"
            daysUntil != null -> ddayLabel(daysUntil)
            pastCount > 0 -> "출국 경과"
            else -> "출국일 미정"
        }

        /** 타일 색 구분: none(챙길 없음) / soon(D-3 이내) / future / past / undated */
        fun ddayTone(): String = when {
            pendingCount <= 0 -> "none"
            daysUntil != null && daysUntil <= 3L -> "soon"
            daysUntil != null -> "future"
            pastCount > 0 -> "past"
            else -> "undated"
        }
    }

    /**
     * 사람별 미수령 요약. profiles 순서대로 만들고, 프로필에 없지만 구매에 남아 있는 사람도 뒤에 붙인다.
     * 다른 사람의 구매가 섞이지 않도록 person 필드로만 나눈다.
     */
    fun personPendingSummaries(
        profiles: List<String>,
        purchases: List<Purchase>,
        today: LocalDate = LocalDate.now()
    ): List<PersonPending> {
        val pending = purchases.filter { bucketOf(it) == BUCKET_PENDING }
        val names = LinkedHashSet<String>()
        profiles.filter { it.isNotBlank() }.forEach { names.add(it) }
        pending.forEach { p -> if (p.person.isNotBlank()) names.add(p.person) }
        return names.map { name ->
            val items = pending.filter { it.person == name }
            val near = nearestDeparture(items, today)
            val flight = if (near != null) {
                items.firstOrNull { it.pickupDate.trim() == near.first }?.flightNo?.trim()?.takeIf { it.isNotBlank() }
            } else null
            var undated = 0
            var past = 0
            items.forEach { p ->
                val d = daysUntil(p.pickupDate, today)
                if (d == null) undated++ else if (d < 0L) past++
            }
            PersonPending(
                name = name,
                pendingCount = items.size,
                nearestDate = near?.first,
                nearestFlight = flight,
                daysUntil = near?.second,
                undatedCount = undated,
                pastCount = past,
                storeCounts = pendingStoreCounts(items)
            )
        }
    }

    fun formatUsd(usd: Double): String = "$" + String.format(Locale.US, "%,.2f", usd)
    fun formatKrw(krw: Double): String = "₩" + String.format(Locale.KOREA, "%,d", krw.toLong())

    // ===================== v1.36: 정렬 · 출국일 빠른 필터 =====================

    const val SORT_PICKUP = 0
    const val SORT_PURCHASE = 1
    const val SORT_PRICE = 2
    const val SORT_RECENT = 3

    /**
     * 목록 정렬.
     *  - SORT_PICKUP(0): 가까운 출국일(오늘→미래→지난→미정), 같은 날은 편명
     *  - SORT_PURCHASE(1): 구매일 최근 순
     *  - SORT_PRICE(2): 금액(USD) 높은 순
     *  - SORT_RECENT(3): 최근에 등록한 항목부터(리스트 뒤쪽부터)
     */
    fun sortForMode(
        list: List<Purchase>, mode: Int, today: LocalDate = LocalDate.now()
    ): List<Purchase> {
        val todayIso = today.toString()
        return when (mode) {
            SORT_PURCHASE -> list.sortedByDescending { it.purchaseDate }
            SORT_PRICE -> list.sortedByDescending { it.priceUsd }
            SORT_RECENT -> list.asReversed()
            else -> list.sortedWith(compareBy(
                { p ->
                    when {
                        p.pickupDate.isBlank() -> 3
                        p.pickupDate == todayIso -> 0
                        p.pickupDate > todayIso -> 1
                        else -> 2
                    }
                },
                { it.pickupDate }, { it.flightNo }
            ))
        }
    }

    /** 출국일·편명 빠른 필터 칩 하나. */
    data class DepartureFilterOption(
        val key: String,
        val date: String,
        val flight: String,
        val count: Int,
        val daysUntil: Long?
    ) {
        /** 예: "02/15 MU268 · 3건 · D-12" */
        fun label(): String = buildString {
            append(shortDate(date))
            if (flight.isNotBlank()) append(" ").append(flight)
            append(" · ").append(count).append("건")
            if (daysUntil != null) append(" · ").append(ddayLabel(daysUntil))
        }
    }

    /**
     * 미수령 건을 (출국일, 편명)별 빠른 필터 칩 후보로 만든다.
     *  - 아직 안 지난 출국을 가까운 순으로 먼저, 지난 출국은 최근 순으로 뒤에 붙인다
     *  - 출국일이 비었거나 잘못된 건은 칩을 만들지 않는다(0건이면 화면에서 숨김)
     */
    fun departureFilterOptions(
        pending: List<Purchase>, today: LocalDate = LocalDate.now(), limit: Int = 6
    ): List<DepartureFilterOption> {
        val valid = pending.filter { isValidDate(it.pickupDate) }
        val groups = valid.groupBy { departureKey(it) }.map { (key, items) ->
            val p0 = items[0]
            DepartureFilterOption(
                key = key,
                date = p0.pickupDate.trim(),
                flight = p0.flightNo.trim(),
                count = items.size,
                daysUntil = daysUntil(p0.pickupDate, today)
            )
        }
        val future = groups.filter { (it.daysUntil ?: -1L) >= 0L }
            .sortedWith(compareBy({ it.daysUntil }, { it.date }, { it.flight }))
        val past = groups.filter { (it.daysUntil ?: -1L) < 0L }
            .sortedWith(compareByDescending<DepartureFilterOption> { it.date }.thenBy { it.flight })
        return (future + past).take(limit)
    }
}
