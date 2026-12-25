package com.dsa.test06

import java.net.URLEncoder

/**
 * 상품 썸네일 폴백(검색)에 쓰는 순수 로직 모음. Android 의존 없음 — 단위 테스트 대상.
 *
 *  - 주문 페이지의 상대경로 이미지 URL을 주문 페이지 기준 절대 http(s) URL로 바꾸고
 *  - 상품명에서 검색어 후보를 정제하고(끝의 수량 숫자 제거, 브랜드 포함)
 *  - 네이버 모바일 이미지 검색 HTML(imageSearchTabData)에서 상품명과 가장 잘 맞는 썸네일을 고른다.
 *
 * 주의: 검색어에는 상품명·브랜드만 넣는다. 교환권번호·출국일·사람 이름 같은 개인정보는 절대 보내지 않는다.
 */
object ThumbSearch {
    data class ImageItem(val title: String, val thumb: String, val link: String, val source: String)

    /** 앱의 WebView UA에서 `; wv`만 뺀 것과 같은 일반 모바일 Chrome UA. */
    const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    /** 면세점 이름 → 홈페이지 주소(상대경로 이미지·링크 해석 기준). */
    fun storeBase(store: String): String {
        val s = store.replace(" ", "")
        return when {
            s.contains("신세계") -> "https://www.ssgdfs.com"
            s.contains("롯데") -> "https://kor.lottedfs.com"
            s.contains("아이파크") || s.contains("신라") -> "https://www.shilladfs.com"
            s.contains("현대") -> "https://www.hddfs.com"
            else -> ""
        }
    }

    /** 상대경로(//host/..., /path, path)를 절대 http(s) URL로 바꾼다. data:/javascript: 이거나 빈 값은 "". */
    fun resolveUrl(raw: String, base: String = ""): String {
        val t = raw.trim().trim('"', '\'')
        if (t.isBlank()) return ""
        val lower = t.lowercase()
        if (lower.startsWith("data:") || lower.startsWith("javascript:")) return ""
        if (lower.startsWith("https://") || lower.startsWith("http://")) return t
        if (t.startsWith("//")) return "https:$t"
        if (base.isBlank()) return ""
        val b = base.trim().removeSuffix("/")
        return try {
            if (t.startsWith("/")) b + t
            else java.net.URI("$b/").resolve(t).toString()
        } catch (e: Exception) {
            b + "/" + t.removePrefix("./")
        }
    }

    /** style="background-image:url('...')" 에서 URL만 꺼낸다. */
    fun cssUrl(style: String): String {
        val m = Regex("url\\(\\s*['\"]?([^'\")]+)['\"]?\\s*\\)", RegexOption.IGNORE_CASE).find(style)
            ?: return ""
        return m.groupValues[1].trim()
    }

    /** <meta property="og:image" content="..."> / twitter:image */
    fun parseOgImage(html: String): String {
        val patterns = listOf(
            Regex(
                "<meta[^>]+property\\s*=\\s*[\"']og:image(?::url)?[\"'][^>]+content\\s*=\\s*[\"']([^\"']+)[\"']",
                RegexOption.IGNORE_CASE
            ),
            Regex(
                "<meta[^>]+content\\s*=\\s*[\"']([^\"']+)[\"'][^>]+property\\s*=\\s*[\"']og:image(?::url)?[\"']",
                RegexOption.IGNORE_CASE
            ),
            Regex(
                "<meta[^>]+name\\s*=\\s*[\"']twitter:image[\"'][^>]+content\\s*=\\s*[\"']([^\"']+)[\"']",
                RegexOption.IGNORE_CASE
            )
        )
        for (re in patterns) {
            val m = re.find(html) ?: continue
            val u = unescapeHtml(m.groupValues[1]).trim()
            if (u.isNotBlank()) return u
        }
        return ""
    }

    fun unescapeHtml(s: String): String =
        s.replace("&amp;", "&").replace("&#38;", "&").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("\\/", "/")

    /**
     * 상품명에서 검색어 후보 목록을 만든다.
     *   1) 정리한 원래 이름 ("알로에99%촉촉수딩젤2")
     *   2) 끝의 수량 숫자를 뗀 이름 ("알로에99%촉촉수딩젤")
     *   3) 브랜드가 이름에 없으면 "브랜드 이름"
     */
    fun queryCandidates(name: String, brand: String = ""): List<String> {
        val base = name.replace(Regex("\\s+"), " ").trim().trim('-', ':', '|')
        if (base.isBlank()) return emptyList()
        val out = LinkedHashSet<String>()
        out.add(base)
        val noTail = base.replace(Regex("\\s*[xX×]?\\s*\\d+\\s*(개|입|매|정|팩|박스|set|SET|SETS)?$"), "").trim()
        if (noTail.length >= 2 && noTail != base) out.add(noTail)
        val b = brand.trim()
        if (b.isNotBlank() && !base.contains(b)) {
            val withBrand = (b + " " + noTail.ifBlank { base }).trim()
            if (withBrand != base) out.add(withBrand)
        }
        return out.toList().take(4)
    }

