package com.dsa.test06

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.time.LocalDate
import java.util.concurrent.TimeUnit

object PickupReminder {
    private const val CHANNEL_ID = "pickup_d3"
    private const val PREF = "pickup_reminder"

    fun scheduleDaily(context: Context) {
        try {
            val req = PeriodicWorkRequestBuilder<PickupReminderWorker>(1, TimeUnit.DAYS).build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork("daily_pickup_d3", ExistingPeriodicWorkPolicy.KEEP, req)
        } catch (e: Exception) { }
    }

    fun checkAndNotify(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        val list = PurchaseStore.load(app).filter { !it.isReceived() }
        val due = list.mapNotNull { p ->
            val d = p.daysUntilPickup() ?: return@mapNotNull null
            if (d in 0L..3L) p to d else null
        }
        if (due.isEmpty()) {
            if (force) send(app, 2002, "면세품 수령 D-3 알림 테스트", "현재 3일 이내 수령 예정 면세품이 없습니다.")
            return
        }
        val today = LocalDate.now().toString()
        val prefs = app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        if (!force && prefs.getString("last_day", "") == today) return

        val grouped = due.groupBy { (p, _) -> Triple(p.pickupDate, p.person, p.flightNo) }
        val lines = grouped.entries.sortedBy { it.key.first }.map { (k, items) ->
            val d = items.minOf { it.second }
            val dText = if (d == 0L) "오늘 출발" else "D-$d"
            val fl = if (k.third.isNotBlank()) " ${k.third}" else ""
            "${k.second} · ${k.first}$fl ($dText, ${items.size}건)"
        }
        val title = "면세품 수령일이 다가옵니다 (${due.size}건)"
        val body = lines.joinToString("\n")
        send(app, 2001, title, body)
        prefs.edit().putString("last_day", today).apply()
    }

    private fun send(context: Context, id: Int, title: String, body: String) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "면세품 수령 D-3 알림", NotificationManager.IMPORTANCE_HIGH)
                )
            }
            val intent = Intent(context, MainActivity::class.java)
            val pi = PendingIntent.getActivity(
                context, id, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(body.lines().firstOrNull() ?: body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(id, n)
        } catch (e: Exception) { }
    }
}

class PickupReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        PickupReminder.checkAndNotify(applicationContext, force = false)
        return Result.success()
    }
}
