package com.dsa.test06

import org.json.JSONObject

data class Purchase(
var id: String = "",
var name: String = "",
var store: String = "",
var orderNo: String = "",
var quantity: Int = 1,
var priceUsd: Double = 0.0,
var priceKrw: Double = 0.0,
var pickupDate: String = "",
var flightNo: String = "",
var location: String = "",
var memo: String = "",
var purchaseDate: String = "",
var person: String = ""
) {
fun toJson(): JSONObject = JSONObject().apply {
put("id", id)
put("name", name)
put("store", store)
put("orderNo", orderNo)
put("quantity", quantity)
put("priceUsd", priceUsd)
put("priceKrw", priceKrw)
put("pickupDate", pickupDate)
put("flightNo", flightNo)
put("location", location)
put("memo", memo)
put("purchaseDate", purchaseDate)
put("person", person)
}

companion object {
fun fromJson(o: JSONObject) = Purchase(
id = o.optString("id"),
name = o.optString("name"),
store = o.optString("store"),
orderNo = o.optString("orderNo"),
quantity = o.optInt("quantity", 1),
priceUsd = o.optDouble("priceUsd", 0.0),
priceKrw = o.optDouble("priceKrw", 0.0),
pickupDate = o.optString("pickupDate"),
flightNo = o.optString("flightNo"),
location = o.optString("location"),
memo = o.optString("memo"),
purchaseDate = o.optString("purchaseDate"),
person = o.optString("person")
)
}
}
