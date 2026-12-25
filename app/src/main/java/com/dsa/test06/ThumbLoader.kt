package com.dsa.test06

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.Executors

/**
 * 상품 썸네일.
 *  1) 주문 페이지에서 뽑은 imageUrl 이 있으면 내려받아 메모리/디스크 캐시에 담아 보여준다.
 *  2) 없거나 실패하면 상품 상세 링크의 og:image → 상품명 기반 자동 검색(네이버 이미지) 순서로 찾는다.
 *     검색어에는 상품명·브랜드만 넣는다 — 교환권·출국일·이름 같은 개인정보는 절대 보내지 않는다.
 *     검색 결과는 상품명 키로 매핑 캐시에 저장하고, 실패는 negative cache(3일)로 기억해 무한 재시도를 막는다.
 *  3) 그래도 못 찾으면(오프라인 포함) 카테고리별 그라디언트 + 벡터 아이콘 배지를 그린다.
 */
object ThumbLoader {
    private val mem = LruCache<String, Bitmap>(64)
    private val badgeMem = LruCache<String, Bitmap>(16)
    private val pool = Executors.newFixedThreadPool(6)
    private val main = Handler(Looper.getMainLooper())
    private val searching = Collections.synchronizedSet(mutableSetOf<String>())

    private const val PREF = "thumb_search_v1"
    private const val NEG_TTL_MS = 3L * 24 * 60 * 60 * 1000   // 실패 기억 3일
    private const val POS_TTL_MS = 14L * 24 * 60 * 60 * 1000  // 성공 매핑 14일

    fun load(
        view: ImageView, rawUrl: String, name: String, brand: String,
        store: String = "", productUrl: String = ""
    ) {
        val ctx = view.context.applicationContext
        val category = ThumbCategory.classify(name, brand)
        val base = ThumbSearch.storeBase(store)
        val url = ThumbSearch.resolveUrl(rawUrl, base)
        val key = ThumbSearch.productKey(name, brand)
        val tag = "thumb|" + url.ifBlank { "-" } + "|" + key
        view.tag = tag

        if (url.isNotBlank()) {
            mem.get(url)?.let { view.setImageBitmap(it); return }
        }
        val mapped = if (key.isNotBlank()) cachedMapping(ctx, key) else ""
        val startUrl = url.ifBlank { mapped }
        // 붙을 이미지도 없고, 상품 링크도 없고, 검색할 상품명도 없으면 배지로 끝낸다
        if (startUrl.isBlank() && productUrl.isBlank()) {
            if (key.isBlank() || negativeHit(ctx, key)) {
                view.setImageBitmap(badge(category)); return
            }
        }
        view.setImageBitmap(badge(category))

        pool.execute {
            var bmp: Bitmap? = null
            var usedUrl = startUrl
            if (startUrl.isNotBlank()) {
                bmp = loadDisk(ctx, startUrl) ?: downloadAndCache(ctx, startUrl, refererFor(store, startUrl))
                if (bmp == null && url.isNotBlank() && mapped.isNotBlank() && mapped != url) {
                    // 원래 URL 이 실패하면 캐시된 검색 URL 을 한 번 더 시도한다
                    bmp = loadDisk(ctx, mapped) ?: downloadAndCache(ctx, mapped, refererFor(store, mapped))
                    usedUrl = mapped
                }
            }
            if (bmp == null && productUrl.isNotBlank()) {
                val og = fetchOgImage(productUrl)
                if (og.isNotBlank()) {
                    bmp = loadDisk(ctx, og) ?: downloadAndCache(ctx, og, refererFor(store, og))
                    if (bmp != null) { saveMapping(ctx, key, og); usedUrl = og }
                }
            }
            if (bmp == null && key.isNotBlank()) {
                if (searching.add(key)) {
                    try {
                        val found = searchThumb(name, brand)
                        if (found.isNotBlank()) {
                            bmp = loadDisk(ctx, found) ?: downloadAndCache(ctx, found, refererFor(store, found))
                            if (bmp != null) { saveMapping(ctx, key, found); usedUrl = found }
                        }
                        if (bmp == null) saveNegative(ctx, key)
                    } finally {
                        searching.remove(key)
                    }
                } else {
                    // 다른 스레드가 같은 상품(예: 같은 상품 3건)을 이미 검색 중이면
                    // 결과가 매핑 캐시에 올라올 때까지 잠깐 기다렸다가 같은 썸네일을 불러온다
                    var waited = 0
                    while (waited < 8000 && searching.contains(key)) {
                        try { Thread.sleep(250) } catch (e: InterruptedException) { break }
                        waited += 250
                    }
                    val m = cachedMapping(ctx, key)
                    if (m.isNotBlank()) {
                        bmp = loadDisk(ctx, m) ?: downloadAndCache(ctx, m, refererFor(store, m))
                        usedUrl = m
                    }
                }
            }
            if (bmp != null) {
                if (usedUrl.isNotBlank()) mem.put(usedUrl, bmp)
                val out = bmp
                main.post { if (view.tag == tag) view.setImageBitmap(out) }
            }
        }
    }

