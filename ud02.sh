#!/usr/bin/env bash
set -e

python3 - << 'PY'
from pathlib import Path

def patch_opt(path_str, pairs):
    p = Path(path_str)
    s = p.read_text(encoding="utf-8")
    changed = 0
    for old, new in pairs:
        if new in s: continue
        if old in s:
            s = s.replace(old, new, 1)
            changed += 1
        else:
            print("SKIP:", path_str, old[:40].replace("\n", " "))
    p.write_text(s, encoding="utf-8")
    print(f"OK {path_str} (+{changed})")

# 1) ImportParser.kt: SSGDF서비스/마이픽/카테고리 차단 + ORDERMETA + 공백 있는 완료상태
junk_fn = '''    private val junkKw = listOf(
        "ssgdf서비스","ssgdf 서비스","마이픽","mypick","카테고리",
        "멤버십","등급혜택","출석체크","이벤트","기획전","고객센터","이용약관"
    )
    fun isJunkItem(p: Purchase): Boolean {
        val n = (p.brand + " " + p.name).lowercase().replace(Regex("\\\\s+"), " ").trim()
        if (n.isBlank() || n.replace(" ", "") == "ssgdf" || n.startsWith("ssgdf")) return true
        if (junkKw.any { n.contains(it) || n.replace(" ", "").contains(it.replace(" ", "")) }) return true
        if (p.priceUsd in 0.01..1.0 && p.priceKrw <= 0 &&
            (n.contains("서비스") || n.contains("픽") || n.contains("쿠폰"))) return true
        return p.name.length <= 2 && p.brand.isBlank()
    }

    fun detectStore('''

patch_opt("app/src/main/java/com/dsa/test06/ImportParser.kt", [
    ('    fun detectStore(', junk_fn),
    ('"수령완료", "인도완료", "취소완료"', '"수령완료", "인도완료", "교환완료", "출국완료", "결제취소", "환불완료", "취소완료"'),
    ('val items = dedupe(blocks.mapNotNull { parseBlock(it, ctx) })',
     'val items = dedupe(blocks.mapNotNull { parseBlock(it, ctx) }).filterNot { isJunkItem(it) }'),
    ('return parsePlain(full, ctx)', 'return parsePlain(full, ctx).filterNot { isJunkItem(it) }'),
    ('        val bodyLines = lines.filter { !it.startsWith("NAMEHINT:") && !it.startsWith("IMG:") }',
     '        val orderMeta = lines.firstOrNull { it.startsWith("ORDERMETA:") }?.removePrefix("ORDERMETA:")?.trim() ?: ""\n        val bodyLines = lines.filter { !it.startsWith("NAMEHINT:") && !it.startsWith("IMG:") && !it.startsWith("ORDERMETA:") }'),
    ('        val bodyLines = lines.filter { !it.startsWith("NAMEHINT:") }',
     '        val orderMeta = lines.firstOrNull { it.startsWith("ORDERMETA:") }?.removePrefix("ORDERMETA:")?.trim() ?: ""\n        val bodyLines = lines.filter { !it.startsWith("NAMEHINT:") && !it.startsWith("IMG:") && !it.startsWith("ORDERMETA:") }'),
    ('status = statusWords.firstOrNull { body.contains(it) } ?: ""',
     'status = statusWords.firstOrNull { (body + " " + orderMeta).replace(" ", "").contains(it) } ?: ""'),
    ('status = statusWords.firstOrNull { windowText.contains(it) } ?: ""',
     'status = statusWords.firstOrNull { windowText.replace(" ", "").contains(it) } ?: ""'),
    ('if (t.length < 2 || t.length > 90) return true',
     'if (t.length < 2 || t.length > 90) return true\n        if (junkKw.any { t.lowercase().contains(it) }) return true'),
])

