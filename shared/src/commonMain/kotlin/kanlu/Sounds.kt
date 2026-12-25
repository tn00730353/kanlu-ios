// 由 scripts/sync_core.py 產生，請改安卓版的原始檔
package kanlu

/** 可選的播報聲音；片段在 assets/voice/[id]。 */
class Speaker(val id: String, val name: String, val note: String)

/** 提示音的用途；[key] 為設定與檔名用字。 */
enum class Tone(val key: String, val label: String, val note: String) {
    DETECT("detect", "發現測速點", "進入播報距離"),
    NEAR("near", "接近", "最後一段距離"),
    OVER("over", "超速", ""),
    PASS("pass", "通過", ""),
    BEEP("beep", "倒數", "最後 150 公尺");

    /** 試聽用的片段 */
    val sample: List<String>
        get() = if (this == BEEP) listOf("sfx_beep", "sfx_beep", "sfx_beep2", "sfx_beep2") else listOf("sfx_$key")
}

object Sounds {
    val SPEAKERS = listOf(
        Speaker("calm", "沉穩男聲", "台灣口音，略帶捲舌"),
        Speaker("mature", "渾厚男聲", "台灣口音，年紀較長，略帶捲舌"),
        Speaker("clear", "清亮女聲", "台灣口音，音調較高"),
        Speaker("brisk", "俐落女聲", "台灣口音")
    )
    private val STYLES = listOf("classic" to "原本", "marimba" to "木琴", "bell" to "鐘聲", "piano" to "鋼琴", "drop" to "水滴",
        "soft" to "柔和", "digital" to "電子", "sonar" to "聲納", "wood" to "木魚", "chime" to "風鈴", "" to "無",
        "dash" to "儀表板", "nav" to "導航", "detector" to "測速器", "parking" to "倒車", "blinker" to "方向燈",
        "shutter" to "快門", "scan" to "掃描", "toll" to "感應", "alert" to "警示")
    val STYLE_NAMES = STYLES.map { it.second }
    /** 不發聲；設定存的是順序，所以留在原本的位置，新款式一律往後加 */
    const val NONE = 10
    /** 選單上的分組 */
    val GROUPS = listOf("樂器" to (0 until NONE).toList(), "行車音效" to (NONE + 1..STYLES.lastIndex).toList())

    /** 片段名稱對應的檔案；null 表示該用途設為不發聲。 */
    fun file(clip: String, speaker: Int, style: (Tone) -> Int): String? {
        if (clip == "silence") return "sfx/silence.mp3"
        if (!clip.startsWith("sfx_")) return "voice/${SPEAKERS[speaker.coerceIn(SPEAKERS.indices)].id}/$clip.mp3"
        val event = clip.removePrefix("sfx_")
        val tone = Tone.entries.first { it.key == event.removeSuffix("2") }
        val i = style(tone)
        return if (i == NONE) null else "sfx/${STYLES[i.coerceIn(STYLES.indices)].first}_$event.mp3"
    }
}
