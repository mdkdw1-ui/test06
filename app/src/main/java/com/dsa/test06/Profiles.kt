package com.dsa.test06

import android.content.Context
import org.json.JSONArray

object Profiles {
    private const val PREF = "profiles"
    val defaults = listOf("사람 1", "사람 2", "사람 3", "사람 4")

    fun load(context: Context): MutableList<String> {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("names", null)
            ?: return defaults.toMutableList()
        return try {
            val arr = JSONArray(raw)
            val list = MutableList(arr.length()) { arr.getString(it) }.filter { it.isNotBlank() }.toMutableList()
            if (list.isEmpty()) defaults.toMutableList() else list
        } catch (e: Exception) { defaults.toMutableList() }
    }

    fun save(context: Context, names: List<String>) {
        val arr = JSONArray(); names.forEach { arr.put(it) }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString("names", arr.toString()).apply()
    }

    fun selected(context: Context): String =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("selected", defaults[0]) ?: defaults[0]

    fun setSelected(context: Context, name: String) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString("selected", name).apply()
    }
}
