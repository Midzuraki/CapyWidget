package ru.example.mcd3widget

import android.content.Context

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("mcd3", Context.MODE_PRIVATE)

    private fun str(key: String, def: String) =
        sp.getString(key, null)?.takeIf { it.isNotBlank() } ?: def

    /** Свой ключ (необязательно). Если пусто, берётся ключ из сборки. */
    var apiKey: String
        get() = sp.getString("apiKey", "") ?: ""
        set(v) { sp.edit().putString("apiKey", v).apply() }

    fun effectiveApiKey(): String = apiKey.ifBlank { BuildConfig.YANDEX_API_KEY }

    var fromCode: String
        get() = str("fromCode", "s9603486") // Сходня
        set(v) { sp.edit().putString("fromCode", v).apply() }

    var toCode: String
        get() = str("toCode", "s9601647") // Электрозаводская
        set(v) { sp.edit().putString("toCode", v).apply() }

    var fromName: String
        get() = str("fromName", "Сходня")
        set(v) { sp.edit().putString("fromName", v).apply() }

    var toName: String
        get() = str("toName", "Электрозаводская")
        set(v) { sp.edit().putString("toName", v).apply() }

    var walkMin: Int
        get() = sp.getInt("walkMin", 15)
        set(v) { sp.edit().putInt("walkMin", v).apply() }

    var bufferMin: Int
        get() = sp.getInt("bufferMin", 10)
        set(v) { sp.edit().putInt("bufferMin", v).apply() }

    /** Номер группы на rasp.dmami.ru */
    var group: String
        get() = sp.getString("group", "") ?: ""
        set(v) { sp.edit().putString("group", v).apply() }

    var autoSync: Boolean
        get() = sp.getBoolean("autoSync", true)
        set(v) { sp.edit().putBoolean("autoSync", v).apply() }

    /** Разобранное расписание группы (JSON-массив), см. Schedule */
    var lessons: String
        get() = sp.getString("lessons", "") ?: ""
        set(v) { sp.edit().putString("lessons", v).apply() }

    var lessonsAt: Long
        get() = sp.getLong("lessonsAt", 0L)
        set(v) { sp.edit().putLong("lessonsAt", v).apply() }

    /** Ручной запасной вариант. dayOfWeek: 1 = пн ... 7 = вс. "HH:mm" или пусто. */
    fun firstClass(dayOfWeek: Int): String = sp.getString("day$dayOfWeek", "") ?: ""
    fun setFirstClass(dayOfWeek: Int, v: String) { sp.edit().putString("day$dayOfWeek", v).apply() }

    fun getCache(key: String): String? = sp.getString("cache_$key", null)
    fun putCache(key: String, body: String) { sp.edit().putString("cache_$key", body).apply() }
    /** Очищает кэш электричек вместе с метками времени */
    fun clearCache() {
        val e = sp.edit()
        sp.all.keys.filter { it.startsWith("cache_") || it.startsWith("cacheAt") }.forEach { e.remove(it) }
        e.apply()
    }

    /** Лимиты запросов к Яндексу */
    var lastFailAt: Long
        get() = sp.getLong("lastFailAt", 0L)
        set(v) { sp.edit().putLong("lastFailAt", v).apply() }

    var reqDay: String
        get() = sp.getString("reqDay", "") ?: ""
        set(v) { sp.edit().putString("reqDay", v).apply() }

    var reqCount: Int
        get() = sp.getInt("reqCount", 0)
        set(v) { sp.edit().putInt("reqCount", v).apply() }

    /** Какой набор будильников уже поставили в «Часах» и какой уже предлагали уведомлением. */
    var alarmsSetKey: String
        get() = sp.getString("alarmsSetKey", "") ?: ""
        set(v) { sp.edit().putString("alarmsSetKey", v).apply() }

    var alarmsOfferedKey: String
        get() = sp.getString("alarmsOfferedKey", "") ?: ""
        set(v) { sp.edit().putString("alarmsOfferedKey", v).apply() }

    /** Предлагать будильники перед последней электричкой (включено по умолчанию). */
    var alarmsEnabled: Boolean
        get() = sp.getBoolean("alarmsEnabled", true)
        set(v) { sp.edit().putBoolean("alarmsEnabled", v).apply() }

    /** Рассчитанные будильники (JSON) и «подпись» исходных данных, по которой видно, нужен ли пересчёт. */
    var alarmsJson: String
        get() = sp.getString("alarmsJson", "[]") ?: "[]"
        set(v) { sp.edit().putString("alarmsJson", v).apply() }

    var alarmsSig: String
        get() = sp.getString("alarmsSig", "") ?: ""
        set(v) { sp.edit().putString("alarmsSig", v).apply() }

    var alarmsAt: Long
        get() = sp.getLong("alarmsAt", 0L)
        set(v) { sp.edit().putLong("alarmsAt", v).apply() }

    /** Дата (ISO), на которую кнопкой «Хочу домой» включён режим «Домой»; пусто, если не включён. */
    var manualHomeDate: String
        get() = sp.getString("manualHomeDate", "") ?: ""
        set(v) { sp.edit().putString("manualHomeDate", v).apply() }

    /** Всё, что получено раньше этого момента, считается устаревшим (ставит кнопка ↻). */
    var staleBefore: Long
        get() = sp.getLong("staleBefore", 0L)
        set(v) { sp.edit().putLong("staleBefore", v).apply() }

    /** Когда кнопку ↻ нажимали в последний раз (защита от частых нажатий). */
    var lastForceAt: Long
        get() = sp.getLong("lastForceAt", 0L)
        set(v) { sp.edit().putLong("lastForceAt", v).apply() }

    fun getCacheAt(key: String): Long = sp.getLong("cacheAt$key", 0L)
    fun setCacheAt(key: String, v: Long) { sp.edit().putLong("cacheAt$key", v).apply() }
}