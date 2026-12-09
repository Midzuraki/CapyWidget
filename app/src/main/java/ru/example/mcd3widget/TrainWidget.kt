package ru.example.mcd3widget

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.TextUnit
import androidx.glance.GlanceId
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.width
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.TextAlign
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val BG = ColorProvider(Color(0xFF121826))
private val FG = ColorProvider(Color(0xFFFFFFFF))
private val MUTED = ColorProvider(Color(0xFF9AA4B8))
private val ACCENT = ColorProvider(Color(0xFF6AE79A))
private val BTN_BG = ColorProvider(Color(0xFF1F2A44)) // фон кнопки под расписанием

/** Результат расчёта для виджета: план и время, когда он посчитан. */
class Shown(val plan: Plan, val updated: String)

/**
 * Сигнал «перезагрузить данные». Glance не вызывает provideGlance заново, пока предыдущая сессия
 * виджета ещё жива, а просто перерисовывает старую картинку. Поэтому открытый виджет следит за
 * этим значением: bump() заставляет его пересчитать данные.
 */
object RefreshBus {
    val tick = MutableStateFlow(0L)
    fun bump() { tick.value = System.nanoTime() }
}

private fun loadShown(context: Context): Shown {
    // Ошибку расчёта показываем в самом виджете, иначе он молча остаётся со старым содержимым
    val plan = try {
        Planner.build(context)
    } catch (e: Exception) {
        Plan("Ошибка", "Ошибка: ${e.javaClass.simpleName}: ${e.message}", emptyList())
    }
    // Время расчёта: видно, что ↻ сработала, даже если данные те же
    val updated = LocalTime.now(ZoneId.of("Europe/Moscow")).format(DateTimeFormatter.ofPattern("HH:mm"))
    return Shown(plan, updated)
}

class TrainWidget : GlanceAppWidget() {
    //раскладка считается по реальному размеру виджета. Лаунчеры (Samsung, Xiaomi) отдают разные размеры для одинакового числа клеток
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Сначала считаем план, как раньше: первая же отрисовка получается со свежими данными
        val tick0 = RefreshBus.tick.value
        val first = withContext(Dispatchers.IO) { loadShown(context) }

        provideContent {
            val tick by RefreshBus.tick.collectAsState()
            val t = tick
            // Если, пока сессия виджета жива, пришёл сигнал bump(), данные пересчитываются заново
            val shown by produceState(first, t) {
                if (t != tick0) value = withContext(Dispatchers.IO) { loadShown(context) }
            }
            val plan = shown.plan
            val updated = shown.updated

            val size = LocalSize.current
            // Масштаб шрифта в системе
            val fs = LocalContext.current.resources.configuration.fontScale.coerceAtLeast(0.5f)

            val pad = 8f
            val innerW = size.width.value - 2 * pad
            val body = size.height.value - 2 * pad - TITLE_H // высота под содержимое под заголовком
            val showClasses = size.width >= 240.dp && plan.rows.isNotEmpty()
            val classW = if (showClasses) (innerW * CLASS_SHARE).coerceIn(112f, 200f) else 0f
            val leftW = innerW - if (showClasses) classW + GAP else 0f
            val fit = fitTrains(body, leftW, plan.rows.size - 1)

            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(BG)
                    .cornerRadius(24.dp)
                    .padding(pad.dp)
                    .clickable(actionStartActivity<MainActivity>())
            ) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth().height(TITLE_H.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        plan.title,
                        modifier = GlanceModifier.defaultWeight(),
                        maxLines = 1,
                        style = TextStyle(fontSize = fsp(11f, fs), color = MUTED)
                    )
                    Text(updated, maxLines = 1, style = TextStyle(fontSize = fsp(10f, fs), color = MUTED))
                    // Кнопка обновления
                    Text(
                        "↻",
                        modifier = GlanceModifier
                            .padding(horizontal = 6.dp)
                            .clickable(actionRunCallback<RefreshAction>()),
                        style = TextStyle(fontSize = fsp(20f, fs), fontWeight = FontWeight.Bold, color = ACCENT)
                    )
                }

                if (plan.rows.isEmpty()) {
                    Text(plan.header, maxLines = 4, style = TextStyle(fontSize = fsp(12f, fs), color = FG))
                } else if (!showClasses) {
                    Trains(plan, fit, fs)
                } else {
                    Row(modifier = GlanceModifier.fillMaxSize()) {
                        Column(modifier = GlanceModifier.defaultWeight()) { Trains(plan, fit, fs) }
                        Spacer(GlanceModifier.width(GAP.dp))
                        Classes(plan, classW, body, fs)
                    }
                }
            }
        }
    }
}