    // ---------- 검색 매핑 캐시 ----------

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun cachedMapping(ctx: Context, key: String): String {
        val v = prefs(ctx).getString("m|" + key, null) ?: return ""
        val i = v.indexOf('|')
        if (i <= 0) return ""
        val exp = v.substring(0, i).toLongOrNull() ?: return ""
        if (System.currentTimeMillis() > exp) return ""
        return v.substring(i + 1)
    }

    private fun negativeHit(ctx: Context, key: String): Boolean {
        val exp = prefs(ctx).getString("n|" + key, null)?.toLongOrNull() ?: return false
        return System.currentTimeMillis() < exp
    }

    private fun saveMapping(ctx: Context, key: String, url: String) {
        if (key.isBlank() || url.isBlank()) return
        try {
            prefs(ctx).edit()
                .putString("m|" + key, (System.currentTimeMillis() + POS_TTL_MS).toString() + "|" + url)
                .remove("n|" + key)
                .apply()
        } catch (e: Exception) { }
    }

    private fun saveNegative(ctx: Context, key: String) {
        if (key.isBlank()) return
        try {
            prefs(ctx).edit()
                .putString("n|" + key, (System.currentTimeMillis() + NEG_TTL_MS).toString())
                .apply()
        } catch (e: Exception) { }
    }

    /** v1.36: 상품명 키의 매핑·실패 기억을 지운다(썸네일 다시 찾기용). */
    private fun clearMapping(ctx: Context, key: String) {
        if (key.isBlank()) return
        try {
            prefs(ctx).edit().remove("m|" + key).remove("n|" + key).apply()
        } catch (e: Exception) { }
    }

    // ---------- 저장 직후 자동 검색 (v1.35 수기·영수증·수정) ----------

    /**
     * 저장 직후 백그라운드로 네이버 모바일 이미지 검색 폴백을 돌려 썸네일 매핑을 채운다.
     * 목록에 보이는 load()와 같은 검색 함수·같은 캐시를 쓰므로, 다음 화면 갱신 때 바로 썸네일이 뜬다.
     * 검색어에는 상품명·브랜드만 보낸다(개인정보 미전송).
     *
     * v1.36 force=true: 사용자가 '썸네일 다시 찾기'를 누른 경우.
     *  - 캐시된 매핑·실패 기억을 지우고 다시 검색한다.
     *  - 이전에 보여주던 썸네일(exclude)은 건너뛰고 다른 후보를 먼저 고른다(없으면 원래 결과 유지).
     */
    fun prefetch(
        context: Context, name: String, brand: String = "",
        imageUrl: String = "", productUrl: String = "", store: String = "",
        force: Boolean = false, onFound: (() -> Unit)? = null
    ) {
        val ctx = context.applicationContext
        if (!force && !ThumbSearch.needsAutoSearch(name, brand, imageUrl, productUrl)) return
        val key = ThumbSearch.productKey(name, brand)
        if (key.isBlank()) return
        val previous = cachedMapping(ctx, key)
        if (force) {
            clearMapping(ctx, key)
            searching.remove(key)
        } else {
            if (previous.isNotBlank()) return
            if (negativeHit(ctx, key)) return
        }
        if (!searching.add(key)) return
        pool.execute {
            var found = ""
            try {
                if (force && previous.isNotBlank()) {
                    found = searchThumb(name, brand, excludeThumb = previous)
                    // 다른 후보가 없으면 기존 썸네일이라도 유지한다
                    if (found.isBlank()) found = searchThumb(name, brand)
                } else {
                    found = searchThumb(name, brand)
                }
                if (found.isNotBlank()) saveMapping(ctx, key, found) else saveNegative(ctx, key)
            } catch (e: Exception) {
                if (found.isBlank()) saveNegative(ctx, key)
            } finally {
                searching.remove(key)
            }
            if (found.isNotBlank()) main.post { onFound?.invoke() }
        }
    }