    /** 매칭용 토큰: 한글/영문 덩어리와 숫자 덩어리. 한 글자 숫자("2")는 뺀다. */
    fun tokens(text: String): List<String> {
        val raw = Regex("[0-9]+|[A-Za-z]+|[가-힣]+").findAll(text).map { it.value.lowercase() }.toList()
        val filtered = raw.filterNot { it.length == 1 && it[0].isDigit() }
        return if (filtered.isNotEmpty()) filtered else raw
    }

    fun normalize(text: String): String = text.lowercase().replace(Regex("[^0-9a-z가-힣]+"), "")

    /** 검색 결과 제목이 상품명 토큰을 몇 개나 품고 있는지. */
    fun matchScore(title: String, name: String): Int {
        val nt = normalize(title)
        if (nt.isBlank()) return 0
        val toks = tokens(name).distinct()
        if (toks.isEmpty()) return 0
        return toks.count { nt.contains(it) }
    }

    /**
     * 검색 결과 중 상품명과 가장 잘 맞는 항목. 토큰의 2/3 이상을 품은 것만 인정한다.
     * v1.36: excludeThumb 이 있으면 그 썸네일은 건너뛴다 — '썸네일 다시 찾기'가 같은 그림 대신 다른 후보를 고르게 한다.
     */
    fun pickBest(items: List<ImageItem>, name: String, excludeThumb: String = ""): ImageItem? {
        val toks = tokens(name).distinct()
        if (toks.isEmpty()) return null
        val need = maxOf(1, (toks.size * 2 + 2) / 3) // ceil(2/3 * n)
        var best: ImageItem? = null
        var bestScore = 0
        for (it in items) {
            if (it.thumb.isBlank()) continue
            if (excludeThumb.isNotBlank() && it.thumb == excludeThumb) continue
            val s = matchScore(it.title, name)
            if (s > bestScore) { bestScore = s; best = it }
        }
        return if (best != null && bestScore >= need) best else null
    }

    fun enc(s: String): String = try { URLEncoder.encode(s, "UTF-8") } catch (e: Exception) { s }

    fun naverSearchUrl(query: String): String =
        "https://m.search.naver.com/search.naver?where=m_image&query=" + enc(query)

    /** 네이버 모바일 이미지 검색 HTML의 imageSearchTabData.items 를 뽑는다. */
    fun parseNaverItems(html: String): List<ImageItem> {
        val start = html.indexOf("imageSearchTabData")
        val blob = if (start >= 0) html.substring(start) else html
        val starts = Regex("\\{\"type\":\"image\"").findAll(blob).map { it.range.first }.toList()
        if (starts.isEmpty()) return emptyList()
        val out = mutableListOf<ImageItem>()
        for (i in starts.indices) {
            val from = starts[i]
            val to = if (i + 1 < starts.size) starts[i + 1] else minOf(blob.length, from + 6000)
            val seg = blob.substring(from, minOf(to, from + 6000))
            val title = jsonField(seg, "title")
            val thumb = jsonField(seg, "thumb280").ifBlank { jsonField(seg, "thumb") }
                .ifBlank { jsonField(seg, "viewerThumb") }.ifBlank { jsonField(seg, "originalUrl") }
            val link = jsonField(seg, "link")
            val source = jsonField(seg, "source")
            if (thumb.isNotBlank()) out.add(ImageItem(title, thumb, link, source))
            if (out.size >= 60) break
        }
        return out
    }

    /** JSON 문자열 필드 하나를 꺼내고 `\/`, `\u0026` 같은 이스케이프를 푼다. */
    private fun jsonField(seg: String, key: String): String {
        val marker = "\"" + key + "\":\""
        val i = seg.indexOf(marker)
        if (i < 0) return ""
        val sb = StringBuilder()
        var j = i + marker.length
        while (j < seg.length) {
            val c = seg[j]
            if (c == '\\' && j + 1 < seg.length) {
                sb.append(c).append(seg[j + 1]); j += 2; continue
            }
            if (c == '"') break
            sb.append(c); j++
        }
        return sb.toString()
            .replace("\\/", "/")
            .replace("\\u0026", "&").replace("\\u0026", "&")
            .replace("\\u003D", "=").replace("\\u003d", "=")
            .replace("\\u003F", "?").replace("\\u003f", "?")
    }

    /** 캐시 키: 상품명+브랜드만 사용(개인정보 없음). */
    fun productKey(name: String, brand: String = ""): String =
        normalize(brand + name).ifBlank { normalize(name) }

    /**
     * v1.35: 저장 직후 자동 썸네일 검색(네이버 모바일 이미지 폴백)을 돌려야 하는지.
     *  - 직접 이미지 주소(imageUrl)가 이미 있으면 검색하지 않는다.
     *  - 상품명(또는 브랜드)이 있어 검색어를 만들 수 있으면 검색한다.
     *  - 교환권·출국일·사람 이름은 검색어에 쓰지 않는다(개인정보 미전송).
     */
    fun needsAutoSearch(
        name: String, brand: String = "", imageUrl: String = "", productUrl: String = ""
    ): Boolean {
        if (imageUrl.isNotBlank()) return false
        return productKey(name, brand).isNotBlank()
    }
}
