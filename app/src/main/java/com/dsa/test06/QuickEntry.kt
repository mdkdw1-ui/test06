package com.dsa.test06

import android.content.Context
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

/**
 * v1.35: 100% 수기·영수증 입력용 초간편 입력 도우미 (Android 의존 없는 순수 로직).
 *
 *  - 면세점: 입력 대신 신세계·롯데·신라·현대·기타 칩 선택 (기타만 짧은 이름 직접 입력)
 *  - 수령 구분: 온라인·오프라인·입국장 칩
 *  - 출국일·시간·편명: 기존 DB에 저장된 조합을 가까운/최근 순 칩으로 원탭 자동 채움
 *  - 상품명만 입력하고 저장해도 등록 가능 (금액·교환권은 선택)
 *  - "저장 & 하나 더": 사람·면세점·구분·출국 정보는 유지, 상품명·교환권·금액만 비움
 *
 * 기존 Purchase 스키마(JSON 필드)는 전혀 바꾸지 않는다. 새 항목은 manualStatus=true로
 * 표시해 저장된 기록 정리(sanitizeStored)가 같은 교환권/주문번호라도 합치지 않게 한다.
 */
object QuickEntry {
    const val STORE_OTHER = "기타"
    /** 칩에 보여줄 짧은 면세점 이름 (순서 고정). */
    val storeChips = listOf("신세계", "롯데", "신라", "현대", STORE_OTHER)

    private val storeFullNames = mapOf(
        "신세계" to "신세계면세점",
        "롯데" to "롯데면세점",
        "신라" to "신라면세점",
        "현대" to "현대면세점"
    )

    /** 수령 구분 칩. */
    val channels = listOf("온라인", "오프라인", "입국장")
    const val DEFAULT_CHANNEL = "온라인"

    const val CURRENCY_USD = "USD"
    const val CURRENCY_KRW = "KRW"

    /** 칩 선택 + (기타일 때) 직접 입력 값을 저장할 면세점 이름으로. */
    fun resolveStore(chip: String, custom: String = ""): String {
        if (chip == STORE_OTHER) return custom.trim().ifBlank { STORE_OTHER }
        return storeFullNames[chip] ?: ""
    }

    /** 저장된 면세점 문자열 → 선택할 칩. 비어 있으면 ""(선택 없음), 신라아이파크 등은 기타(직접 입력 유지). */
    fun storeChipFor(store: String): String {
        val s = store.replace(" ", "")
        if (s.isBlank()) return ""
        return when {
            s.contains("아이파크") -> STORE_OTHER
            s.contains("신세계") -> "신세계"
            s.contains("롯데") -> "롯데"
            s.contains("현대") -> "현대"
            s.contains("신라") -> "신라"
            else -> STORE_OTHER
        }
    }

    /** 저장된 구분 문자열 → 선택할 칩. 온라인·오프라인·입국장이 아니면 ""(기존 값 유지). */
    fun channelChipFor(channel: String): String {
        val c = channel.trim()
        return if (c in channels) c else ""
    }

    /** 출국일·시간·편명 조합 한 줄. 빈 값은 생략한다. */
    data class Departure(val date: String, val time: String, val flight: String) {
        fun label(): String = listOf(date, time, flight)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString(" · ")
    }

    /**
     * 기존 DB에 저장된 (출국일, 시간, 편명) 조합 칩 목록.
     * 오늘 이후(포함)는 가까운 날짜순, 지난 날짜는 최근 순으로 뒤에 붙인다. 중복 조합은 하나만.
     */
    fun departureSuggestions(
        purchases: List<Purchase>,
        today: LocalDate = LocalDate.now(),
        limit: Int = 8
    ): List<Departure> {
        val todayIso = today.toString()
        val seen = LinkedHashMap<String, Departure>()
        for (p in purchases) {
            val date = p.pickupDate.trim()
            if (!PurchaseStats.isValidDate(date)) continue
            val d = Departure(date, p.departureTime.trim(), p.flightNo.trim())
            val key = d.date + "|" + d.time + "|" + d.flight
            if (!seen.containsKey(key)) seen[key] = d
        }
        val future = seen.values.filter { it.date >= todayIso }
            .sortedWith(compareBy({ it.date }, { it.time.ifBlank { "99:99" } }, { it.flight }))
        val past = seen.values.filter { it.date < todayIso }
            .sortedWith(compareByDescending<Departure> { it.date }.thenBy { it.time }.thenBy { it.flight })
        return (future + past).take(limit)
    }