    // ---------- 네트워크 ----------

    /** 상품명만으로 썸네일 검색. 네이버 모바일 이미지 검색 결과에서 상품명과 가장 잘 맞는 이미지를 고른다. */
    private fun searchThumb(name: String, brand: String, excludeThumb: String = ""): String {
        for (q in ThumbSearch.queryCandidates(name, brand)) {
            val html = fetchText(ThumbSearch.naverSearchUrl(q), maxBytes = 500_000) ?: continue
            val items = ThumbSearch.parseNaverItems(html)
            if (items.isEmpty()) continue
            val pick = ThumbSearch.pickBest(items, name, excludeThumb) ?: continue
            val thumb = ThumbSearch.resolveUrl(pick.thumb, "https://search.pstatic.net")
            if (thumb.isNotBlank()) return thumb
        }
        return ""
    }

    private fun fetchOgImage(pageUrl: String): String {
        val html = fetchText(pageUrl, maxBytes = 250_000, referer = originOf(pageUrl)) ?: return ""
        return ThumbSearch.resolveUrl(ThumbSearch.parseOgImage(html), pageUrl)
    }

    private fun fetchText(
        url: String, maxBytes: Int = 400_000, referer: String = ""
    ): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 7000
            conn.readTimeout = 8000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", ThumbSearch.MOBILE_UA)
            conn.setRequestProperty(
                "Accept",
                "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8"
            )
            conn.setRequestProperty("Accept-Language", "ko-KR,ko;q=0.9,en;q=0.8")
            if (referer.isNotBlank()) conn.setRequestProperty("Referer", referer)
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (out.size() < maxBytes) {
                    val n = input.read(buf, 0, minOf(buf.size, maxBytes - out.size()))
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
                String(out.toByteArray(), Charsets.UTF_8)
            }
        } catch (e: Exception) {
            null
        } finally {
            try { conn?.disconnect() } catch (e: Exception) { }
        }
    }

    private fun originOf(url: String): String = try {
        val u = URL(url)
        u.protocol + "://" + u.host + "/"
    } catch (e: Exception) { "" }

    /** CDN 이미지가 Referer 를 요구하는 경우가 있어 면세점 홈을 레퍼러로 붙인다. */
    private fun refererFor(store: String, url: String): String {
        val host = try { URL(url).host.lowercase() } catch (e: Exception) { "" }
        return when {
            host.contains("pstatic") || host.contains("naver") -> "https://m.search.naver.com/"
            host.contains("ssgdfs") || store.contains("신세계") -> "https://www.ssgdfs.com/"
            host.contains("lottedfs") || store.contains("롯데") -> "https://kor.lottedfs.com/"
            host.contains("shilladfs") || host.contains("shilla") || store.contains("신라") -> "https://www.shilladfs.com/"
            host.contains("hddfs") || store.contains("현대") -> "https://www.hddfs.com/"
            else -> ""
        }
    }

    private fun keyOf(url: String): String {
        val md = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return md.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun cacheFile(ctx: Context, url: String): File {
        val dir = File(ctx.cacheDir, "thumbs")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, keyOf(url) + ".img")
    }

    private fun loadDisk(ctx: Context, url: String): Bitmap? = try {
        val f = cacheFile(ctx, url)
        if (f.exists() && f.length() > 64) BitmapFactory.decodeFile(f.absolutePath) else null
    } catch (e: Exception) { null }

    private fun downloadAndCache(ctx: Context, url: String, referer: String = ""): Bitmap? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 7000
            conn.readTimeout = 7000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", ThumbSearch.MOBILE_UA)
            conn.setRequestProperty("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            conn.setRequestProperty("Accept-Language", "ko-KR,ko;q=0.9")
            if (referer.isNotBlank()) conn.setRequestProperty("Referer", referer)
            if (conn.responseCode !in 200..299) return null
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size > 4_000_000 || bytes.size < 64) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > 240 && bounds.outHeight / sample > 240) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            FileOutputStream(cacheFile(ctx, url)).use {
                bmp.compress(Bitmap.CompressFormat.JPEG, 82, it)
            }
            bmp
        } catch (e: Exception) {
            null
        } finally {
            try { conn?.disconnect() } catch (e: Exception) { }
        }
    }

    // ---------- 카테고리 그라디언트 배지 ----------

    private fun badge(category: String): Bitmap {
        val key = "badge:$category"
        badgeMem.get(key)?.let { return it }
        mem.get(key)?.let { return it }
        val size = 144
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val colors = ThumbCategory.gradient(category)
        val rect = RectF(0f, 0f, size.toFloat(), size.toFloat())

        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), colors[0], colors[1], Shader.TileMode.CLAMP)
        }
        c.drawRect(rect, bg)
        // 은은한 하이라이트
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(20, 255, 255, 255) }
        c.drawCircle(size * 0.84f, size * 0.12f, size * 0.44f, glow)
        c.drawCircle(size * 0.08f, size * 0.98f, size * 0.30f, glow)
        // 얇은 테두리
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 2.5f; color = Color.argb(44, 255, 255, 255)
        }
        c.drawRect(rect, border)

        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(236, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = 5.5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(236, 255, 255, 255)
            style = Paint.Style.FILL
        }
        drawIcon(c, ThumbCategory.iconKey(category), stroke, fill)
        badgeMem.put(key, bmp)
        return bmp
    }

    private fun drawIcon(c: Canvas, key: String, p: Paint, fill: Paint) {
        when (key) {
            ThumbCategory.BEAUTY -> {
                // 세럼 병 + 한 방울
                c.drawRoundRect(RectF(52f, 60f, 92f, 112f), 12f, 12f, p)
                c.drawLine(66f, 60f, 66f, 48f, p)
                c.drawLine(78f, 60f, 78f, 48f, p)
                c.drawRoundRect(RectF(60f, 34f, 84f, 48f), 6f, 6f, p)
                val drop = Path().apply {
                    moveTo(72f, 74f)
                    cubicTo(82f, 84f, 82f, 96f, 72f, 96f)
                    cubicTo(62f, 96f, 62f, 84f, 72f, 74f)
                    close()
                }
                c.drawPath(drop, fill)
            }
            ThumbCategory.PERFUME -> {
                // 향수 병 + 스프레이
                c.drawRoundRect(RectF(46f, 62f, 98f, 112f), 14f, 14f, p)
                c.drawRect(64f, 50f, 80f, 62f, p)
                c.drawRoundRect(RectF(60f, 34f, 84f, 50f), 6f, 6f, p)
                c.drawLine(84f, 40f, 102f, 30f, p)
                c.drawCircle(104f, 26f, 3.2f, fill)
            }
            ThumbCategory.LIQUOR -> {
                // 와인잔
                val bowl = Path().apply {
                    moveTo(46f, 34f); lineTo(98f, 34f); lineTo(98f, 42f)
                    cubicTo(98f, 62f, 86f, 74f, 72f, 74f)
                    cubicTo(58f, 74f, 46f, 62f, 46f, 42f)
                    close()
                }
                c.drawPath(bowl, p)
                c.drawLine(52f, 56f, 92f, 56f, p)
                c.drawLine(72f, 74f, 72f, 102f, p)
                c.drawLine(52f, 104f, 92f, 104f, p)
                c.drawLine(46f, 34f, 98f, 34f, p)
            }
            ThumbCategory.FASHION -> {
                // 쇼핑백
                val body = Path().apply {
                    moveTo(46f, 54f); lineTo(98f, 54f); lineTo(92f, 112f); lineTo(52f, 112f); close()
                }
                c.drawPath(body, p)
                val handle = Path().apply {
                    moveTo(58f, 54f); cubicTo(58f, 30f, 86f, 30f, 86f, 54f)
                }
                c.drawPath(handle, p)
            }
            ThumbCategory.ELECTRONICS -> {
                // 헤드폰
                c.drawArc(RectF(42f, 34f, 102f, 96f), 190f, 160f, false, p)
                c.drawRoundRect(RectF(38f, 72f, 54f, 104f), 7f, 7f, p)
                c.drawRoundRect(RectF(90f, 72f, 106f, 104f), 7f, 7f, p)
            }
            ThumbCategory.FOOD -> {
                // 영양제 캡슐
                c.save()
                c.rotate(-35f, 72f, 72f)
                c.drawRoundRect(RectF(42f, 54f, 102f, 90f), 18f, 18f, p)
                c.drawLine(72f, 54f, 72f, 90f, p)
                c.restore()
            }
            else -> {
                // 기본 쇼핑백
                val body = Path().apply {
                    moveTo(46f, 54f); lineTo(98f, 54f); lineTo(92f, 112f); lineTo(52f, 112f); close()
                }
                c.drawPath(body, p)
                val handle = Path().apply {
                    moveTo(58f, 54f); cubicTo(58f, 30f, 86f, 30f, 86f, 54f)
                }
                c.drawPath(handle, p)
            }
        }
    }
}
