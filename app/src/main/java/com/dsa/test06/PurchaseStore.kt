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
            var changed = cleaned.size != list.size
            // 버튼 문구로 저장된 제목·구매일과 같은 출국일·중복 주문 자동 교정
            if (ImportParser.sanitizeStored(cleaned)) changed = true
            if (changed) save(context, cleaned)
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
