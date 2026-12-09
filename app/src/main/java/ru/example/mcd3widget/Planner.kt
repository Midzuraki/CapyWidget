package ru.example.mcd3widget

import android.content.Context
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class Row(val dep: String, val arr: String, val last: Boolean)
/** Строка расписания пар: номер, название предмета, начало и конец; hi — пара, к которой подбирались электрички. */
data class ClassRow(val num: String, val name: String, val from: String, val to: String, val hi: Boolean)

/** Кнопка под расписанием пар: включить режим «Домой» вручную или вернуться обратно. */
enum class ModeButton { NONE, WANT_HOME, BACK_TO_CLASSES }

data class Plan(
    val title: String,
    val header: String,
    val rows: List<Row>,
    val nextDep: OffsetDateTime? = null,
    val classTitle: String = "Сегодня", // «Сегодня», «Завтра», «В понедельник»…
    val classes: List<ClassRow> = emptyList(),
    val modeButton: ModeButton = ModeButton.NONE
)

object Planner {
    private val zone = ZoneId.of("Europe/Moscow")
    private val fmt = DateTimeFormatter.ofPattern("HH:mm")
    private const val NO_DATA = "Нет данных (проверьте сеть и ключ)"
    private const val HOME_HOURS = 2L // сколько часов после последней пары показывать электрички домой

    fun build(ctx: Context): Plan {
        val p = Prefs(ctx)
        val title = "${p.fromName} → ${p.toName}"
        if (p.effectiveApiKey().isBlank()) {
            return Plan(title, "Нет API-ключа: добавьте YANDEX_API_KEY в local.properties", emptyList())
        }
        val now = OffsetDateTime.now(zone)
        val today = now.toLocalDate()
        val lessonsToday = lessonsOn(p, today)

        // Как только на сегодняшние пары уже не успеть, и до конца последней пары плюс 2 часа
        // показываем электрички домой и расписание на завтра. Электрички на завтра появятся потом.
        val lastEnd = lessonsToday.lastOrNull()?.end
        if (lastEnd != null && lessonsToday.none { deadline(p, today, it).isAfter(now) }) {
            val endAt = today.atTime(lastEnd).atZone(zone).toOffsetDateTime()
            if (now.isBefore(endAt.plusHours(HOME_HOURS))) {
                return homePlan(p, today, now, endAt)
            }
        }

        // Сегодня пар не осталось (закончились или их не было) — показываем ближайший день с парами.
        // Электрички за сегодня при этом не запрашиваем, чтобы не гонять лишние запросы.
        if (lessonsToday.none { deadline(p, today, it).isAfter(now) }) {
            for (i in 1L..7L) {
                val date = today.plusDays(i)
                val lessons = lessonsOn(p, date)
                if (lessons.isEmpty()) continue

                val trips = try {
                    YandexApi.trips(p, date)
                } catch (e: Exception) {
                    return Plan(title, NO_DATA, emptyList())
                }
                val day = dayWord(date, today)
                return pickFor(p, title, trips, lessons, date, now, day)
                    ?: nearest(title, "$day: ближайшие электрички", trips, lessons, day)
            }
        }

        // Режим «Домой», включённый кнопкой «Хочу домой»: только на сегодня и пока есть пары,
        // к которым ещё можно успеть. Если домой уже ничего нет или данных нет, показываем обычный план.
        if (p.manualHomeDate == today.toString() &&
            lessonsToday.any { deadline(p, today, it).isAfter(now) }
        ) {
            manualHomePlan(p, today, now)?.let { return it }
        }

        // Пары сегодня ещё есть (или ближайших дней с парами не нашлось)
        val trips = try {
            YandexApi.trips(p, today)
        } catch (e: Exception) {
            return Plan(title, NO_DATA, emptyList())
        }
        val future = trips.filter { it.dep.isAfter(now) }

        if (lessonsToday.isEmpty()) {
            return nearest(title, "Пар сегодня нет · ближайшие электрички", future, emptyList(), "Сегодня")
        }
        // К сегодняшним парам не успеть: показываем просто ближайшие электрички. Пары, к которым
        // уже не успеть по времени, убираем из списка, а ближайшую из оставшихся подсвечиваем.
        val upcoming = lessonsToday.filter { deadline(p, today, it).isAfter(now) }
        val plan = pickFor(p, title, future, lessonsToday, today, now, null)
            ?: nearest(
                title, "Ближайшие электрички", future, upcoming.ifEmpty { lessonsToday }, "Сегодня",
                upcoming.firstOrNull()
            )
        // Кнопка «Хочу домой»: только после начала первой пары и пока есть пары, к которым ещё можно успеть
        val started = !now.isBefore(today.atTime(lessonsToday.first().start).atZone(zone).toOffsetDateTime())
        return if (upcoming.isNotEmpty() && started) plan.copy(modeButton = ModeButton.WANT_HOME) else plan
    }

