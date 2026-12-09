package ru.example.mcd3widget

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object AlarmPlanner {
    const val NOTIF_ID = 4102
    private const val CHANNEL = "mcd3_alarm_offer"
    private const val OFFER_FROM_HOUR = 20

    private val BEFORE_MIN = listOf(90, 80, 75, 70)
    private const val DAYS_AHEAD = 3
    private const val RECOMPUTE_MS = 6 * 60 * 60_000L
    private const val DAY_MS = 24 * 60 * 60_000L

    private val zone = ZoneId.of("Europe/Moscow")
    private val fmt = DateTimeFormatter.ofPattern("HH:mm")

    class Spec(val t: Long, val before: Int, val dep: String, val lesson: Int)

    fun refresh(ctx: Context) {
        val p = Prefs(ctx)
        if (!p.alarmsEnabled) {
            disable(ctx)
            return
        }
        val now = OffsetDateTime.now(zone)
        val today = now.toLocalDate()
        val days = (0..DAYS_AHEAD).map { i ->
            val date = today.plusDays(i.toLong())
            date to runCatching { Schedule.classes(p, date) }.getOrDefault(emptyList()).firstOrNull()
        }
        val sig = days.joinToString(";") { (d, l) -> "$d=${l?.start ?: "-"}" } +
                "|${p.walkMin}|${p.bufferMin}"
        if (sig == p.alarmsSig && System.currentTimeMillis() - p.alarmsAt in 0 until RECOMPUTE_MS) return

        val list = JSONArray()
        for ((date, lesson) in days) {
            if (lesson == null) continue
            val deadline = date.atTime(lesson.start).atZone(zone).toOffsetDateTime()
                .minusMinutes((p.walkMin + p.bufferMin).toLong())
            if (!deadline.minusMinutes(BEFORE_MIN.last().toLong()).isAfter(now)) continue

            val trips = try {
                YandexApi.trips(p, date)
            } catch (e: Exception) {
                return
            }
            val last = trips.lastOrNull { !it.arr.isAfter(deadline) } ?: continue
            for (m in BEFORE_MIN) {
                val at = last.dep.minusMinutes(m.toLong())
                if (at.isAfter(now.plusSeconds(5))) {
                    list.put(
                        JSONObject()
                            .put("t", at.toInstant().toEpochMilli())
                            .put("b", m)
                            .put("dep", last.dep.format(fmt))
                            .put("n", lesson.number ?: 0)
                    )
                }
            }
        }
        p.alarmsJson = list.toString()
        p.alarmsSig = sig
        p.alarmsAt = System.currentTimeMillis()
    }

    private fun all(p: Prefs): List<Spec> {
        val arr = runCatching { JSONArray(p.alarmsJson) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map {
            Spec(it.getLong("t"), it.getInt("b"), it.getString("dep"), it.optInt("n", 0))
        }.sortedBy { it.t }
    }

    fun upcoming(p: Prefs): List<Spec> {
        val now = System.currentTimeMillis()
        return all(p).filter { it.t > now + 60_000L && it.t < now + DAY_MS }
    }

    fun setKey(list: List<Spec>) = list.joinToString(",") { it.t.toString() }

    fun alarmIntent(s: Spec): Intent {
        val at = Instant.ofEpochMilli(s.t).atZone(ZoneId.systemDefault())
        val label = "Электричка в ${s.dep}" + if (s.lesson > 0) ", к ${s.lesson} паре" else ""
        return Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, at.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, at.minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_VIBRATE, true)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
    }

    fun disable(ctx: Context) {
        Prefs(ctx).apply {
            alarmsJson = "[]"
            alarmsSig = ""
        }
        ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
    }

    fun describeNext(p: Prefs): String {
        if (!p.alarmsEnabled) return "Предложения выключены"
        val now = System.currentTimeMillis()
        val s = all(p).firstOrNull { it.t > now }
            ?: return "Нет будильников: нет пар в ближайшие дни или нет электрички, на которой успеть"
        val local = ZoneId.systemDefault()
        val at = Instant.ofEpochMilli(s.t).atZone(local)
        val today = LocalDate.now(local)
        val day = when (at.toLocalDate()) {
            today -> "сегодня"
            today.plusDays(1) -> "завтра"
            else -> at.toLocalDate().format(DateTimeFormatter.ofPattern("dd.MM"))
        }
        return "Первый будильник: $day в ${at.format(fmt)} (последняя электричка в ${s.dep})"
    }

    fun offerIfNeeded(ctx: Context) {
        val p = Prefs(ctx)
        if (!p.alarmsEnabled) return
        if (LocalTime.now().hour < OFFER_FROM_HOUR) return
        val list = upcoming(p)
        if (list.isEmpty()) return
        val key = setKey(list)
        if (key == p.alarmsSetKey || key == p.alarmsOfferedKey) return

        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Предложение поставить будильники", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val local = ZoneId.systemDefault()
        val times = list.joinToString(", ") { Instant.ofEpochMilli(it.t).atZone(local).format(fmt) }
        val first = list.first()
        val text = "Последняя электричка в ${first.dep}" +
                (if (first.lesson > 0) ", к ${first.lesson} паре" else "") +
                ". Будильники: $times. Нажмите, чтобы поставить в «Часах»."
        val pi = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, SetAlarmsActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Поставить будильники на завтра?")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIF_ID, n)
        p.alarmsOfferedKey = key
    }
}
