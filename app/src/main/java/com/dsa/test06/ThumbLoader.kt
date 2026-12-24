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
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * 상품 썸네일.
 *  - imageUrl 이 있으면 내려받아 메모리/디스크 캐시에 담아 보여준다 (이전 정리 후 다시 쓰는 401 등은 배지로 폴백).
 *  - 이미지가 없으면 예전 회색 네모 "전" 대신 카테고리별 그라디언트 + 벡터 아이콘 배지를 그린다.
 */
object ThumbLoader {
    private val mem = LruCache<String, Bitmap>(64)
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    fun load(view: ImageView, rawUrl: String, name: String, brand: String) {
        val url = normalizeUrl(rawUrl)
        val tag = url.ifBlank { "badge:" + ThumbCategory.classify(name, brand) }
        view.tag = tag
        if (url.isBlank()) {
            view.setImageBitmap(badge(ThumbCategory.classify(name, brand)))
            return
        }
        mem.get(url)?.let { view.setImageBitmap(it); return }
        view.setImageBitmap(badge(ThumbCategory.classify(name, brand)))
        val ctx = view.context.applicationContext
        pool.execute {
            val bmp = loadDisk(ctx, url) ?: downloadAndCache(ctx, url)
            if (bmp != null) {
                mem.put(url, bmp)
                main.post { if (view.tag == tag) view.setImageBitmap(bmp) }
            }
        }
    }

    private fun normalizeUrl(raw: String): String {
        val t = raw.trim()
        if (t.isBlank()) return ""
        return when {
            t.startsWith("https://") || t.startsWith("http://") -> t
            t.startsWith("//") -> "https:$t"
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

    private fun downloadAndCache(ctx: Context, url: String): Bitmap? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 7000
            conn.readTimeout = 7000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")
            if (conn.responseCode !in 200..299) return null
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size > 4_000_000 || bytes.size < 64) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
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
            conn?.disconnect()
        }
    }

    // ---------- 카테고리 그라디언트 배지 ----------

    private fun badge(category: String): Bitmap {
        val key = "badge:$category"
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
        mem.put(key, bmp)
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