    /**
     * Режим «Домой», включённый вручную: ближайшие электрички домой от текущего момента, справа
     * сегодняшние пары, к которым ещё можно успеть, под ними кнопка «Обратно на пары».
     * null, если электричек домой не нашлось (тогда показывается обычный план).
     */
    private fun manualHomePlan(p: Prefs, today: LocalDate, now: OffsetDateTime): Plan? {
        val trips = try {
            YandexApi.trips(p, today, reverse = true)
        } catch (e: Exception) {
            return null
        }
        val shown = trips.filter { it.dep.isAfter(now) }.take(3)
        if (shown.isEmpty()) return null
        val upcoming = lessonsOn(p, today).filter { deadline(p, today, it).isAfter(now) }
        return Plan(
            "${p.toName} → ${p.fromName}", "Электрички домой", shown.map { toRow(it, false) },
            shown.first().dep, "Сегодня", classRows(upcoming, null), ModeButton.BACK_TO_CLASSES
        )
    }

    /**
     * Электрички домой (в обратную сторону) и пары на завтра. Берутся электрички, которые
     * отходят после конца последней пары плюс дорога до станции (но не раньше, чем сейчас).
     */
    private fun homePlan(p: Prefs, today: LocalDate, now: OffsetDateTime, endAt: OffsetDateTime): Plan {
        val title = "${p.toName} → ${p.fromName}"
        val trips = try {
            YandexApi.trips(p, today, reverse = true)
        } catch (e: Exception) {
            return Plan(title, NO_DATA, emptyList())
        }
        val ready = endAt.plusMinutes(p.walkMin.toLong())
        val from = if (ready.isAfter(now)) ready else now
        val shown = trips.filter { it.dep.isAfter(from) }.take(3)
        if (shown.isEmpty()) {
            return Plan(title, "Электричек домой сегодня больше нет", emptyList())
        }
        return Plan(
            title, "Электрички домой", shown.map { toRow(it, false) }, shown.first().dep,
            "Завтра", classRows(lessonsOn(p, today.plusDays(1)), null)
        )
    }

    /**
     * Берёт последнюю по порядку пару этого дня, к которой ещё можно успеть, и последние три
     * электрички, которые к ней успевают. Если успеть не к чему — null.
     * day — «Завтра», «В понедельник» и т.п. для не сегодняшнего дня.
     */
    private fun pickFor(
        p: Prefs, title: String, trips: List<Trip>, lessons: List<Lesson>,
        date: LocalDate, now: OffsetDateTime, day: String?
    ): Plan? {
        val future = trips.filter { it.dep.isAfter(now) }
        for (lesson in lessons) {
            val ok = future.filter { !it.arr.isAfter(deadline(p, date, lesson)) }
            if (ok.isEmpty()) continue

            val shown = ok.takeLast(3) // три последние электрички, которые ещё успевают, по возрастанию времени
            val lastOk = shown.last()
            // если номер неизвестен (нестандартное время), называем время начала
            val base = "ближайшие, которые успевают к " +
                    (lesson.number?.let { "$it паре" } ?: "паре в ${lesson.start.format(fmt)}")
            val label = if (day == null) base.replaceFirstChar { it.uppercase() } else "$day: $base"
            return Plan(
                title,
                label,
                // Сверху самая поздняя из успевающих (ближайшая к паре), ниже две более ранние
                shown.asReversed().map { toRow(it, it == lastOk && shown.size > 1) },
                // Список меняется, когда уходит самая ближняя из показанных, поэтому обновляем по ней
                shown.first().dep,
                day ?: "Сегодня",
                classRows(lessons, lesson)
            )
        }
        return null
    }

    private fun nearest(
        title: String, header: String, trips: List<Trip>, lessons: List<Lesson>, classTitle: String,
        target: Lesson? = null
    ): Plan {
        val shown = trips.take(3)
        return Plan(
            title, header, shown.map { toRow(it, false) }, shown.firstOrNull()?.dep,
            classTitle, classRows(lessons, target)
        )
    }

    /** Пары дня для колонки расписания. */
    private fun classRows(lessons: List<Lesson>, target: Lesson?) = lessons.map {
        ClassRow(
            it.number?.toString() ?: "•",
            Abbrev.short(it.name),
            it.start.format(fmt),
            it.end.format(fmt),
            it == target
        )
    }

    /** Пары дня; при ошибке чтения расписания — пустой список. */
    private fun lessonsOn(p: Prefs, date: LocalDate): List<Lesson> =
        runCatching { Schedule.classes(p, date) }.getOrDefault(emptyList())

    /** Крайний момент приезда: начало пары минус дорога пешком и запас. */
    private fun deadline(p: Prefs, date: LocalDate, lesson: Lesson): OffsetDateTime =
        date.atTime(lesson.start).atZone(zone).toOffsetDateTime()
            .minusMinutes((p.walkMin + p.bufferMin).toLong())

    private fun dayWord(date: LocalDate, today: LocalDate): String =
        if (date == today.plusDays(1)) "Завтра" else when (date.dayOfWeek) {
            DayOfWeek.MONDAY -> "В понедельник"
            DayOfWeek.TUESDAY -> "Во вторник"
            DayOfWeek.WEDNESDAY -> "В среду"
            DayOfWeek.THURSDAY -> "В четверг"
            DayOfWeek.FRIDAY -> "В пятницу"
            DayOfWeek.SATURDAY -> "В субботу"
            else -> "В воскресенье"
        }

    private fun toRow(t: Trip, last: Boolean) = Row(t.dep.format(fmt), t.arr.format(fmt), last)
}