# 2) StoreLoginActivity.kt: initMyOrderList 직행 + 노이즈/수령완료 제외 + OrderTabs JS 사용
patch_opt("app/src/main/java/com/dsa/test06/StoreLoginActivity.kt", [
    ('if (autoNavCount >= 4) {',
     'if (storeName == "신세계면세점" && !url.contains("initMyOrderList") && lastAutoNavUrl != "https://www.ssgdfs.com/kr/mypage/initMyOrderList") {\n            autoNavCount++; lastAutoNavUrl = "https://www.ssgdfs.com/kr/mypage/initMyOrderList"; webView.loadUrl(lastAutoNavUrl); return\n        }\n        if (autoNavCount >= 4) {'),
    ('        val fractions = listOf(0.35, 0.7, 1.0, 0.0)',
     '        if (step == 0) webView.evaluateJavascript(OrderTabs.expandPeriodJs()) { }\n        val fractions = listOf(0.35, 0.7, 1.0, 0.0)'),
    ('        webView.evaluateJavascript(js) { raw ->\n            if (isFinishing) { collecting = false; extracting = false; return@evaluateJavascript }',
     '        webView.evaluateJavascript(OrderTabs.readPageJs()) { raw ->\n            if (isFinishing) { collecting = false; extracting = false; return@evaluateJavascript }'),
    ('sb.append("NAMEHINT: ").append(nm).append("\\n")',
     'sb.append("NAMEHINT: ").append(nm).append("\\n")\n                    c.optString("meta").takeIf { it.isNotBlank() }?.let { sb.append("ORDERMETA: ").append(it).append("\\n") }'),
    ('    private fun showSelect(items: List<Purchase>) {',
     '    private fun showSelect(rawItems: List<Purchase>) {\n        val items = rawItems.filterNot { ImportParser.isJunkItem(it) }\n        if (items.isEmpty()) { setGuide("실제 면세품 없음(배너·서비스 제외). 주문내역 화면에서 다시 눌러주세요."); return }'),
    ('(if (isDup(it)) "[이미 있음] " else "") + it.detailLabel()',
     '(if (it.isReceived()) "[수령·완료 제외] " else "") + (if (isDup(it)) "[이미 있음] " else "") + it.detailLabel()'),
    ('val checked = BooleanArray(items.size) { i -> !isDup(items[i]) }',
     'val checked = BooleanArray(items.size) { i -> !isDup(items[i]) && !items[i].isReceived() }'),
])

# 3) AutoSync.kt: initMyOrderList 직행 + 노이즈/신규 완료 제외 + OrderTabs JS 사용
patch_opt("app/src/main/java/com/dsa/test06/AutoSync.kt", [
    ('    private const val PREF = "auto_sync"',
     '    private const val PREF = "auto_sync"\n    val defaultOrderUrls = mapOf("신세계면세점" to "https://www.ssgdfs.com/kr/mypage/initMyOrderList")'),
    ('            val (profile, store, url) = combos[idx++]',
     '            val (profile, store, homeUrl) = combos[idx++]\n            val url = defaultOrderUrls[store] ?: homeUrl'),
    ('        val fractions = listOf(0.35, 0.7, 1.0, 0.0)',
     '        if (step == 0) web.evaluateJavascript(OrderTabs.expandPeriodJs()) { }\n        val fractions = listOf(0.35, 0.7, 1.0, 0.0)'),
    ('        web.evaluateJavascript(js) { raw ->\n            val json = try {',
     '        web.evaluateJavascript(OrderTabs.readPageJs()) { raw ->\n            val json = try {'),
    ('sb.append("NAMEHINT: ").append(nm).append("\\n")',
     'sb.append("NAMEHINT: ").append(nm).append("\\n")\n                    c.optString("meta").takeIf { it.isNotBlank() }?.let { sb.append("ORDERMETA: ").append(it).append("\\n") }'),
    ('        for (it in items) {',
     '        for (it in items) {\n            if (ImportParser.isJunkItem(it)) continue'),
    ('            if (match == null) {\n                it.person = personName',
     '            if (match == null) {\n                if (it.isReceived()) continue\n                it.person = personName'),
])
PY

git add -A
git commit -m "Direct SSGDFS initMyOrderList, filter SSGDF junk, skip received items"
git push
echo "전체 완료!"