    /** 수량 스텝퍼: 1 아래로 내려가지 않는다. */
    fun qtyStep(current: Int, delta: Int): Int = (current + delta).coerceAtLeast(1)

    // ===================== v1.36: 품목 자동완성 · 최근 입력 =====================

    private fun normName(s: String): String = s.replace(Regex("\\s+"), " ").trim()

    /**
     * 상품명 입력칸 자동완성 제안.
     *  - 기존에 기록한 상품명 중 최근 입력 순(목록 뒤쪽부터)으로 검색어를 포함하는 것만 최대 limit개
     *  - 검색어가 비어 있으면 최근 입력한 품목 이름을 그대로 보여준다
     *  - 검색어와 이름이 완전히 같으면 제안에서 뺀다(이미 다 입력했으므로)
     *  - UI 문구·요약 placeholder·빈 이름은 제안하지 않는다
     */
    fun itemSuggestions(purchases: List<Purchase>, query: String, limit: Int = 6): List<String> {
        val q = normName(query).lowercase()
        val out = LinkedHashMap<String, String>()
        for (p in purchases.asReversed()) {
            val n = normName(p.name)
            if (n.isBlank() || ImportParser.isUiTextName(n) || ImportParser.isPlaceholderName(n)) continue
            val low = n.lowercase()
            if (q.isNotEmpty() && !low.contains(q)) continue
            if (q.isNotEmpty() && low == q) continue
            if (!out.containsKey(low)) out[low] = n
            if (out.size >= limit) break
        }
        return out.values.toList()
    }

    /** 최근 입력한 품목 이름 limit개 (검색어 없이 보여줄 칩). */
    fun recentItemNames(purchases: List<Purchase>, limit: Int = 8): List<String> =
        itemSuggestions(purchases, "", limit)

    /** 같은 상품명의 가장 최근 기록 하나 (브랜드·옵션 자동 채움용). */
    fun findPrior(purchases: List<Purchase>, name: String): Purchase? {
        val n = normName(name).lowercase()
        if (n.isBlank()) return null
        return purchases.asReversed().firstOrNull { normName(it.name).lowercase() == n }
    }

    /** 입력 금액을 (USD, KRW)로 바꾼다. USD면 환율로 원화도 함께 채운다. */
    fun priceFor(amount: Double, currency: String, rate: Double): Pair<Double, Double> {
        val a = if (amount.isFinite() && amount > 0.0) amount else 0.0
        return if (currency == CURRENCY_KRW) {
            Pair(0.0, a)
        } else {
            Pair(a, if (a > 0.0 && rate > 0.0) a * rate else 0.0)
        }
    }

    /** 통화 토글 시 금액 환산 (USD→KRW 원 단위 반올림, KRW→USD 소수 2자리). */
    fun convertAmount(amount: Double, from: String, to: String, rate: Double): Double {
        if (amount <= 0.0 || from == to || rate <= 0.0) return amount
        return if (from == CURRENCY_USD) Math.round(amount * rate).toDouble()
        else Math.round(amount / rate * 100.0) / 100.0
    }

    /** 금액 입력칸에 넣을 문자열. KRW는 정수, USD는 불필요한 0을 뗀다. */
    fun formatAmountInput(amount: Double, currency: String): String {
        if (amount <= 0.0) return ""
        if (currency == CURRENCY_KRW) return Math.round(amount).toString()
        val s = String.format(Locale.US, "%.2f", amount)
        return s.trimEnd('0').trimEnd('.')
    }

