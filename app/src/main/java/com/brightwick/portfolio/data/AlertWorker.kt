package com.brightwick.portfolio.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.brightwick.portfolio.MainActivity
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Checks watchlist price alerts every 15 minutes (Android's minimum) and notifies once when one is crossed. */
class AlertWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val store = Store(applicationContext)
        val items = store.watchlist
        val alerted = items.filter { it.alert != null }
        if (alerted.isEmpty()) {
            WorkManager.getInstance(applicationContext).cancelUniqueWork(NAME)
            return Result.success()
        }
        val p = store.provider()
        val quotes = runCatching { p.quotes(alerted.map { p.symbolFor(it.ticker) }.take(p.perMinute.coerceAtMost(50))) }
            .getOrElse { return Result.retry() }
        val hit = mutableSetOf<String>()
        for (w in alerted) {
            val price = quotes[p.symbolFor(w.ticker)]?.price ?: continue
            val target = w.alert ?: continue
            val crossed = if (w.alertAbove) price >= target else price <= target
            if (crossed) {
                hit += w.ticker.id
                notify(w.ticker.display, String.format(Locale.CANADA, "%s is at %.2f (alert %s %.2f)",
                    w.ticker.display, price, if (w.alertAbove) "above" else "below", target), w.ticker.id.hashCode())
            }
        }
        if (hit.isNotEmpty()) store.watchlist = items.map { if (it.ticker.id in hit) it.copy(alert = null) else it }
        return Result.success()
    }

    private fun notify(title: String, text: String, id: Int) {
        val ctx = applicationContext
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Price alerts", NotificationManager.IMPORTANCE_HIGH))
        val tap = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Price alert: $title").setContentText(text)
            .setContentIntent(tap).setAutoCancel(true).build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }

    companion object {
        private const val NAME = "price-alerts"
        private const val CHANNEL = "alerts"

        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<AlertWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}