private const val BTN_H = 30f // высота кнопки «Хочу домой» / «Обратно на пары» с отступом
private const val TITLE_H = 26f // высота строки с названием маршрута и кнопкой обновлнния
private const val GAP = 8f // промежуток между электричками и расписанием

// Доля ширины виджета под расписание
private const val CLASS_SHARE = 0.5f

// Шрифт в sp, не зависящий от масштаба шрифта в системе
private fun fsp(v: Float, fontScale: Float): TextUnit = (v / fontScale).sp

/**
 * Измерение текста системным шрифтом телефона. Ширина шрифта у Samsung, Xiaomi и других разная,
 * Возвращается ширина в долях размера шрифта
 */
private object Em {
    private val regular = Paint().apply { typeface = Typeface.DEFAULT; textSize = 100f }
    private val bold = Paint().apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textSize = 100f }
    private const val MARGIN = 1.07f // небольшой запас на разницу измерения и отрисовки

    fun regular(s: String) = regular.measureText(s) / 100f * MARGIN
    fun bold(s: String) = bold.measureText(s) / 100f * MARGIN
}

/** Размеры шрифтов электричек и число дополнительных строк*/
private class Fit(val big: Float, val head: Float, val row: Float, val extra: Int)

private fun fitTrains(body: Float, leftW: Float, wantExtra: Int): Fit {
    // Самый крупный шрифт, при котором «88:88 → 88:88» помещается в одну строку (цифры берём самые широкие)
    val digits = Em.bold("88:88")
    val arrow = Em.regular(" → ")
    var big = 40f
    while (big > 14f && 2 * digits * big + arrow * (big * 0.45f).coerceIn(10f, 15f) > leftW) big -= 0.5f
    while (true) {
        val head = (big * 0.45f).coerceIn(10f, 15f)
        val row = (big * 0.75f).coerceIn(12f, 30f)
        val fixed = big * 1.25f + 6f + head * 2.6f // крупная строка, отступы и подпись в две строки
        val need = fixed + wantExtra.coerceAtLeast(0) * row * 1.3f
        if (need <= body || big <= 14f) {
            val extra = ((body - fixed) / (row * 1.3f)).toInt().coerceIn(0, wantExtra.coerceAtLeast(0))
            return Fit(big, head, row, extra)
        }
        big -= 1f
    }
}

// Электрички
@Composable
private fun Trains(plan: Plan, f: Fit, fs: Float) {
    val first = plan.rows.first()
    // электричка крупно: отправление - прибытие
    // Зелёная — самая ,близкая из успевающих к паре
    val firstColor = if (first.last) ACCENT else FG
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(first.dep, style = TextStyle(fontSize = fsp(f.big, fs), fontWeight = FontWeight.Bold, color = firstColor))
        Text(" → ", style = TextStyle(fontSize = fsp(f.head, fs), color = MUTED))
        Text(first.arr, style = TextStyle(fontSize = fsp(f.big, fs), fontWeight = FontWeight.Bold, color = firstColor))
    }
    //к какой по счёту паре успеваем
    Spacer(GlanceModifier.height(2.dp))
    Text(plan.header, maxLines = 2, style = TextStyle(fontSize = fsp(f.head, fs), color = ACCENT))
    Spacer(GlanceModifier.height(4.dp))
    // Остальные (более поздние) электрички по строке на каждую, от ранних к поздним
    plan.rows.drop(1).take(f.extra).forEach { r ->
        val c = if (r.last) ACCENT else FG
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(r.dep, style = TextStyle(fontSize = fsp(f.row, fs), fontWeight = FontWeight.Bold, color = c))
            Text(" → ", style = TextStyle(fontSize = fsp(f.head, fs), color = MUTED))
            Text(r.arr, style = TextStyle(fontSize = fsp(f.row, fs), fontWeight = FontWeight.Bold, color = c))
        }
    }
}

