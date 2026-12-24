package com.dsa.test06

import android.content.Context
import org.json.JSONArray
import java.io.File

object PurchaseStore {
private const val FILE_NAME = "purchases.json"

fun load(context: Context): MutableList<Purchase> {
val f = File(context.filesDir, FILE_NAME)
if (!f.exists()) return mutableListOf()
return try {
val arr = JSONArray(f.readText())
val list = MutableList(arr.length()) { Purchase.fromJson(arr.getJSONObject(it)) }
// 예전 버전에서 저장된 팝업/안내 가짜 항목(SSGDF서비스-마이픽 등)은 불러올 때 정리한다
val cleaned = list.filterNot { ImportParser.isStoredJunk(it) }.toMutableList()
if (cleaned.size != list.size) save(context, cleaned)
cleaned
} catch (e: Exception) {
mutableListOf()
}
}

fun save(context: Context, list: List<Purchase>) {
val arr = JSONArray()
list.forEach { arr.put(it.toJson()) }
File(context.filesDir, FILE_NAME).writeText(arr.toString())
}
}