    /** 초간편 폼 값. */
    data class Draft(
        val name: String = "",
        val person: String = "",
        val store: String = "",
        val channel: String = "",
        val pickupDate: String = "",
        val departureTime: String = "",
        val flightNo: String = "",
        val terminal: String = "",
        val quantity: Int = 1,
        val amount: Double = 0.0,
        val currency: String = CURRENCY_USD,
        val voucherNo: String = "",
        val status: String = "주문완료",
        val purchaseDate: String = "",
        val brand: String = "",
        val option: String = "",
        val location: String = "",
        val memo: String = "",
        val orderNo: String = "",
        val listPriceUsd: Double = 0.0
    )

    /**
     * 초간편 폼을 Purchase에 반영한다.
     *  - 상품명만 있으면 저장 가능(금액·교환권 없어도 됨). 상품명이 비면 null.
     *  - 기존 항목 수정 시 전달한 폼에 없는 필드(id·imageUrl·productUrl 등)는 그대로 보존한다.
     */
    fun buildPurchase(
        existing: Purchase?,
        draft: Draft,
        rate: Double,
        today: LocalDate = LocalDate.now()
    ): Purchase? {
        val name = draft.name.replace(Regex("\\s+"), " ").trim()
        if (name.isBlank()) return null
        val p = existing ?: Purchase(id = UUID.randomUUID().toString())
        val oldStatus = p.status
        p.name = name
        p.person = draft.person.trim()
        p.store = draft.store.trim()
        p.channel = draft.channel.trim()
        p.pickupDate = draft.pickupDate.trim()
        p.departureTime = FlightMemory.normalizeTime(draft.departureTime).ifBlank { draft.departureTime.trim() }
        p.flightNo = FlightLookup.normalizeFlight(draft.flightNo)
        p.terminal = FlightTextParser.normalizeTerminalMemo(draft.terminal)
        p.quantity = draft.quantity.coerceAtLeast(1)
        val (usd, krw) = priceFor(draft.amount, draft.currency, rate)
        p.priceUsd = usd
        p.priceKrw = krw
        p.voucherNo = draft.voucherNo.trim()
        p.purchaseDate = draft.purchaseDate.trim().ifBlank { if (existing == null) today.toString() else "" }
        p.brand = draft.brand.trim()
        p.option = draft.option.trim()
        p.location = draft.location.trim()
        p.memo = draft.memo.trim()
        p.orderNo = draft.orderNo.trim()
        p.listPriceUsd = if (draft.listPriceUsd > 0.0) draft.listPriceUsd else 0.0
        val status = draft.status.trim()
        if (existing == null) {
            p.status = status.ifBlank { "주문완료" }
            p.manualStatus = true
        } else {
            p.status = status
            if (status != oldStatus) p.manualStatus = status.isNotBlank()
        }
        return p
    }

    /** 마지막에 쓴 값(사람·면세점 칩·수령 구분). */
    data class LastUsed(
        val person: String = "",
        val store: String = "",
        val channel: String = ""
    )

    /** 새 입력 때 미리 골라 둘 사람: 마지막 선택 → 현재 화면 필터 사람 → 첫 사람. */
    fun defaultPerson(last: LastUsed, selected: String, profiles: List<String>): String {
        if (last.person.isNotBlank() && last.person in profiles) return last.person
        if (selected.isNotBlank() && selected != "전체" && selected in profiles) return selected
        return profiles.firstOrNull() ?: "사람 1"
    }

    /** 새 입력 때 미리 골라 둘 면세점 칩(마지막 값이 없으면 선택 없음). */
    fun defaultStoreChip(last: LastUsed): String =
        if (last.store in storeChips) last.store else ""

    /** 새 입력 때 미리 골라 둘 수령 구분 칩(기본 온라인). */
    fun defaultChannelFor(last: LastUsed): String =
        if (last.channel in channels) last.channel else DEFAULT_CHANNEL
}

/** 초간편 입력의 마지막 선택값 저장소. */
object QuickPrefs {
    private const val PREF = "quick_entry"

    fun load(context: Context): QuickEntry.LastUsed {
        val p = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        return QuickEntry.LastUsed(
            person = p.getString("person", "") ?: "",
            store = p.getString("store", "") ?: "",
            channel = p.getString("channel", "") ?: ""
        )
    }

    fun save(context: Context, last: QuickEntry.LastUsed) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("person", last.person)
            .putString("store", last.store)
            .putString("channel", last.channel)
            .apply()
    }
}
