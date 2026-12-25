package kanlu

/** 最近發生的事，供使用者複製回報。只留在記憶體，關掉就沒了 */
object Diary {
    private const val MOST = 300
    private val lines = ArrayDeque<String>()
    private val states = LinkedHashMap<String, String>()

    fun note(text: String) {
        lines += "${time()} $text"
        if (lines.size > MOST) lines.removeFirst()
    }

    /** 同一件事只在改變時記一次 */
    fun state(name: String, value: String) {
        if (states.put(name, value) != value) note("$name：$value")
    }

    fun text() = lines.joinToString("\n")

    /** 台灣時間 */
    private fun time(): String {
        val s = (wallClock() / 1000 + 8 * 3600) % 86_400
        return listOf(s / 3600, s / 60 % 60, s % 60).joinToString(":") { it.toString().padStart(2, '0') }
    }
}
