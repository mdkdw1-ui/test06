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
MutableList(arr.length()) { Purchase.fromJson(arr.getJSONObject(it)) }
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
