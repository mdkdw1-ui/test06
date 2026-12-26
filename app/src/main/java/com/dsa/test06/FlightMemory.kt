package com.dsa.test06

import android.content.Context

/**
 * v1.37: 이전에 입력한 (편명 → 출발시간·터미널/공항 메모) 로컬 기억.
 *  - 최근 사용 순(맨 앞이 가장 최근), 최대 50개(LRU)만 유지
 *  - 수기 입력·OCR 저장 시마다 기억을 갱신한다
 *  - Android 의존 없는 순수 로직 + 직렬화(단위 테스트 대상)
 *  - SharedPreferences "flight_memory"에 저장하며 백업(클라우드/기기 이전)에서 제외한다.
 */
object FlightMemory {
    const val MAX = 50

    data class Entry(
        val flight: String,
        val time: String = "",
        val terminal: String = "",
        val usedAt: Long = 0L
    )

    /** "9:05" → "09:05", "오전 9:05" → "09:05". 잘못됐으면 "". */
    fun normalizeTime(raw: String): String = FlightTextParser.normalizeTimeToken(raw)

    private fun cleanTerminal(raw: String): String = FlightTextParser.normalizeTerminalMemo(raw)

    /**
     * 기억 갱신. 같은 편명이 있으면 새 값(시간·터미널)로 갱신하고 맨 앞으로 옮긴다.
     * 새 값이 비어 있는 항목은 예전 값을 유지한다. 편명이 항공편 형식이 아니거나
     * 시간·터미널이 모두 비면 아무 것도 바꾸지 않는다. 최대 max개(기본 50개)만 남긴다.
     */
    fun remember(
        list: List<Entry>,
        flight: String,
        time: String,
        terminal: String,
        now: Long,
        max: Int = MAX
    ): List<Entry> {
        val f = FlightLookup.normalizeFlight(flight)
        if (!FlightLookup.isFlightLike(f)) return list
        val t = normalizeTime(time)
        val term = cleanTerminal(terminal)
        val old = list.firstOrNull { it.flight == f }
        val mergedTime = t.ifBlank { old?.time ?: "" }
        val mergedTerm = term.ifBlank { old?.terminal ?: "" }
        if (mergedTime.isBlank() && mergedTerm.isBlank()) return list
        val limit = if (max > 0) max else MAX
        return (listOf(Entry(f, mergedTime, mergedTerm, now)) + list.filterNot { it.flight == f }).take(limit)
    }

    /** 편명으로 기억 찾기 (대소문자·공백·하이픈 무시). */
    fun lookup(list: List<Entry>, flight: String): Entry? {
        val f = FlightLookup.normalizeFlight(flight)
        if (f.isBlank()) return null
        return list.firstOrNull { it.flight == f }
    }

    /** 추천 칩 문구: "이전 기록: 10:15 · T2 적용" */
    fun suggestionLabel(e: Entry): String {
        val parts = listOf(e.time, e.terminal).filter { it.isNotBlank() }
        if (parts.isEmpty()) return ""
        return "이전 기록: " + parts.joinToString(" · ") + " 적용"
    }

    /**
     * 추천 적용 결과 (새 시간, 새 터미널).
     *  - explicit=true: 사용자가 추천 칩을 직접 눌렀을 때 → 기억 값으로 채운다.
     *  - explicit=false: 편명을 입력하자마자 자동 적용 → 빈 칸만 채운다.
     *    사용자가 이미 직접 입력한 시간·터미널은 절대 덮어쓰지 않는다.
     */
    fun apply(time: String, terminal: String, entry: Entry, explicit: Boolean): Pair<String, String> {
        fun pick(cur: String, mem: String): String = when {
            mem.isBlank() -> cur
            explicit -> mem
            cur.isBlank() -> mem
            else -> cur
        }
        return Pair(pick(time, entry.time), pick(terminal, entry.terminal))
    }

    // ---- 직렬화 (SharedPreferences 문자열 한 줄씩: flight \t time \t terminal \t usedAt) ----

    fun encode(list: List<Entry>): String =
        list.take(MAX).joinToString("\n") { e ->
            listOf(e.flight, e.time, e.terminal, e.usedAt.toString()).joinToString("\t") { clean(it) }
        }

    fun decode(text: String): List<Entry> {
        if (text.isBlank()) return emptyList()
        val out = mutableListOf<Entry>()
        for (line in text.split('\n')) {
            val p = line.split('\t')
            if (p.size < 4) continue
            val f = FlightLookup.normalizeFlight(p[0])
            if (!FlightLookup.isFlightLike(f)) continue
            if (out.any { it.flight == f }) continue
            val time = normalizeTime(p[1])
            val term = cleanTerminal(p[2])
            if (time.isBlank() && term.isBlank()) continue
            val used = p[3].trim().toLongOrNull() ?: 0L
            out.add(Entry(f, time, term, used))
            if (out.size >= MAX) break
        }
        return out
    }

    private fun clean(s: String): String = s.replace(Regex("[\\t\\r\\n]+"), " ").trim()
}

/** SharedPreferences 저장소 — 기기 로컬 전용, 백업 제외(backup_rules.xml / data_extraction_rules.xml). */
object FlightMemoryPrefs {
    private const val PREF = "flight_memory"
    private const val KEY = "entries"

    fun load(context: Context): List<FlightMemory.Entry> =
        FlightMemory.decode(context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "") ?: "")

    fun save(context: Context, list: List<FlightMemory.Entry>) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY, FlightMemory.encode(list))
            .apply()
    }

    /** 저장 시 호출: 편명 기억을 갱신하고 갱신된 목록을 돌려준다. */
    fun remember(
        context: Context,
        flight: String,
        time: String,
        terminal: String,
        now: Long = System.currentTimeMillis()
    ): List<FlightMemory.Entry> {
        val updated = FlightMemory.remember(load(context), flight, time, terminal, now)
        save(context, updated)
        return updated
    }
}
