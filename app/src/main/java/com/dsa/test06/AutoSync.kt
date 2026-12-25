package com.dsa.test06

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import org.json.JSONTokener
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object AutoSync {
    val stores = listOf(
        // 롯데는 PC 시작 주소(kor.lottedfs.com)가 모바일 WebView에서 리다이렉트 루프를 타므로
        // 리다이렉트 없는 모바일 직접 주소를 쓴다 (OrderTabs.LOTTE_HOME_URL · 1홉 200).
        "롯데면세점" to OrderTabs.LOTTE_HOME_URL,
        // 신라는 주문내역 URL 이 확인돼 있다 (홈 www.shilladfs.com 은 모바일에서 영문 홈으로 302).
        "신라면세점" to OrderTabs.SHILLA_ORDER_URL,
        "신세계면세점" to "https://www.ssgdfs.com",
        "현대면세점" to "https://www.hddfs.com"
    )

    private const val PREF = "auto_sync"
    // 로그인 저장 뒤 오늘의 주문내역을 바로 읽기 시작할 주소 (2026-12-25 확인)
    val defaultOrderUrls = OrderTabs.defaultOrderUrls
    private val running = AtomicBoolean(false)
    private val handler = Handler(Looper.getMainLooper())

    fun isRunning(): Boolean = running.get()

    fun saveOrderUrl(context: Context, personId: String, store: String, url: String?) {
        if (url.isNullOrBlank()) return
        val lower = url.lowercase()
        if (lower.contains("login") || lower.contains("signin")) return
        // v1.28: 고객센터·인도장 안내(csContents 등)는 주문내역 URL로 저장하지 않는다
        if (OrderTabs.isGuideUrl(url)) return
        if (store == "롯데면세점" && !OrderTabs.isLotteOrderUrl(url)) return
        if (store == "신세계면세점" && !OrderTabs.isShinsegaeOrderUrl(url)) return
        if (store == "신라면세점" && !OrderTabs.isShillaOrderUrl(url)) return
        if (!OrderTabs.isOrderPageUrl(store, url)) return
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("order_url|$personId|$store", url)
            .apply()
    }

    private fun getStartUrl(context: Context, personId: String, store: String, fallback: String): String {
        val saved = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString("order_url|$personId|$store", null)
            ?.takeIf { it.startsWith("http") }
        if (store == "롯데면세점") {
            // 예전 PC 주소·/kr 게이트웨이(리다이렉트 루프)가 저장돼 있을 수 있어 모바일 주문내역 주소만 쓴다.
            val safe = OrderTabs.safeLotteUrl(saved)
            return if (safe != null && OrderTabs.isLotteOrderUrl(safe)) safe else fallback
        }
        // 안내페이지·로그인 주소가 저장돼 있으면 버리고 기본 주문내역 주소를 쓴다
        return if (saved != null && OrderTabs.isOrderPageUrl(store, saved)) saved else fallback
    }

    fun scheduleDaily(context: Context) {
        try {
            val req = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.DAYS)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork("daily_dutyfree_sync", ExistingPeriodicWorkPolicy.KEEP, req)
        } catch (e: Exception) { }
    }

    fun lastSyncMs(context: Context): Long =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getLong("last", 0L)

    fun lastReport(context: Context): String =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("report", "") ?: ""

    /** 마지막 파싱/동기화 진단 로그 (메인 화면 '진단 로그 보기'에서 복사 가능) */
    fun saveDiag(context: Context, text: String) {
        try {
            context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString("diag", text)
                .putLong("diag_at", System.currentTimeMillis())
                .apply()
        } catch (e: Exception) { }
    }

    fun lastDiag(context: Context): String {
        val p = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val d = p.getString("diag", "") ?: ""
        val at = p.getLong("diag_at", 0L)
        if (d.isBlank()) return "아직 진단 로그가 없습니다. 로그인 가져오기나 동기화를 한 번 실행해 주세요."
        val head = if (at > 0) "[" + SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(Date(at)) + "] " else ""
        return head + d
    }

    fun savedSessionSummary(context: Context): String {
        val list = mutableListOf<String>()
        for (p in Profiles.loadProfiles(context)) {
            val s = stores.filter { PersonSessions.hasSession(context, p.id, it.first) }
                .map { it.first.removeSuffix("면세점") }
            if (s.isNotEmpty()) list.add("${p.name}(${s.joinToString(",")})")
        }
        return if (list.isEmpty()) "저장된 로그인 없음" else list.joinToString(" · ")
    }

    fun statusText(context: Context): String {
        val p = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val last = p.getLong("last", 0L)
        val expired = p.getString("expired", "") ?: ""
        val msg = p.getString("msg", "") ?: ""
        val sb = StringBuilder()
        if (running.get()) {
            sb.append("동기화 진행 중... · ").append(savedSessionSummary(context))
            return sb.toString()
        }
        if (last > 0) {
            sb.append("동기화: ")
                .append(SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(Date(last)))
            if (msg.isNotBlank()) sb.append(" · ").append(msg)
        } else {
            sb.append("동기화: 아직 실행 전")
        }
        sb.append("  |  ").append(savedSessionSummary(context))
        // 면세점별 성공/실패/건수 요약 (진단 줄은 빼고)
        val report = p.getString("report", "") ?: ""
        val summary = report.lines()
            .filter { it.isNotBlank() && !it.trimStart().startsWith("진단") }
            .take(6)
            .joinToString(" · ")
        if (summary.isNotBlank()) sb.append("\n").append(summary)
        if (expired.isNotBlank()) sb.append("\n⚠ 로그인 만료: ").append(expired).append(" — 다시 로그인하세요")
        return sb.toString()
    }

    /** 앱 실행 시: 10분 넘었으면 자동 확인 (force=true면 즉시 실행) */
    fun syncOnLaunch(context: Context, force: Boolean = false, onDone: (() -> Unit)? = null) {
        if (!force && System.currentTimeMillis() - lastSyncMs(context) < 10 * 60 * 1000L) {
            onDone?.invoke(); return
        }
        syncAll(context, onDone)
    }

    fun syncAll(context: Context, onDone: (() -> Unit)? = null) {
        val app = context.applicationContext
        if (!running.compareAndSet(false, true)) { onDone?.invoke(); return }
        val combos = mutableListOf<Triple<Profile, String, String>>()
        for (profile in Profiles.loadProfiles(app)) {
            for ((store, url) in stores) {
                if (PersonSessions.hasSession(app, profile.id, store)) {
                    combos.add(Triple(profile, store, url))
                }
            }
        }
        if (combos.isEmpty()) {
            running.set(false)
            saveStatus(app, "로그인 저장된 면세점 없음", "", "먼저 사람 칩을 고른 뒤 [면세점 로그인]으로 한 번 로그인해 주세요.")
            handler.post { onDone?.invoke() }
            return
        }
        var added = 0; var updated = 0
        val expired = mutableListOf<String>()
        val lines = mutableListOf<String>()
        var idx = 0
        fun next() {
            if (idx >= combos.size) {
                running.set(false)
                val msg = "새 ${added}건 · 갱신 ${updated}건"
                saveStatus(app, msg, expired.joinToString(", "), lines.joinToString("\n"))
                if (expired.isNotEmpty()) notifyExpired(app, expired)
                handler.post { onDone?.invoke() }
                return
            }
            val (profile, store, homeUrl) = combos[idx++]
            val startUrl = getStartUrl(app, profile.id, store, defaultOrderUrls[store] ?: homeUrl)
            syncOne(app, profile, store, startUrl) { result, a, u, note ->
                added += a; updated += u
                val label = OrderTabs.resultLabel(result, a, u)
                lines.add("${profile.name} · $store: $label" + if (note.isNotBlank()) "\n  $note" else "")
                if (result == "expired") expired.add("${profile.name} $store")
                next()
            }
        }
        handler.post { next() }
    }

    private fun saveStatus(context: Context, msg: String, expired: String, report: String) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putLong("last", System.currentTimeMillis())
            .putString("msg", msg)
            .putString("expired", expired)
            .putString("report", report)
            .apply()
    }

    private fun notifyExpired(context: Context, expired: List<String>) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel("sync", "면세점 자동 동기화", NotificationManager.IMPORTANCE_DEFAULT)
                )
            }
            val intent = Intent(context, MainActivity::class.java)
            val pi = PendingIntent.getActivity(
                context, 1, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(context, "sync")
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("면세점 로그인 만료")
                .setContentText(expired.joinToString(", ") + " 다시 로그인해 주세요")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(1001, n)
        } catch (e: Exception) { }
    }

    private val orderLinkTexts = listOf(
        "주문/인도내역", "주문·인도내역", "주문인도내역", "인도내역",
        "주문내역", "주문·취소내역", "주문/취소내역", "주문취소내역",
        "구매내역", "쇼핑내역", "주문조회", "주문/배송조회", "교환권 조회", "교환권"
    )
    private val myLinkTexts = listOf("마이롯데", "마이신라", "마이현대", "마이페이지", "마이쇼핑", "MY")

    @SuppressLint("SetJavaScriptEnabled")
    private fun syncOne(
        context: Context, profile: Profile, store: String, url: String,
        done: (String, Int, Int, String) -> Unit
    ) {
        var finished = false
        var navCount = 0
        var lastNav = ""
        var lastSeenUrl = url
        var extracting = false
        var loginSeen = 0
        val tabQueue = ArrayDeque<String>()
        val collectedItems = mutableListOf<Purchase>()
        var currentTab = ""
        var tabsFound = false
        val tabCounts = mutableMapOf<String, Int>()
        val diag = mutableListOf<String>()
        var tabRetry = 0
        // 신세계 4개 URL 직접 순회 상태
        val pageQueue = ArrayDeque<OrderTabs.PageSpec>()
        var pageSpec: OrderTabs.PageSpec? = null
        var pageGen = 0
        var awaitingPage = false
        // v1.28: 직접 URL 순회 중 주문내역을 벗어나는 이동(롯데 csContents 등) 차단·복귀 상태
        var currentSpecUrl = ""
        var lastOrderUrl = ""
        var escapedRecoveredGen = -1
        var skipExpandGen = -1
        var extractScheduled = false
        // v1.29: '총 0건' 명시 페이지 집계(실제 0건 vs 인식 실패 구분) · 이탈 차단 중복 축약
        var pagesVisited = 0
        var pagesZero = 0
        val blockCounts = LinkedHashMap<String, Int>()
        fun tabCountText(): String =
            if (!tabsFound) "" else tabCounts.entries.joinToString(" · ") { it.key + " " + it.value + "건" }
        lateinit var web: WebView
        // 지금 읽어야 하는 주문내역(spec) 화면 URL인지 (쿼리·해시 변경은 같은 화면으로 본다)
        fun isExpectedOrderUrl(u: String): Boolean {
            if (u.isBlank() || isLoginUrl(u) || OrderTabs.isGuideUrl(u)) return false
            if (!OrderTabs.isOrderPageUrl(store, u)) return false
            val exp = currentSpecUrl.substringBefore('#').substringBefore('?').trimEnd('/')
            val base = u.substringBefore('#').substringBefore('?').trimEnd('/')
            return exp.isBlank() || base.equals(exp, ignoreCase = true) || base.startsWith(exp, ignoreCase = true)
        }
        fun urlShort(u: String): String = u.substringAfter("://").take(64)
        // v1.29: 이탈 차단은 같은 대상 URL을 1회만 자세히 찍고(프레임·현재 URL 포함) 나머지는 카운트로 축약
        fun noteBlocked(mainFrame: Boolean, currentUrl: String, target: String) {
            val key = target.substringBefore('#').substringBefore('?').trimEnd('/')
            val n = (blockCounts[key] ?: 0) + 1
            blockCounts[key] = n
            if (n == 1) {
                diag.add((pageSpec?.id ?: "") + " 이탈 차단(mainFrame=" + mainFrame +
                    " · 현재 " + urlShort(currentUrl) + " → " + urlShort(target) + ")")
            }
        }
        fun flushBlocks() {
            val extra = blockCounts.values.sum() - blockCounts.size
            if (extra > 0) {
                diag.add("이탈 차단 반복 +" + extra + "회(" +
                    blockCounts.entries.filter { it.value > 1 }
                        .joinToString(", ") { urlShort(it.key) + "×" + it.value } + ")")
            }
        }

        var timeoutRunnable: Runnable? = null
        var lotteLoopRecovered = false

        fun finish(result: String, a: Int = 0, u: Int = 0, note: String = "") {
            if (finished) return
            finished = true
            try { timeoutRunnable?.let { handler.removeCallbacks(it) } } catch (e: Exception) { }
            try {
                val liveUrl = web.url ?: lastSeenUrl
                PersonSessions.capture(context, profile.id, store, liveUrl)
                // 안내페이지가 저장 주문내역 URL로 남지 않도록 실제 주문내역 URL만 저장한다
                // 롯데는 다음 동기화도 항상 인터넷면세점 주문내역에서 시작하게 한다(2개 URL 직접 순회는 그대로)
                val orderUrl = if (store == "롯데면세점") OrderTabs.lottePages[0].url
                    else if (OrderTabs.isOrderPageUrl(store, liveUrl)) liveUrl else lastOrderUrl
                if (result == "ok" || result == "zero") saveOrderUrl(context, profile.id, store, orderUrl)
            } catch (e: Exception) { }
            if (result == "expired") {
                // v1.34: 만료는 finishCollect 를 거치지 않아 진단이 남지 않았다 — 어느 화면에서 만료로 판정했는지 남긴다
                try {
                    val where = if (lastSeenUrl.isNotBlank()) lastSeenUrl else url
                    saveDiag(context, "[${profile.name} · $store] 로그인 만료 감지 · " + where.take(120) +
                        (if (diag.isNotEmpty()) "\n" + diag.joinToString("\n") else ""))
                } catch (e: Exception) { }
            }
            awaitingPage = false
            try { web.stopLoading(); web.destroy() } catch (e: Exception) { }
            done(result, a, u, note)
        }

        val tr = Runnable {
            val shortUrl = lastSeenUrl.take(70)
            finish(if (loginSeen > 0) "expired" else "timeout", note = "중단 URL: $shortUrl")
        }
        timeoutRunnable = tr
        // 면세점당 최대 150초 (탭 4개 x 기간 확장 포함)
        handler.postDelayed(tr, 150000)

        fun finishCollect() {
            flushBlocks()
            val diagText = diag.joinToString(" / ")
            saveDiag(context, "[${profile.name} · $store] " +
                (if (tabCountText().isNotBlank()) tabCountText() + "\n" else "") + diag.joinToString("\n"))
            if (collectedItems.isEmpty()) {
                // 확인 URL은 안내 페이지가 아니라 마지막으로 본 실제 주문내역 URL을 적는다
                val shownUrl = if (lastOrderUrl.isNotBlank() &&
                    (lastSeenUrl.isBlank() || !OrderTabs.isOrderPageUrl(store, lastSeenUrl))) lastOrderUrl else lastSeenUrl
                // v1.29: 방문한 모든 주문내역이 "총 0건"을 명시하면 인식 실패가 아니라 실제 0건(정상)
                val res = OrderTabs.finalResult(0, pagesVisited, pagesZero)
                if (res == "zero") {
                    finish("zero", note = tabCountText() + " · 실제 0건(정상) 확인 URL: ${shownUrl.take(70)}" +
                        if (diagText.isNotBlank()) "\n  진단: $diagText" else "")
                    return
                }
                finish("empty", note = tabCountText() + " 확인 URL: ${shownUrl.take(70)}" +
                    if (diagText.isNotBlank()) "\n  진단: $diagText" else "")
                return
            }
            val (a, u) = merge(context, profile.name, store, collectedItems.toList())
            finish("ok", a, u, note = tabCountText() +
                if (diagText.isNotBlank()) "\n  진단: $diagText" else "")
        }

        lateinit var nextTabFn: () -> Unit

        lateinit var clickCurrentTab: () -> Unit

        fun readCurrentTab() {
            scrollStep(web, 0) {
                readPage(web, store, currentTab) { items, pageDiag, blocked, zeroHint ->
                    if (pageDiag.isNotBlank()) diag.add(pageDiag)
                    if (blocked) {
                        // 안내 페이지(고객센터 등)는 주문 카드로 읽지 않는다
                        if (currentTab.isNotBlank()) tabCounts[currentTab] = 0
                        if (currentTab.isBlank()) { tabQueue.clear(); finishCollect() } else nextTabFn()
                        return@readPage
                    }
                    if (currentTab.isNotBlank()) tabCounts[currentTab] = OrderTabs.validCount(items)
                    OrderTabs.mergeCollected(collectedItems, items)
                    pagesVisited++
                    if (items.isEmpty() && zeroHint) pagesZero++
                    // 탭 전환/AJAX가 늦어 0건이면 탭을 다시 눌러 한 번 더 읽는다
                    // (화면이 '총 0건'을 명시했으면 실제 0건이므로 재시도하지 않는다)
                    if (items.isEmpty() && currentTab.isNotBlank() && tabRetry < 1 && !zeroHint) {
                        tabRetry++
                        diag.add(currentTab + " 0건이라 재시도")
                        handler.postDelayed({ clickCurrentTab() }, 1200)
                        return@readPage
                    }
                    if (currentTab.isBlank()) {
                        tabQueue.clear()
                        finishCollect()
                    } else {
                        if (items.isEmpty() && zeroHint) diag.add(currentTab + " 실제 0건(정상)")
                        nextTabFn()
                    }
                }
            }
        }


        nextTabFn = nextTab@{
            if (finished) return@nextTab
            if (tabQueue.isEmpty()) {
                if (!tabsFound && collectedItems.isEmpty()) {
                    currentTab = ""
                    readCurrentTab()
                } else {
                    finishCollect()
                }
                return@nextTab
            }
            currentTab = tabQueue.removeFirst()
            tabRetry = 0
            clickCurrentTab()
        }

        // stage 0: 탭 클릭 -> 기간 전체 확장+조회 -> stage 1: 탭 다시 클릭 후 읽기
        // (기간 조회가 기본 탭으로 되돌리거나 탭 전환이 기간을 3개월로 되돌리는 화면 대응)
        var clickStage = 0
        clickCurrentTab = clickTab@{
            if (finished) return@clickTab
            web.evaluateJavascript(OrderTabs.clickTabJs(currentTab)) { raw ->
                if (finished) return@evaluateJavascript
                val obj = try {
                    val str = JSONTokener(raw ?: "\"\"").nextValue() as? String ?: ""
                    JSONObject(str)
                } catch (e: Exception) { JSONObject() }
                val found = obj.optBoolean("found")
                val tabText = obj.optString("text")
                val href = obj.optString("href")
                if (clickStage == 0) diag.add(currentTab + "탭 " + if (found) "찾음(" + tabText + ")" else "못찾음")
                if (found) {
                    tabsFound = true
                    val cur = web.url ?: ""
                    val direct = href.startsWith("http") && href != cur &&
                        (href.contains("order", true) || href.contains("mypage", true))
                    if (direct && clickStage == 0) diag.add(currentTab + " 링크 직접 이동")
                    if (direct) web.loadUrl(href)
                    handler.postDelayed({
                        if (finished) return@postDelayed
                        if (clickStage == 0) {
                            clickStage = 1
                            web.evaluateJavascript(OrderTabs.expandPeriodJs()) { praw ->
                                val pobj = try {
                                    val s = JSONTokener(praw ?: "\"\"").nextValue() as? String ?: ""
                                    JSONObject(s)
                                } catch (e: Exception) { JSONObject() }
                                val clicked = pobj.optString("clicked")
                                val el = pobj.optString("clickedEl")
                                val elNote = if (el.isNotBlank()) " ← " + el else ""
                                if (clicked.isNotBlank()) diag.add(currentTab + " 기간확장(" + clicked + elNote + ")")
                            }
                            handler.postDelayed({ if (!finished) clickCurrentTab() }, 2800)
                        } else {
                            clickStage = 0
                            AjaxWaiter.wait(web, handler, maxMs = 2600, initialDelayMs = 500) {
                                if (!finished) readCurrentTab()
                            }
                        }
                    }, if (direct) 3500 else 2200)
                } else if (clickStage == 1) {
                    clickStage = 0
                    handler.postDelayed({
                        if (!finished) AjaxWaiter.wait(web, handler, maxMs = 2200, initialDelayMs = 400) {
                            if (!finished) readCurrentTab()
                        }
                    }, 800)
                } else if (tabRetry < 1) {
                    tabRetry++
                    handler.postDelayed({ clickCurrentTab() }, 1800)
                } else {
                    tabCounts[currentTab] = 0
                    handler.postDelayed({ nextTabFn() }, 300)
                }
            }
        }

        // ---- 직접 URL 순회(신세계 4개 URL · 롯데 온라인/지점 2개 URL) ----
        lateinit var nextPageFn: () -> Unit
        lateinit var onPageReady: (Int) -> Unit
        lateinit var recoverToSpec: (Int) -> Unit
        // 안내 페이지(csContents 등)로 이탈하면 주문내역 URL로 1회 복귀하고, 이탈 없이 다시 읽는다
        recoverToSpec = { gen ->
            if (!finished && gen == pageGen && currentSpecUrl.isNotBlank() && escapedRecoveredGen != gen) {
                escapedRecoveredGen = gen
                skipExpandGen = gen
                awaitingPage = true
                try { web.stopLoading() } catch (e: Exception) { }
                handler.postDelayed({
                    if (!finished && gen == pageGen) {
                        web.loadUrl(currentSpecUrl)
                        handler.postDelayed({
                            if (awaitingPage && gen == pageGen && !finished) {
                                awaitingPage = false
                                onPageReady(gen)
                            }
                        }, 6500)
                    }
                }, 150)
            }
        }
        nextPageFn = {
            if (!finished) {
                if (pageQueue.isEmpty()) {
                    currentTab = ""
                    finishCollect()
                } else {
                    val spec = pageQueue.removeFirst()
                    pageSpec = spec
                    currentTab = spec.id
                    tabRetry = 0
                    currentSpecUrl = spec.url
                    val gen = ++pageGen
                    val cur = web.url ?: ""
                    if (isExpectedOrderUrl(cur)) {
                        // 이미 읽어야 할 주문내역 주소의 화면이면 다시 불러오지 않고 바로 읽는다
                        handler.postDelayed({ if (gen == pageGen && !finished) onPageReady(gen) }, 700)
                    } else {
                        awaitingPage = true
                        web.loadUrl(spec.url)
                        // onPageFinished가 오지 않는 경우를 대비한 안전장치
                        handler.postDelayed({
                            if (awaitingPage && gen == pageGen && !finished) {
                                awaitingPage = false
                                onPageReady(gen)
                            }
                        }, 6500)
                    }
                }
            }
        }
        onPageReady = { gen ->
            if (!finished && gen == pageGen) {
                val cur = web.url ?: ""
                val id = pageSpec?.id ?: ""
                if (isLoginUrl(cur)) {
                    loginSeen++
                    finish("expired", note = OrderTabs.expiredLoginNote(cur))
                } else if (currentSpecUrl.isNotBlank() && !isExpectedOrderUrl(cur)) {
                    // 안내 페이지(csContents 등)로 넘어간 상태 → 파싱하지 않고 주문내역으로 복귀
                    diag.add(id + " 주문내역 아님(" + urlShort(cur) + ") → 차단·복귀")
                    if (escapedRecoveredGen != gen) {
                        recoverToSpec(gen)
                    } else {
                        if (currentTab.isNotBlank()) tabCounts[currentTab] = 0
                        handler.postDelayed({ if (!finished && gen == pageGen) nextPageFn() }, 300)
                    }
                } else {
                    handler.postDelayed({
                        if (!finished && gen == pageGen) {
                            val beforeUrl = web.url ?: ""
                            if (skipExpandGen == gen) {
                                diag.add(id + " 기간확장 생략(복귀 직후) · URL " + urlShort(beforeUrl))
                            } else {
                                web.evaluateJavascript(OrderTabs.expandPeriodJs()) { praw ->
                                    val pobj = try {
                                        val s = JSONTokener(praw ?: "\"\"").nextValue() as? String ?: ""
                                        JSONObject(s)
                                    } catch (e: Exception) { JSONObject() }
                                    val clicked = pobj.optString("clicked")
                                    val el = pobj.optString("clickedEl")
                                    val elNote = if (el.isNotBlank()) " ← " + el else ""
                                    diag.add(id + " 기간확장(" + clicked.ifBlank { "없음" } + elNote + ")")
                                    diag.add(id + " 기간확장 전 URL " + urlShort(beforeUrl))
                                }
                            }
                            // 6개월 라디오 클릭/해시 변경 뒤 AJAX 목록이 그려질 때까지 기다렸다가 읽는다
                            handler.postDelayed({
                                if (!finished && gen == pageGen) {
                                    val afterUrl = web.url ?: ""
                                    if (skipExpandGen != gen) diag.add(id + " 기간확장 후 URL " + urlShort(afterUrl))
                                    if (currentSpecUrl.isNotBlank() && !isExpectedOrderUrl(afterUrl) && !isLoginUrl(afterUrl)) {
                                        diag.add(id + " 주문내역 이탈(" + urlShort(afterUrl) + ") → 안내페이지 파싱 금지·재로드")
                                        if (escapedRecoveredGen != gen) {
                                            recoverToSpec(gen)
                                        } else {
                                            if (currentTab.isNotBlank()) tabCounts[currentTab] = 0
                                            nextPageFn()
                                        }
                                    } else {
                                        AjaxWaiter.wait(web, handler, maxMs = 3200, initialDelayMs = 700) {
                                            if (!finished && gen == pageGen) {
                                                val nowUrl = web.url ?: ""
                                                if (currentSpecUrl.isNotBlank() && !isExpectedOrderUrl(nowUrl) && !isLoginUrl(nowUrl)) {
                                                    diag.add(id + " 읽기 직전 이탈(" + urlShort(nowUrl) + ") → 재로드")
                                                    if (escapedRecoveredGen != gen) {
                                                        recoverToSpec(gen)
                                                    } else {
                                                        if (currentTab.isNotBlank()) tabCounts[currentTab] = 0
                                                        nextPageFn()
                                                    }
                                                } else {
                                                    val readNow: () -> Unit = {
                                                        scrollStep(web, 0) {
                                                            if (!finished && gen == pageGen) {
                                                                readPage(web, store, currentTab) { items, pageDiag, blocked, zeroHint ->
                                                                    if (!finished && gen == pageGen) {
                                                                        if (pageDiag.isNotBlank()) diag.add(pageDiag)
                                                                        if (blocked) {
                                                                            diag.add(id + " 안내페이지 차단 → 주문 카드로 읽지 않음")
                                                                            if (currentTab.isNotBlank()) tabCounts[currentTab] = 0
                                                                            if (escapedRecoveredGen != gen) recoverToSpec(gen) else nextPageFn()
                                                                            return@readPage
                                                                        }
                                                                        if (currentTab.isNotBlank()) tabCounts[currentTab] = OrderTabs.validCount(items)
                                                                        OrderTabs.mergeCollected(collectedItems, items)
                                                                        pagesVisited++
                                                                        if (items.isEmpty() && zeroHint) pagesZero++
                                                                        // 화면이 '총 0건'을 명시하면 실제 0건이므로 재시도·재로드 없이 다음 페이지로
                                                                        if (items.isEmpty() && tabRetry < 1 && !zeroHint) {
                                                                            tabRetry++
                                                                            diag.add(currentTab + " 0건이라 재시도")
                                                                            handler.postDelayed({ if (!finished) onPageReady(gen) }, 1200)
                                                                        } else {
                                                                            if (items.isEmpty() && zeroHint) diag.add(currentTab + " 실제 0건(정상)")
                                                                            nextPageFn()
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                    // v1.32: 롯데는 읽기 전에 접힌 아코디언을 안전하게 펼쳐 지연 상세(dd)를 먼저 채운다
                                                    if (store == "롯데면세점") {
                                                        AccordionExpander.expand(web, handler,
                                                            cancelled = { finished || gen != pageGen }
                                                        ) { note ->
                                                            if (!finished && gen == pageGen) {
                                                                diag.add(id + " " + note)
                                                                readNow()
                                                            }
                                                        }
                                                    } else readNow()
                                                }
                                            }
                                        }
                                    }
                                }
                            }, 1400)
                        }
                    }, 600)
                }
            }
        }

        fun extract() {
            if (extracting || finished) return
            extracting = true
            collectedItems.clear()
            tabQueue.clear()
            tabsFound = false
            tabCounts.clear()
            diag.clear()
            pageQueue.clear()
            pageSpec = null
            currentSpecUrl = ""
            escapedRecoveredGen = -1
            skipExpandGen = -1
            val directPages = OrderTabs.pagesFor(store)
            if (directPages.isNotEmpty()) {
                // 탭 클릭에 기대지 않고 확인한 주문내역 URL을 순서대로 직접 읽는다
                // (신세계 4개 URL, 롯데 온라인·오프라인 지점 2개 URL)
                pageQueue.addAll(directPages)
                tabsFound = true
                diag.add("$store " + directPages.size + "개 URL 직접 순회")
                nextPageFn()
                return
            }
            // 기간을 전체로 넓힌 뒤 화면에 실제로 있는 탭만 골라 읽는다
            // (신세계: 온라인몰/출국장/입국장/오프라인 지점, 기본 기간 3개월)
            val beforeUrl = web.url ?: ""
            diag.add("기간확장 전 URL " + urlShort(beforeUrl))
            web.evaluateJavascript(OrderTabs.expandPeriodJs()) { praw ->
                val pobj = try {
                    val s = JSONTokener(praw ?: "\"\"").nextValue() as? String ?: ""
                    JSONObject(s)
                } catch (e: Exception) { JSONObject() }
                val clicked = pobj.optString("clicked")
                val el = pobj.optString("clickedEl")
                val elNote = if (el.isNotBlank()) " ← " + el else ""
                diag.add("기간확장(" + clicked.ifBlank { "없음" } + elNote + ")")
            }
            handler.postDelayed({
                if (finished) return@postDelayed
                diag.add("기간확장 후 URL " + urlShort(web.url ?: ""))
                web.evaluateJavascript(OrderTabs.probeTabsJs()) { raw ->
                    if (finished) return@evaluateJavascript
                    val obj = try {
                        val s = JSONTokener(raw ?: "\"\"").nextValue() as? String ?: ""
                        JSONObject(s)
                    } catch (e: Exception) { JSONObject() }
                    val found = mutableSetOf<String>()
                    obj.optJSONArray("tabs")?.let { arr ->
                        for (i in 0 until arr.length()) found.add(arr.optString(i))
                    }
                    tabQueue.addAll(OrderTabs.channels.filter { it in found })
                    tabsFound = tabQueue.isNotEmpty()
                    diag.add("탭탐지 " + if (found.isEmpty()) "없음" else found.joinToString(","))
                    nextTabFn()
                }
            }, 3500)
        }

        fun probe() {
            if (finished || extracting) return
            val js = "(function(){try{" +
                "var t=document.body?document.body.innerText:'';" +
                "var links=[];var els=document.querySelectorAll('a,button');" +
                "for(var i=0;i<els.length&&links.length<400;i++){var e=els[i];" +
                "var txt=(e.innerText||e.textContent||'').replace(/\\s+/g,' ').trim();" +
                "if(txt)links.push({t:txt.slice(0,40),h:e.href||''});}" +
                "var pw=!!document.querySelector('input[type=password]');" +
                "return JSON.stringify({url:location.href,text:t.slice(0,15000),links:links,pw:pw});" +
                "}catch(e){return JSON.stringify({url:location.href,text:'',links:[],pw:false});}})()"
            web.evaluateJavascript(js) { raw ->
                if (finished || extracting) return@evaluateJavascript
                val json = try {
                    val s = JSONTokener(raw ?: "\"\"").nextValue() as? String ?: ""
                    JSONObject(s)
                } catch (e: Exception) { return@evaluateJavascript }
                val cur = json.optString("url")
                if (cur.isNotBlank()) lastSeenUrl = cur
                if (OrderTabs.isOrderPageUrl(store, cur)) lastOrderUrl = cur
                val text = json.optString("text")
                val lower = cur.lowercase()
                // v1.28: 롯데 고객센터·인도장 안내(csContents 등) 페이지는 주문내역으로 오인하지 않는다
                if (OrderTabs.isGuideUrl(cur) || OrderTabs.isGuidePageHead(text)) {
                    return@evaluateJavascript
                }
                val links = mutableListOf<Pair<String, String>>()
                json.optJSONArray("links")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        links.add(o.optString("t") to o.optString("h"))
                    }
                }
                val loginPage = json.optBoolean("pw") || isLoginUrl(cur)
                if (loginPage) {
                    loginSeen++
                    if (loginSeen >= 2) { diag.add("로그인 화면 감지 " + urlShort(cur)); finish("expired", note = OrderTabs.expiredLoginNote(cur)) }
                    return@evaluateJavascript
                }
                val orderWords = listOf("주문내역", "주문/인도내역", "인도내역", "주문·취소", "구매내역", "쇼핑내역", "주문번호", "교환권")
                val hasOrder = orderWords.any { text.contains(it) }
                val urlOrder = when (store) {
                    "롯데면세점" -> OrderTabs.isLotteOrderUrl(cur)
                    "신세계면세점" -> OrderTabs.isShinsegaeOrderUrl(cur)
                    "신라면세점" -> OrderTabs.isShillaOrderUrl(cur)
                    else -> listOf("order", "history", "purchase", "mypage", "my-page", "mylotte", "myshilla", "myhd")
                        .any { lower.contains(it) }
                }
                val hasPrice = Regex("(?:US\\$|USD|\\$)\\s*[0-9]").containsMatchIn(text)
                val hasTabs = text.contains("온라인") && text.contains("오프라인")
                // v1.33: 신라면세점은 확인된 주문내역 주소(/myshilla/order)에 닿으면 주문이 0건이거나
                //        가격 표기가 없어도 바로 읽는다 (빈 화면도 '총 0건'인지 화면으로 판단).
                val shillaOrderPage = store == "신라면세점" && OrderTabs.isShillaOrderUrl(cur)
                if (shillaOrderPage ||
                    (hasOrder && (urlOrder || text.contains("주문번호")) &&
                        (hasPrice || hasTabs || text.contains("면세품")))) {
                    saveOrderUrl(context, profile.id, store, cur)
                    if (!extracting && !extractScheduled) {
                        extractScheduled = true
                        handler.postDelayed({ extract() }, 1000)
                    }
                    return@evaluateJavascript
                }
                val loggedIn = text.contains("로그아웃") ||
                    links.any { it.second.lowercase().contains("logout") } ||
                    (hasOrder && myLinkTexts.any { text.contains(it) }) ||
                    (urlOrder && hasOrder)
                if (!loggedIn || navCount >= 4) return@evaluateJavascript
                // 신세계는 주문내역 주소로 바로 이동한다 (마이페이지 첫 화면 메뉴 구조에 기대지 않음)
                if (store == "신세계면세점" && !OrderTabs.isShinsegaeOrderUrl(cur) && !lower.contains("login")) {
                    navCount++; lastNav = "https://www.ssgdfs.com/kr/mypage/initMyOrderList"
                    web.loadUrl(lastNav); return@evaluateJavascript
                }
                // 롯데도 로그인 화면을 벗어나면 모바일 온라인 주문내역 주소로 바로 이동한다 (PC 주소·/kr 게이트웨이는 루프)
                if (store == "롯데면세점" && !OrderTabs.isLotteOrderUrl(cur) && !lower.contains("login") && !OrderTabs.isGuideUrl(cur)) {
                    navCount++; lastNav = OrderTabs.lottePages[0].url
                    web.loadUrl(lastNav); return@evaluateJavascript
                }
                val target = findLink(links, orderLinkTexts) ?: findLink(links, myLinkTexts) ?: return@evaluateJavascript
                val (linkText, href) = target
                if (href.isNotBlank() && !href.startsWith("javascript") && href != cur && href != lastNav) {
                    navCount++; lastNav = href; web.loadUrl(href)
                } else if (href != lastNav || navCount == 0) {
                    navCount++; lastNav = href; clickByText(web, linkText)
                }
            }
        }

        web = WebView(context)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.javaScriptCanOpenWindowsAutomatically = true
        val ua = web.settings.userAgentString ?: ""
        if (ua.contains("; wv")) web.settings.userAgentString = ua.replace("; wv", "")
        web.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(1920, android.view.View.MeasureSpec.EXACTLY)
        )
        web.layout(0, 0, 1080, 1920)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun onReceivedError(view: WebView?, request: android.webkit.WebResourceRequest?, error: android.webkit.WebResourceError?) {
                if (request?.isForMainFrame != true || finished) return
                val failed = request.url?.toString() ?: ""
                diag.add("페이지 오류 " + (error?.errorCode ?: 0) + " " + failed.take(70))
                // 롯데 PC↔모바일 리다이렉트 핑퐁(ERR_TOO_MANY_REDIRECTS)이면 모바일 직접 주소로 한 번 우회한다
                if (store == "롯데면세점" && error?.errorCode == WebViewClient.ERROR_REDIRECT_LOOP && !lotteLoopRecovered) {
                    lotteLoopRecovered = true
                    val safe = OrderTabs.safeLotteUrl(failed)
                    val target = if (safe != null && OrderTabs.isLotteOrderUrl(safe)) safe else OrderTabs.LOTTE_HOME_URL
                    diag.add("리다이렉트 루프 → " + target.take(70) + " 로 우회")
                    view?.loadUrl(target)
                }
            }
            override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                if (finished || !extracting || request == null) return false
                val target = request.url?.toString() ?: return false
                if (!OrderTabs.shouldBlockOrderNav(store, currentSpecUrl, target)) return false
                val mainFrame = request.isForMainFrame
                val cur = view?.url ?: web.url ?: ""
                noteBlocked(mainFrame, cur, target)
                // v1.29: 서브프레임/iframe 이동은 조용히 차단만 한다 (메인 WebView 를 다시 불러오지 않음)
                if (!mainFrame) return true
                try { view?.stopLoading() } catch (e: Exception) { }
                // v1.29: 지금 보고 있는 화면이 이미 읽어야 할 주문내역이면 강제 재로드하지 않는다.
                //        (복귀용 재로드가 잘 읽히던 onlineOrder 를 빈 화면(글자0)으로 날려버렸다)
                if (isExpectedOrderUrl(cur)) return true
                val gen = pageGen
                if (escapedRecoveredGen != gen) recoverToSpec(gen)
                return true
            }
            override fun onPageFinished(view: WebView?, u: String?) {
                if (!u.isNullOrBlank()) {
                    lastSeenUrl = u
                    if (OrderTabs.isOrderPageUrl(store, u)) lastOrderUrl = u
                }
                CookieManager.getInstance().flush()
                PersonSessions.capture(context, profile.id, store, u)
                if (awaitingPage) {
                    awaitingPage = false
                    val gen = pageGen
                    handler.postDelayed({ if (gen == pageGen && !finished) onPageReady(gen) }, 500)
                }
                handler.postDelayed({ probe() }, 900)
                handler.postDelayed({ probe() }, 2600)
            }
        }
        PersonSessions.restore(context, profile.id, store) { web.loadUrl(url) }
    }

    /** 로그인 화면 URL인지 (login/signin/addLgin 계열 포함). */
    fun isLoginUrl(url: String): Boolean = OrderTabs.isLoginUrl(url)

    private fun findLink(links: List<Pair<String, String>>, texts: List<String>): Pair<String, String>? {
        for (want in texts) {
            links.firstOrNull { it.first == want }?.let { return it }
            links.firstOrNull { it.first.contains(want) && it.first.length <= want.length + 6 }
                ?.let { return it }
        }
        return null
    }

    private fun clickByText(web: WebView, linkText: String) {
        val escaped = linkText.replace("\\", "\\\\").replace("'", "\\'")
        val js = "(function(){var els=document.querySelectorAll('a,button');" +
            "for(var i=0;i<els.length;i++){var t=(els[i].innerText||els[i].textContent||'')" +
            ".replace(/\\s+/g,' ').trim();" +
            "if(t==='" + escaped + "'){els[i].click();return true;}}" +
            "for(var j=0;j<els.length;j++){var t2=(els[j].innerText||els[j].textContent||'')" +
            ".replace(/\\s+/g,' ').trim();" +
            "if(t2.indexOf('" + escaped + "')>=0&&t2.length<='" + escaped + "'.length+6)" +
            "{els[j].click();return true;}}return false;})()"
        web.evaluateJavascript(js) { }
    }

    private fun scrollStep(web: WebView, step: Int, done: () -> Unit) {
        val fractions = listOf(0.35, 0.7, 1.0, 0.0)
        if (step >= fractions.size) {
            handler.postDelayed({ done() }, 500); return
        }
        // v1.29: '더보기' 클릭도 다른 페이지(고객센터 csContents 등)로 가는 링크·폼·onclick 은 누르지 않는다
        web.evaluateJavascript(OrderTabs.scrollStepJs(fractions[step])) {
            handler.postDelayed({ scrollStep(web, step + 1, done) }, 450)
        }
    }

    private fun readPage(web: WebView, store: String, tab: String, done: (List<Purchase>, String, Boolean, Boolean) -> Unit) {
        val js = "(function(){try{" +
            "function clean(t){return (t||'').replace(/[ \\t]+/g,' ').trim();}" +
            "var priceRe=/(US\\$|USD|\\$)\\s*[0-9]|[0-9,]{3,}\\s*원/;" +
            "var cards=[];var seen={};" +
            "var all=document.querySelectorAll('div,li,article,tr,section');" +
            "for(var i=0;i<all.length&&cards.length<200;i++){" +
            "var e=all[i];var t=e.innerText||'';" +
            "if(t.length<10||t.length>1500)continue;" +
            "if(!priceRe.test(t))continue;" +
            "var img=e.querySelector('img');" +
            "var alt=img?clean(img.alt||img.title||''):'';" +
            "var isrc=img?(img.currentSrc||img.getAttribute('src')||img.getAttribute('data-src')||img.getAttribute('data-original')||''):'';" +
            "var a=e.querySelector('a[title]');" +
            "var title=a?clean(a.title):'';" +
            "var lines=t.split('\\n').filter(function(x){return clean(x);}).length;" +
            "if(!alt&&!title&&lines<3)continue;" +
            "var key=t.slice(0,200);if(seen[key])continue;seen[key]=1;" +
            "cards.push({name:alt||title,img:isrc,text:t.slice(0,1500)});" +
            "}" +
            "cards=cards.filter(function(c,i){for(var j=0;j<cards.length;j++){" +
            "if(i!==j&&cards[j].text.length<c.text.length&&" +
            "c.text.indexOf(cards[j].text.slice(0,120))>=0)return false;}return true;}).slice(0,60);" +
            "var full=document.body?document.body.innerText:'';" +
            "return JSON.stringify({text:full.slice(0,60000),cards:cards});" +
            "}catch(e){return JSON.stringify({text:document.body?document.body.innerText:'',cards:[]});}})()"
        web.evaluateJavascript(OrderTabs.readPageJs()) { raw ->
            val json = try {
                val str = JSONTokener(raw ?: "\"\"").nextValue() as? String ?: ""
                JSONObject(str)
            } catch (e: Exception) { JSONObject() }
            // v1.28: 안내 페이지(csContents 등)는 주문 카드로 읽지 않는다
            val pageUrlRaw = json.optString("url")
            if (json.optBoolean("blocked") || OrderTabs.isGuideUrl(pageUrlRaw)) {
                done(emptyList(), "안내페이지 차단(" + pageUrlRaw.substringAfter("://").take(60) + ")", true, false)
                return@evaluateJavascript
            }
            val sb = StringBuilder()
            json.optJSONArray("cards")?.let { cards ->
                for (i in 0 until cards.length()) {
                    val c = cards.optJSONObject(i) ?: continue
                    val cardText = c.optString("text")
                    // v1.30: 카드 하나에 주문번호가 여러 개면 주문번호 경계로 나눠 각각 파싱한다
                    // (분할 조각에는 래퍼의 NAMEHINT/ORDERMETA/IMG를 물려주지 않는다 — 다른 주문 정보가 섞임)
                    val parts = OrderTabs.splitMultiOrderText(cardText)
                    if (parts.size > 1) {
                        for (part in parts) {
                            sb.append("===ITEM===\n").append(part).append("\n")
                        }
                    } else {
                        sb.append("===ITEM===\n")
                        val nm = c.optString("name")
                        val im = c.optString("img")
                        if (nm.isNotBlank()) sb.append("NAMEHINT: ").append(nm).append("\n")
                        c.optString("meta").takeIf { it.isNotBlank() }?.let { sb.append("ORDERMETA: ").append(it).append("\n") }
                        if (im.isNotBlank()) sb.append("IMG: ").append(im).append("\n")
                        val lnk = c.optString("link")
                        if (lnk.isNotBlank()) sb.append("LINK: ").append(lnk).append("\n")
                        sb.append(cardText).append("\n")
                    }
                }
            }
            sb.append("===FULL===\n").append(json.optString("text"))
            val chHint = if (tab.isNotBlank()) OrderTabs.channelOf(tab) else ""
            val items = if (tab.isNotBlank()) ImportParser.parse(
                sb.toString(), store, channelHint = chHint, forceChannel = true
            ) else ImportParser.parse(sb.toString(), store, channelHint = "온라인")
            if (chHint == "출국장" || chHint == "입국장" || chHint == "오프라인 입국장") {
                items.forEach {
                    if (it.location.isBlank()) it.location = if (chHint == "오프라인 입국장") "입국장" else chHint
                }
            }
            val pageUrl = json.optString("url").substringAfter("://").take(60)
            val zeroHint = OrderTabs.isExplicitZeroOrders(json.optString("text"))
            // v1.30→v1.31: 총 N건보다 적게 파싱되거나 유효 주문에서 탈락하면 사유·DOM·아코디언 힌트를 남긴다 (내용은 안 남김)
            val totalCount = json.optInt("totalCount", -1)
            val diagTail = OrderTabs.pageDiagTail(
                totalCount, json.optInt("orderNoCnt", 0), json.optString("domHint"),
                json.optString("kidsDiag"), json.optString("accDiag"), items
            )
            val pageDiag = (if (tab.isBlank()) "단일화면" else tab) +
                " 카드" + json.optInt("cardCount") + "·파싱" + items.size +
                "건·글자" + json.optInt("textLen") + "·" + pageUrl +
                (if (zeroHint && items.isEmpty()) "·총0건명시" else "") + diagTail +
                "·\"" + json.optString("sample").take(60) + "\""
            done(items, pageDiag, false, zeroHint)
        }
    }

    fun merge(context: Context, personName: String, store: String, items: List<Purchase>): Pair<Int, Int> {
        val existing = PurchaseStore.load(context)
        val result = PurchaseMerger.merge(existing, personName, store, items)
        // 병합 뒤에도 남은 중복(이름 없는 옛 항목 등)을 한 번 더 정리한다
        val cleaned = ImportParser.sanitizeStored(existing)
        if (result.added > 0 || result.updated > 0 || cleaned) PurchaseStore.save(context, existing)
        return result.added to result.updated
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val latch = CountDownLatch(1)
        AutoSync.syncAll(applicationContext) { latch.countDown() }
        latch.await(9, TimeUnit.MINUTES)
        return Result.success()
    }
}