// ширина колонки со временем
private fun timeWidth(sp: Float) = Em.regular("88:88→88:88") * (sp - 1f)

//ширина колонки с номером пары («2.»)
private fun numWidth(sp: Float) = Em.regular("8.") * sp + 4f

// место под название в строке
private fun nameSpace(sp: Float, width: Float) = width - numWidth(sp) - timeWidth(sp) - 6f

// сколько строк займёт название(не помещается даже в две, будет обрезано)*/
private fun nameLines(name: String, sp: Float, width: Float): Int {
    val space = nameSpace(sp, width)
    val longestWord = name.split(' ').maxOf { Em.regular(it) } * sp
    return when {
        Em.regular(name) * sp <= space -> 1
        // Перенос идёт по словам, поэтому в две строки влезает чуть меньше, чем 2 × ширина
        Em.regular(name) * sp <= space * 1.8f && longestWord <= space -> 2
        else -> 3
    }
}

/**
 * Колонка расписания дня: «2.  Название предмета   10:40-12:10». Номер стоит в колонке,
 * время идёт справа во всю свою длину, название занимает остаток; длинное название
 * переносится на вторую строку, дальше обрезается. Узкая колонка: «2.Пара 10:40→12:10». Целевая пара зелёная,
 * список идёт с неё; пар показывается столько, сколько помещается по высоте. Шрифт подбирается самый
 * крупный из тех, при которых все пары влезают
 */
