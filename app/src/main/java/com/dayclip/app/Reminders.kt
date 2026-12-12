package com.dayclip.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Напоминание приходит в середине часа и молчит, если за этот час уже есть клип.
 * Итог дня приходит в конце заданного окна. Система может сдвинуть сигнал на несколько минут.
 */
object Reminders {
    private const val CHANNEL = "reminders"
    private const val TYPE = "type"
    private const val REMIND = "remind"
    private const val DIGEST = "digest"
    const val EXTRA_OPEN = "open"
    const val OPEN_CAMERA = "camera"

    private fun pending(context: Context, type: String?): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).putExtra(TYPE, type)
        return PendingIntent.getBroadcast(
            context, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun next(now: LocalDateTime, p: Prefs): Pair<LocalDateTime, String>? {
        val candidates = ArrayList<Pair<LocalDateTime, String>>()
        for (offset in 0L..1L) {
            val day = now.toLocalDate().plusDays(offset)
            if (p.remindersOn) {
                for (hour in p.fromHour until p.toHour step p.everyHours) {
                    candidates += day.atTime(hour, 30) to REMIND
                }
            }
            if (p.digestOn) candidates += day.atTime(p.toHour, 0) to DIGEST
        }
        return candidates.filter { it.first.isAfter(now) }.minByOrNull { it.first }
    }

    fun schedule(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        alarms.cancel(pending(context, null))
        val (time, type) = next(LocalDateTime.now(), Prefs(context)) ?: return
        val millis = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending(context, type))
    }

    fun fire(context: Context, type: String?) {
        val p = Prefs(context)
        val now = LocalDateTime.now()
        val clips = ClipRepository.query(context)
        when (type) {
            REMIND -> {
                val since = now.withMinute(0).withSecond(0).withNano(0).minusHours(p.everyHours - 1L)
                if (clips.none { !it.time.isBefore(since) }) {
                    notify(context, 1, context.getString(R.string.remind_title), context.getString(R.string.remind_text), OPEN_CAMERA)
                }
            }
            DIGEST -> {
                val today = ClipRepository.forDay(clips, LocalDate.now())
                if (today.isNotEmpty()) {
                    notify(context, 2, context.getString(R.string.digest_title), context.getString(R.string.digest_text, today.size), LocalDate.now().toString())
                }
            }
        }
        schedule(context)
    }

    private fun notify(context: Context, id: Int, title: String, text: String, open: String) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.reminders_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val intent = Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN, open)
        val tap = PendingIntent.getActivity(
            context, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title).setContentText(text)
            .setContentIntent(tap).setAutoCancel(true)
            .build()
        try {
            manager.notify(id, notification)
        } catch (_: SecurityException) {
            // Разрешение на уведомления отозвали: просто молчим.
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Reminders.fire(Language.wrap(context), intent.getStringExtra("type"))
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) Reminders.schedule(context)
    }
}

/** Виджет: одно нажатие открывает камеру, рядом счётчик клипов за сегодня. */
class CameraWidget : AppWidgetProvider() {
    override fun onUpdate(raw: Context, manager: AppWidgetManager, ids: IntArray) {
        val context = Language.wrap(raw)
        val count = ClipRepository.forDay(ClipRepository.query(context), LocalDate.now()).size
        val tap = PendingIntent.getActivity(
            context, 10,
            Intent(context, MainActivity::class.java).putExtra(Reminders.EXTRA_OPEN, Reminders.OPEN_CAMERA),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val views = RemoteViews(context.packageName, R.layout.widget_camera).apply {
            setTextViewText(R.id.widget_count, context.getString(R.string.widget_today, count))
            setOnClickPendingIntent(R.id.widget_root, tap)
        }
        manager.updateAppWidget(ids, views)
    }

    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, CameraWidget::class.java))
            if (ids.isNotEmpty()) CameraWidget().onUpdate(context, manager, ids)
        }
    }
}
