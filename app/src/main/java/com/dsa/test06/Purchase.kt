package com.dsa.test06

import org.json.JSONObject

data class Purchase(
var id: String = "",
var name: String = "",
var brand: String = "",
var option: String = "",
var store: String = "",
var channel: String = "", // 온라인 / 오프라인 / ""(미정)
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
var person: String = ""
) {
/** 목록·선택창에 쓰는 한 줄 상세 표시 */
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
put("id", id)
put("name", name)
put("brand", brand)
put("option", option)
put("store", store)
put("channel", channel)
put("orderNo", orderNo)
put("quantity", quantity)
put("priceUsd", priceUsd)
put("listPriceUsd", listPriceUsd)
put("priceKrw", priceKrw)
put("pickupDate", pickupDate)
put("flightNo", flightNo)
put("location", location)
put("status", status)
put("memo", memo)
put("purchaseDate", purchaseDate)
put("person", person)
}

companion object {
fun trimNum(v: Double): String =
if (v == v.toLong().toDouble()) "%,d".format(v.toLong()) else "%,.2f".format(v)

fun fromJson(o: JSONObject) = Purchase(
id = o.optString("id"),
name = o.optString("name"),
brand = o.optString("brand"),
option = o.optString("option"),
store = o.optString("store"),
channel = o.optString("channel"),
orderNo = o.optString("orderNo"),
quantity = o.optInt("quantity", 1),
priceUsd = o.optDouble("priceUsd", 0.0),
listPriceUsd = o.optDouble("listPriceUsd", 0.0),
priceKrw = o.optDouble("priceKrw", 0.0),
pickupDate = o.optString("pickupDate"),
flightNo = o.optString("flightNo"),
location = o.optString("location"),
status = o.optString("status"),
memo = o.optString("memo"),
purchaseDate = o.optString("purchaseDate"),
person = o.optString("person")
)
}
}
