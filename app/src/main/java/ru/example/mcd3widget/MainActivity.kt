package ru.example.mcd3widget

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val dark = isSystemInDarkTheme()
            val ctx = LocalContext.current
            val scheme = when {
                Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(ctx)
                Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(ctx)
                dark -> darkColorScheme()
                else -> lightColorScheme()
            }
            MaterialTheme(colorScheme = scheme) {
                Surface(Modifier.fillMaxSize()) { Screen(Prefs(applicationContext)) }
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Screen(p: Prefs) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var alarmsOn by remember { mutableStateOf(p.alarmsEnabled) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    // С Android 13 уведомления (а значит и звонок будильника) нужно разрешить
    fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(Unit) { if (alarmsOn) requestNotifications() }

    var group by remember { mutableStateOf(p.group) }
    var autoSync by remember { mutableStateOf(p.autoSync) }
    var walk by remember { mutableFloatStateOf(p.walkMin.toFloat()) }
    var buffer by remember { mutableFloatStateOf(p.bufferMin.toFloat()) }
    var fromCode by remember { mutableStateOf(p.fromCode) }
    var toCode by remember { mutableStateOf(p.toCode) }
    var fromName by remember { mutableStateOf(p.fromName) }
    var toName by remember { mutableStateOf(p.toName) }
    var apiKey by remember { mutableStateOf(p.apiKey) }
    val times = remember { mutableStateListOf<String>().apply { for (d in 1..7) add(p.firstClass(d)) } }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    val timeRe = remember { Regex("^\\d{1,2}:\\d{2}$") }

    fun persist() {
        p.group = group.trim()
        p.autoSync = autoSync
        p.alarmsEnabled = alarmsOn
        p.walkMin = walk.roundToInt()
        p.bufferMin = buffer.roundToInt()
        p.fromCode = fromCode.trim()
        p.toCode = toCode.trim()
        p.fromName = fromName.trim()
        p.toName = toName.trim()
        p.apiKey = apiKey.trim()
        times.forEachIndexed { i, v -> p.setFirstClass(i + 1, v.trim()) }
        p.clearCache()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("КапиВиджет", style = MaterialTheme.typography.headlineMedium)

        SectionCard("Расписание пар") {
            OutlinedTextField(
                value = group,
                onValueChange = { group = it },
                label = { Text("Номер группы, например 231-321") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Обновлять с сайта автоматически", modifier = Modifier.weight(1f))
                Switch(checked = autoSync, onCheckedChange = { autoSync = it })
            }
            Button(
                enabled = !busy && group.isNotBlank(),
                onClick = {
                    persist()
                    busy = true
                    status = "Загружаю…"
                    scope.launch {
                        status = withContext(Dispatchers.IO) {
                            try {
                                val n = Schedule.sync(p)
                                val today = Schedule.firstClass(p, LocalDate.now(ZoneId.of("Europe/Moscow")))
                                "Готово: пар в неделе — $n. Сегодня первая пара: " + (today?.toString() ?: "пар нет")
                            } catch (e: Exception) {
                                "Не получилось: ${e.message}"
                            }
                        }
                        busy = false
                    }
                }
            ) { Text(if (busy) "Загружаю…" else "Загрузить с сайта") }
            if (status.isNotBlank()) {
                Text(status, style = MaterialTheme.typography.bodySmall)
            }
        }

        SectionCard("Дорога") {
            Text("От станции до корпуса: ${walk.roundToInt()} мин")
            Slider(value = walk, onValueChange = { walk = it }, valueRange = 5f..30f, steps = 24)
            Text("Запас до начала пары: ${buffer.roundToInt()} мин")
            Slider(value = buffer, onValueChange = { buffer = it }, valueRange = 0f..30f, steps = 29)
        }

        SectionCard("Будильники") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Предлагать будильники вечером", modifier = Modifier.weight(1f))
                Switch(
                    checked = alarmsOn,
                    onCheckedChange = {
                        alarmsOn = it
                        p.alarmsEnabled = it
                        if (it) {
                            requestNotifications()
                            UpdateWorker.refreshNow(ctx)
                        } else {
                            AlarmPlanner.disable(ctx)
                        }
                    }
                )
            }
            Text(
                "Вечером придёт уведомление: нажмите на него, и в «Часах» появятся будильники за 1 ч 30 мин, " +
                    "1 ч 20 мин, 1 ч 15 мин и 1 ч 10 мин до последней электрички, на которой успеваете к первой паре завтра.",
                style = MaterialTheme.typography.bodySmall
            )
            Text(AlarmPlanner.describeNext(p), style = MaterialTheme.typography.bodySmall)
            Button(
                onClick = {
                    ctx.startActivity(
                        Intent(ctx, SetAlarmsActivity::class.java).putExtra(SetAlarmsActivity.EXTRA_FORCE, true)
                    )
                }
            ) { Text("Поставить будильники на завтра") }
        }


        Button(
            onClick = {
                persist()
                UpdateWorker.schedule(ctx)
                UpdateWorker.refreshNow(ctx)
                status = "Сохранено"
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Сохранить и обновить виджет") }

        Text(
            "Данные о рейсах предоставлены сервисом Яндекс.Расписания",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
