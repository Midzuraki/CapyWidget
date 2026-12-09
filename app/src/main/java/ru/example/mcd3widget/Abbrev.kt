package ru.example.mcd3widget
object Abbrev {
    private val RULES: List<Pair<Regex, String>> = listOf(
        "основы российской государственности" to "Основы рос. гос-ти",
        "введение в проектную деятельность" to "Введение в ПД",
        "физическая культура и спорт" to "Физ-ра",
        "иностранный язык" to "Англ. язык",
        "основы теории и конструкции" to "Теория и конструкция",
        "искусственн\\p{L}* интел\\p{L}*" to "ИИ",
        "специальн\\p{L}*" to "Спец.",
        "промышленн\\p{L}*" to "пром.",
        "транспортн\\p{L}*" to "трансп.",
        "автомобил\\p{L}*" to "авто",
        "лабораторн\\p{L}*" to "лаб."
    ).map { (re, to) -> Regex(re, RegexOption.IGNORE_CASE) to to }

    fun short(name: String): String {
        var s = name.trim()
        for ((re, to) in RULES) {
            s = re.replace(s) { m ->
                when {
                    m.value.first().isUpperCase() -> to.replaceFirstChar { it.uppercase() }
                    to.drop(1).any { it.isLowerCase() } -> to.replaceFirstChar { it.lowercase() }
                    else -> to
                }
            }
        }
        s = s.replace(Regex("(\\d) п/г"), "\$1п/г")
        return s.replace(Regex("\\s+"), " ").trim()
    }
}