package com.dsa.test06

import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class Purchase(
    var id: String = "",
    var name: String = "",
    var brand: String = "",
    var option: String = "",
    var store: String = "",
    var channel: String = "",
    var orderNo: String = "",
    var quantity: Int = 1,
    var priceUsd: Double = 0.0,
    var listPriceUsd: Double = 0.0,
    var priceKrw: Double = 0.0,
    var pickupDate: String = "",
    var flightNo: String = "",
    var location: String = "",
    var status: String = "",
    var memo: String = "",
    var purchaseDate: String = "",
    var person: String = "",
    var departureTime: String = "",
    var imageUrl: String = "",
    // 교환권/인도번호 (신세계면세점 오프라인·출국장 등). 예전 저장 데이터에는 없어서 기본값 "".
    var voucherNo: String = "",
    // 사용자가 원형 체크/편집으로 직접 바꾼 상태인지. true면 서버 동기화 상태로 덮지 않는다.
    // (예전 데이터에는 표시가 없어 false — 서버 동기화 결과가 무조건 이긴다)
    var manualStatus: Boolean = false,
    // 주문 페이지에서 뽑은 상품 상세 링크(있으면 og:image 썸네일 폴백에 사용)
    var productUrl: String = "",
    // v1.37: 터미널/공항 메모 (예: "T2", "김포공항 T1"). 예전 데이터에는 없어서 기본값 "".
    var terminal: String = ""
) {
    /** '미수령'·'수령대기'·'인도장 도착'처럼 아직 받지 않은 상태인지 먼저 걸러낸다. */
    fun isReceived(): Boolean {
        val st = status.replace(" ", "")
        if (st.contains("미수령") || st.contains("미인도") || st.contains("수령전") ||
            st.contains("수령예정") || st.contains("수령대기") ||
            st.contains("인도예정") || st.contains("인도대기") || st.contains("인도준비") ||
            st.contains("인도가능") ||
            st.contains("인도장도착") || st.contains("운송중") || st.contains("배송중") ||
            st.contains("상품준비") || st.contains("상품이동중") || st.contains("주문완료") || st.contains("결제완료")) return false
        return st.contains("수령완료") || st.contains("인도완료") || st.contains("교환완료") ||
            st.contains("배송완료") || st.contains("출국완료") ||
            st.contains("취소완료") || st.contains("주문취소") || st.contains("구매취소") || st.contains("반품완료") ||
            st.contains("결제취소") || st.contains("환불완료") ||
            // 신세계 주문상태: 취소접수·취소처리중·결제실패는 끝난 주문으로 숨긴다
            st.contains("취소접수") || st.contains("취소처리중") || st.contains("결제실패") ||
            st == "수령" || st == "인도"
    }

    /** 취소·환불된 주문인지 (수령완료와 색을 다르게 보여주기 위함). */
    fun isCanceled(): Boolean {
        val st = status.replace(" ", "")
        return listOf("취소", "반품", "환불").any { st.contains(it) } && !st.contains("취소불가")
    }

    /** 아직 수령 전이라 챙겨야 하는 주문인지. */
    fun isPendingPickup(): Boolean = !isReceived() && !isCanceled()

    fun daysUntilPickup(): Long? = try {
        if (pickupDate.isBlank()) null
        else ChronoUnit.DAYS.between(LocalDate.now(), LocalDate.parse(pickupDate.trim()))
    } catch (e: Exception) { null }

    fun detailLabel(): String {
        val parts = mutableListOf<String>()
        if (channel.isNotBlank()) parts.add(channel)
        if (brand.isNotBlank()) parts.add(brand)
        parts.add(name.ifBlank { "(상품명 없음)" })
        if (option.isNotBlank()) parts.add(option)
        if (priceUsd > 0) {
            var p = "$" + trimNum(priceUsd)
            if (listPriceUsd > priceUsd) p += " (정가 $" + trimNum(listPriceUsd) + ")"
            parts.add(p)
        }
        if (priceKrw > 0) parts.add("₩" + "%,d".format(priceKrw.toLong()))
        if (quantity > 1) parts.add("수량 " + quantity)
        if (voucherNo.isNotBlank()) parts.add("교환권 " + voucherNo)
        if (status.isNotBlank()) parts.add(status)
        return parts.joinToString(" · ")
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("brand", brand); put("option", option)
        put("store", store); put("channel", channel); put("orderNo", orderNo)
        put("quantity", quantity); put("priceUsd", priceUsd); put("listPriceUsd", listPriceUsd)
        put("priceKrw", priceKrw); put("pickupDate", pickupDate); put("flightNo", flightNo)
        put("location", location); put("status", status); put("memo", memo)
        put("purchaseDate", purchaseDate); put("person", person)
        put("departureTime", departureTime); put("imageUrl", imageUrl)
        put("voucherNo", voucherNo); put("manualStatus", manualStatus); put("productUrl", productUrl)
        put("terminal", terminal)
    }

    companion object {
        fun trimNum(v: Double): String =
            if (v == v.toLong().toDouble()) "%,d".format(v.toLong()) else "%,.2f".format(v)

        fun fromJson(o: JSONObject) = Purchase(
            o.optString("id"), o.optString("name"), o.optString("brand"), o.optString("option"),
            o.optString("store"), o.optString("channel"), o.optString("orderNo"),
            o.optInt("quantity", 1), o.optDouble("priceUsd", 0.0), o.optDouble("listPriceUsd", 0.0),
            o.optDouble("priceKrw", 0.0), o.optString("pickupDate"), o.optString("flightNo"),
            o.optString("location"), o.optString("status"), o.optString("memo"),
            o.optString("purchaseDate"), o.optString("person"),
            o.optString("departureTime"), o.optString("imageUrl"),
            o.optString("voucherNo"), o.optBoolean("manualStatus", false), o.optString("productUrl"),
            o.optString("terminal")
        )
    }
}
