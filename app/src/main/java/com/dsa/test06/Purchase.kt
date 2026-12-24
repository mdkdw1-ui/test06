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
    var imageUrl: String = ""
) {
    fun isReceived(): Boolean {
        val st = status.replace(" ", "")
        if (st.contains("미수령") || st.contains("미인도") || st.contains("수령전") ||
            st.contains("수령예정") || st.contains("수령대기") ||
            st.contains("인도예정") || st.contains("인도대기") || st.contains("인도준비")) return false
        return st.contains("수령완료") || st.contains("인도완료") || st.contains("교환완료") ||
            st.contains("배송완료") || st.contains("출국완료") ||
            st.contains("취소완료") || st.contains("주문취소") || st.contains("반품완료") ||
            st.contains("결제취소") || st.contains("환불완료") || st == "수령" || st == "인도"
    }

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
            o.optString("departureTime"), o.optString("imageUrl")
        )
    }
}
