package ru.example.mcd3widget

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import android.app.NotificationManager
import android.content.Intent

/**
 * Невидимый экран: по очереди просит системные «Часы» создать будильники.
 * Запускается нажатием на уведомление или кнопкой в настройках (так Android разрешает
 * открывать экран «Часов»). Каждый следующий будильник ставится, когда «Часы» вернули управление.
 */
class SetAlarmsActivity : ComponentActivity() {
    private val queue = ArrayDeque<Intent>()
    private var done = 0
    private var key = ""

    private val launcher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { next() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = Prefs(this)
        val list = AlarmPlanner.upcoming(p)
        if (list.isEmpty()) {
            toast("Нет будильников на ближайшие 24 часа: завтра нет пар или нет электрички, на которой успеть")
            finish()
            return
        }
        key = AlarmPlanner.setKey(list)
        // Из уведомления повторно не ставим те же будильники; кнопка в настройках ставит всегда
        if (!intent.getBooleanExtra(EXTRA_FORCE, false) && key == p.alarmsSetKey) {
            toast("Эти будильники уже поставлены. Удалить или поменять их можно в «Часах»")
            finish()
            return
        }
        list.forEach { queue.add(AlarmPlanner.alarmIntent(it)) }
        next()
    }

    private fun next() {
        val intent = queue.removeFirstOrNull()
        if (intent == null) {
            if (done > 0) {
                Prefs(this).alarmsSetKey = key
                getSystemService(NotificationManager::class.java).cancel(AlarmPlanner.NOTIF_ID)
                toast("Поставлено будильников: $done")
            }
            finish()
            return
        }
        try {
            launcher.launch(intent)
            done++
        } catch (e: Exception) {
            toast("Не удалось открыть приложение «Часы»")
            finish()
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
        const val EXTRA_FORCE = "force"
    }
}
