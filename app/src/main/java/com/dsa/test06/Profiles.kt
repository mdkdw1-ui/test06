package com.dsa.test06

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Profile(val id: String, var name: String)

object Profiles {
    private const val PREF = "profiles"
    val defaults = listOf("사람 1", "사람 2", "사람 3", "사람 4")

    fun loadProfiles(context: Context): MutableList<Profile> {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val raw = prefs.getString("profiles", null)
        if (raw != null) {
            try {
                val arr = JSONArray(raw)
                val list = mutableListOf<Profile>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val name = o.optString("name").trim()
                    if (name.isNotBlank()) list.add(Profile(o.optString("id").ifBlank { UUID.randomUUID().toString() }, name))
                }
                if (list.isNotEmpty()) return list
            } catch (e: Exception) { }
        }
        // 구버전(이름 배열) 이전: 고정 id를 부여해 사람별 로그인 세션이 이름 변경에도 유지되게 한다
        val legacy = prefs.getString("names", null)
        val names = try {
            if (legacy == null) defaults else {
                val arr = JSONArray(legacy)
                MutableList(arr.length()) { arr.getString(it) }.filter { it.isNotBlank() }
                    .ifEmpty { defaults }
            }
        } catch (e: Exception) { defaults }
        val migrated = names.mapIndexed { i, n -> Profile("legacy_" + (i + 1), n) }.toMutableList()
        saveProfiles(context, migrated)
        return migrated
    }

    fun saveProfiles(context: Context, profiles: List<Profile>) {
        val arr = JSONArray()
        profiles.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name)) }
        val names = JSONArray(); profiles.forEach { names.put(it.name) }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("profiles", arr.toString())
            .putString("names", names.toString())
            .apply()
    }

    fun load(context: Context): MutableList<String> =
        loadProfiles(context).map { it.name }.toMutableList()

    fun save(context: Context, names: List<String>) {
        val current = loadProfiles(context)
        val updated = names.map { n ->
            current.firstOrNull { it.name == n } ?: Profile(UUID.randomUUID().toString(), n)
        }
        saveProfiles(context, updated)
    }

    fun selected(context: Context): String =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("selected", defaults[0]) ?: defaults[0]

    fun setSelected(context: Context, name: String) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString("selected", name).apply()
    }

    fun profileForName(context: Context, name: String): Profile {
        val list = loadProfiles(context)
        return list.firstOrNull { it.name == name } ?: list.first()
    }

    fun newProfile(name: String): Profile = Profile(UUID.randomUUID().toString(), name)
}
