package ru.example.mcd3widget

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

data class Trip(val dep: OffsetDateTime, val arr: OffsetDateTime)

object YandexApi {
    private const val BASE = "https://api.rasp.yandex-net.ru/v3.0/search/"
    private val zone = ZoneId.of("Europe/Moscow")

    private const val REFRESH_MS = 15 * 60_000L       // кэш считается свежим 15 минут
    private const val FAIL_PAUSE_MS = 5 * 60_000L    // после ошибки ждать 5 минут
    private const val MAX_PER_DAY = 200               // потолок запросов к Яндексу в сутки

    /**
     * Расписание на день. Берётся из кэша, обновляется не чаще раза в 15 минут (REFRESH_MS).
     * Если обновить не удалось, работаем по старому кэшу.
     * reverse = true: электрички в обратную сторону (из «куда» в «откуда»), то есть домой.
     */
    @Synchronized
    fun trips(p: Prefs, date: LocalDate, reverse: Boolean = false): List<Trip> {
        val from = if (reverse) p.toCode else p.fromCode
        val to = if (reverse) p.fromCode else p.toCode
        val key = "$date|$from|$to"
        val now = System.currentTimeMillis()
        var body = p.getCache(key)
        var parsed: List<Trip>? = null
        val cachedAt = p.getCacheAt(key)
        val age = now - cachedAt
        val forced = cachedAt < p.staleBefore && p.staleBefore <= now // нажимали ↻ после получения кэша
        // age < 0 значит, что время на телефоне перевели назад: такой кэш считаем устаревшим
        val stale = body == null || forced || age !in 0..REFRESH_MS

        if (stale && canRequest(p, now)) {
            try {
                val fresh = fetch(p, date.toString(), from, to)
                parsed = parse(fresh) // бросит ошибку, если ответ не разобрать: в кэш он не попадёт
                p.clearCache() // храним только актуальный день
                p.putCache(key, fresh)
                p.setCacheAt(key, now)
                body = fresh
            } catch (e: Exception) {
                p.lastFailAt = now
                if (body == null) throw e
                // иначе показываем старый кэш
            }
        }
        if (body == null) throw IllegalStateException("нет данных")
        return parsed ?: parse(body)
    }

    // Ответ Яндекса большой, поэтому разбираем его один раз и запоминаем результат.
    private var parsedBody: String? = null
    private var parsedTrips: List<Trip> = emptyList()

    private fun parse(body: String): List<Trip> {
        if (body == parsedBody) return parsedTrips
        val segs = JSONObject(body).getJSONArray("segments")
        val out = mutableListOf<Trip>()
        for (i in 0 until segs.length()) {
            val s = segs.getJSONObject(i)
            if (s.optBoolean("has_transfers", false)) continue
            out += Trip(
                OffsetDateTime.parse(s.getString("departure")),
                OffsetDateTime.parse(s.getString("arrival"))
            )
        }
        val sorted = out.sortedBy { it.dep }
        parsedBody = body
        parsedTrips = sorted
        return sorted
    }

    /** Кнопка в виджете: пометить кэш устаревшим, не чаще раза в 5 секунд. */
    @Synchronized
    fun forceRefresh(p: Prefs) {
        val now = System.currentTimeMillis()
        if (now - p.lastForceAt in 0 until 5_000L) return // отрицательная разница: время перевели назад
        p.lastForceAt = now
        p.staleBefore = now // всё, что получено раньше, будет перезапрошено (на любую дату)
        p.lastFailAt = 0L
    }

    /** Пауза после ошибки и дневной лимит. Каждая попытка считается запросом. */
    private fun canRequest(p: Prefs, now: Long): Boolean {
        if (now - p.lastFailAt in 0 until FAIL_PAUSE_MS) return false // < 0: время перевели назад
        val today = LocalDate.now(zone).toString()
        if (p.reqDay != today) {
            p.reqDay = today
            p.reqCount = 0
        }
        if (p.reqCount >= MAX_PER_DAY) return false
        p.reqCount = p.reqCount + 1
        return true
    }

    private fun fetch(p: Prefs, date: String, from: String, to: String): String {
        val url = BASE +
                "?apikey=" + URLEncoder.encode(p.effectiveApiKey(), "UTF-8") +
                "&format=json&lang=ru_RU" +
                "&from=" + from + "&to=" + to +
                "&transport_types=suburban&date=" + date +
                "&limit=200&result_timezone=Europe/Moscow"
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        return c.inputStream.bufferedReader().use { it.readText() }
    }
}