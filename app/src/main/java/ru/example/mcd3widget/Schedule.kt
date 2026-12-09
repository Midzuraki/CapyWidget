package ru.example.mcd3widget

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalTime

data class Lesson(val number: Int?, val start: LocalTime, val end: LocalTime, val name: String = "")

object Schedule {
    private const val BASE = "https://rasp.dmami.ru/site/group"
    private class Slot(val start: LocalTime, val end: LocalTime)

    private val SLOTS = mapOf(
        1 to Slot(LocalTime.of(9, 0), LocalTime.of(10, 30)),
        2 to Slot(LocalTime.of(10, 40), LocalTime.of(12, 10)),
        3 to Slot(LocalTime.of(12, 20), LocalTime.of(13, 50)),
        4 to Slot(LocalTime.of(14, 30), LocalTime.of(16, 0)),
        5 to Slot(LocalTime.of(16, 10), LocalTime.of(17, 40)),
        6 to Slot(LocalTime.of(17, 50), LocalTime.of(19, 20)),
        7 to Slot(LocalTime.of(19, 30), LocalTime.of(21, 0))
    )
    fun sync(p: Prefs): Int {
        val json = fetch(p.group)
        val grid = json.optJSONObject("grid")
            ?: throw IllegalStateException("в ответе нет поля grid: " + json.toString().take(200))
        val out = JSONArray()
        for (d in 1..7) {
            val dayObj = grid.optJSONObject(d.toString()) ?: continue
            for (pair in 1..7) {
                val arr = dayObj.optJSONArray(pair.toString()) ?: continue
                for (i in 0 until arr.length()) {
                    val l = arr.optJSONObject(i) ?: continue
                    out.put(
                        JSONObject()
                            .put("d", d).put("p", pair)
                            .put("df", l.optString("df")).put("dt", l.optString("dt"))
                            .put("n", l.optString("sbj").trim())
                    )
                }
            }
        }
        if (out.length() == 0) throw IllegalStateException("пар не найдено, проверьте номер группы")
        p.lessons = out.toString()
        p.lessonsAt = System.currentTimeMillis()
        return out.length()
    }

    fun classes(p: Prefs, date: LocalDate): List<Lesson> {
        val dow = date.dayOfWeek.value
        if (p.autoSync && p.group.isNotBlank() && p.lessons.isNotBlank()) {
            val byPair = entries(p.lessons)
                .filter { it.day == dow && it.covers(date) }
                .groupBy { it.pair }
                .toSortedMap()
            return byPair.mapNotNull { (n, list) ->
                SLOTS[n]?.let { slot ->
                    Lesson(n, slot.start, slot.end, list.map { it.name }.filter { it.isNotBlank() }.distinct().joinToString(" / "))
                }
            }
        }
        val t = runCatching { LocalTime.parse(p.firstClass(dow).padStart(5, '0')) }.getOrNull()
            ?: return emptyList()
        val slot = SLOTS.entries.firstOrNull { it.value.start == t }
        return listOf(Lesson(slot?.key, t, slot?.value?.end ?: t.plusMinutes(90)))
    }

    fun firstClass(p: Prefs, date: LocalDate): LocalTime? = classes(p, date).firstOrNull()?.start

    private class Entry(
        val day: Int, val pair: Int, val from: LocalDate?, val to: LocalDate?, val name: String
    ) {
        fun covers(date: LocalDate) =
            (from == null || !date.isBefore(from)) && (to == null || !date.isAfter(to))
    }

    private var parsedSrc: String? = null
    private var parsedEntries: List<Entry> = emptyList()

    @Synchronized
    private fun entries(src: String): List<Entry> {
        if (src == parsedSrc) return parsedEntries
        val arr = JSONArray(src)
        val list = List(arr.length()) { i ->
            val l = arr.getJSONObject(i)
            Entry(
                l.getInt("d"), l.getInt("p"),
                runCatching { LocalDate.parse(l.optString("df")) }.getOrNull(),
                runCatching { LocalDate.parse(l.optString("dt")) }.getOrNull(),
                l.optString("n") // пусто, если расписание скачано старой версией приложения
            )
        }
        parsedSrc = src
        parsedEntries = list
        return list
    }

    private fun fetch(group: String): JSONObject {
        val g = URLEncoder.encode(group, "UTF-8")
        var cookie: String? = null
        repeat(2) {
            val c = URL("$BASE?group=$g&session=0").openConnection() as HttpURLConnection
            c.requestMethod = "GET"
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            c.setRequestProperty("Referer", "https://rasp.dmami.ru/")
            c.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (X11; Linux x86_64; rv:130.0) Gecko/20100101 Firefox/130.0"
            )
            c.setRequestProperty("Accept", "application/json, text/javascript, */*; q=0.01")
            c.setRequestProperty("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.5")
            c.setRequestProperty("X-Requested-With", "XMLHttpRequest")
            if (cookie != null) c.setRequestProperty("Cookie", cookie)

            val stream = if (c.responseCode in 200..299) c.inputStream else c.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            val t = body.trim()
            if (t.startsWith("{")) return JSONObject(t)

            val m = Regex("bpc=(\\w+)").find(body)
            if (m != null) cookie = "bpc=${m.groupValues[1]}"
            else throw IllegalStateException("ответ не JSON: " + t.take(150))
        }
        throw IllegalStateException("сайт не отдал расписание")
    }
}