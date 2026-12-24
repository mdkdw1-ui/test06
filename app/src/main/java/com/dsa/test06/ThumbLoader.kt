package com.dsa.test06

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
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

object ThumbLoader {
    private val mem = LruCache<String, Bitmap>(64)
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    fun load(view: ImageView, rawUrl: String, name: String, brand: String) {
        val url = normalizeUrl(rawUrl)
        val tag = url.ifBlank { "ph:$brand:$name" }
        view.tag = tag
        if (url.isBlank()) {
            view.setImageBitmap(placeholder(name, brand))
            return
        }
        mem.get(url)?.let { view.setImageBitmap(it); return }
        view.setImageBitmap(placeholder(name, brand))
        val ctx = view.context.applicationContext
        pool.execute {
            val bmp = loadDisk(ctx, url) ?: downloadAndCache(ctx, url)
            if (bmp != null) {
                mem.put(url, bmp)
                main.post {
                    if (view.tag == tag) view.setImageBitmap(bmp)
                }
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

    private fun placeholder(name: String, brand: String): Bitmap {
        val key = "ph:$brand:$name"
        mem.get(key)?.let { return it }
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val text = (brand + " " + name).lowercase()
        val (bg, label) = when {
            Regex("향수|perfume|cologne|edp|edt").containsMatchIn(text) -> "#EDE9FE" to "향"
            Regex("위스키|와인|샴페인|whisky|wine|700ml").containsMatchIn(text) -> "#FEF3C7" to "주"
            Regex("세럼|크림|쿠션|립|토너|로션|serum|cream").containsMatchIn(text) -> "#FCE7F3" to "뷰"
            Regex("선글라스|지갑|가방|벨트|스카프").containsMatchIn(text) -> "#E0F2FE" to "패"
            Regex("헤드폰|이어폰|워치|비타민|홍삼").containsMatchIn(text) -> "#E2E8F0" to "기"
            else -> "#E2E8F0" to (brand.ifBlank { name }.trim().take(1).ifBlank { "면" })
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(bg) }
        c.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), 18f, 18f, paint)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#13294B")
            textSize = 46f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val y = size / 2f - (tp.descent() + tp.ascent()) / 2f
        c.drawText(label, size / 2f, y, tp)
        mem.put(key, bmp)
        return bmp
    }
}