@Composable
private fun Classes(plan: Plan, width: Float, body: Float, fs: Float) {
    val from = plan.classes.indexOfFirst { it.hi }.coerceAtLeast(0)
    val shown = plan.classes.drop(from)
    // Под списком пар может стоять кнопка, ей нужно место
    val btn = plan.modeButton
    val listBody = if (btn == ModeButton.NONE) body else body - BTN_H

    // Самый крупный шрифт, при котором все пары помещаются по высоте. Сначала ищем такой, чтобы
    // каждое название влезло в одну строку; если названия длинные, разрешаем две строки.
    val names = shown.map { it.name.ifBlank { "Пара" } }
    var sp = if (shown.isEmpty()) 14f else 11f
    search@ for (maxLines in 1..2) {
        for (cand in 16 downTo 11) {
            val s = cand.toFloat()
            val lines = names.map { nameLines(it, s, width) }
            val linesAvail = ((listBody - s * 1.3f - 2f) / (s * 1.3f)).toInt()
            if (lines.all { it <= maxLines } && lines.sum() <= linesAvail) {
                sp = s
                break@search
            }
        }
    }
    val timeSp = sp - 1f
    val lineH = sp * 1.3f
    val numW = numWidth(sp)
    val showNames = nameSpace(sp, width) >= 60f
    var linesLeft = ((listBody - lineH - 2f) / lineH).toInt().coerceAtLeast(1)

    Column(modifier = GlanceModifier.width(width.dp)) {
        Text(plan.classTitle, maxLines = 1, style = TextStyle(fontSize = fsp(sp, fs), color = MUTED))
        Spacer(GlanceModifier.height(2.dp))
        if (plan.classes.isEmpty()) {
            Text("Пар нет", style = TextStyle(fontSize = fsp(sp, fs), color = FG))
        }
        for (c in shown) {
            val color = if (c.hi) ACCENT else FG
            if (!showNames) {
                if (linesLeft < 1) break
                linesLeft -= 1
                Text(
                    "${c.num}.Пара ${c.from}→${c.to}",
                    maxLines = 1,
                    style = TextStyle(fontSize = fsp(sp, fs), color = color)
                )
                continue
            }
            val name = c.name.ifBlank { "Пара" }
            val lines = nameLines(name, sp, width).coerceAtMost(2)
            if (linesLeft < lines) break
            linesLeft -= lines
            // Сколько символов поместится в две строки, если название придётся обрезать
            val cap = (nameSpace(sp, width) / (Em.regular(name) / name.length * sp)).toInt().coerceAtLeast(4)
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                Text(
                    "${c.num}.",
                    modifier = GlanceModifier.width(numW.dp),
                    style = TextStyle(fontSize = fsp(sp, fs), color = color)
                )
                Text(
                    name.cut(2 * cap - 2),
                    modifier = GlanceModifier.defaultWeight(),
                    maxLines = 2,
                    style = TextStyle(fontSize = fsp(sp, fs), color = color)
                )
                // Время без фиксированной ширины: оно занимает сколько нужно и не обрезается
                // на любом шрифте, а название получает всё остальное место.
                Text(
                    "${c.from}→${c.to}",
                    maxLines = 1,
                    style = TextStyle(fontSize = fsp(timeSp, fs), color = color)
                )
            }
        }
        // Кнопка включения/выключения режима «Домой» под расписанием
        if (btn != ModeButton.NONE) {
            Spacer(GlanceModifier.height(4.dp))
            Text(
                if (btn == ModeButton.WANT_HOME) "Хочу домой" else "Обратно на пары",
                maxLines = 1,
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(BTN_BG)
                    .cornerRadius(10.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .clickable(
                        actionRunCallback<HomeModeAction>(
                            actionParametersOf(HOME_KEY to (btn == ModeButton.WANT_HOME))
                        )
                    ),
                style = TextStyle(
                    fontSize = fsp(12f, fs), fontWeight = FontWeight.Bold,
                    color = ACCENT, textAlign = TextAlign.Center
                )
            )
        }
    }
}

private fun String.cut(n: Int) = if (length > n) take(n - 1).trimEnd() + "…" else this

private val HOME_KEY = ActionParameters.Key<Boolean>("home")

/** Кнопки «Хочу домой» (home = true) и «Обратно на пары» (home = false). */
class HomeModeAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val p = Prefs(context)
        val on = parameters[HOME_KEY] ?: false
        p.manualHomeDate = if (on) LocalDate.now(ZoneId.of("Europe/Moscow")).toString() else ""
        RefreshBus.bump()
        TrainWidget().updateAll(context)
    }
}

//  Обновление, не чаще раза в 5 секунд.
class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val p = Prefs(context)
        // Сбрасываем кэш электричек, говорим виджету перезагрузить данные и перерисовываем.
        withContext(Dispatchers.IO) { YandexApi.forceRefresh(p) }
        RefreshBus.bump()
        TrainWidget().updateAll(context)

        // Расписание пар с сайта университета может грузиться долго (таймауты до минуты),
        // поэтому оно идёт в самом конце и не задерживает кнопку.
        if (p.autoSync && p.group.isNotBlank() &&
            System.currentTimeMillis() - p.lessonsAt > 5_000L
        ) {
            val synced = withContext(Dispatchers.IO) { runCatching { Schedule.sync(p) }.isSuccess }
            if (synced) {
                RefreshBus.bump()
                TrainWidget().updateAll(context)
            }
        }
    }
}

class TrainWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TrainWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        UpdateWorker.schedule(context)
        UpdateWorker.refreshNow(context)
    }
}