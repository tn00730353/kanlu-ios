package kanlu

import kotlin.reflect.KProperty

/** 行駛頁風的顏色 */
enum class Tint(val label: String, val tone: Int) {
    WHITE("銀白", 0xDBEBF2),
    GREY("銀灰", 0xA6AEB3),
    SLATE("灰藍", 0x7C9FC0),
    GOLD("金色", 0xF2C46E),
    SKY("天藍", 0x7CC0FF),
    MINT("薄荷綠", 0x7FE0B4),
    VIOLET("淡紫", 0xB09CFF),
    PINK("粉色", 0xF5B5CC);

    companion object {
        /** 1.0.0（2）的順序：四種固定的顏色、四種車色 */
        fun old(i: Int) = listOf(WHITE, SKY, MINT, VIOLET, GREY, GREY, WHITE, SLATE).getOrElse(i) { WHITE }.ordinal
    }
}

/** 使用者設定；修改後立即生效 */
object Options {
    private class Number(private val key: String, private val default: Int) {
        operator fun getValue(owner: Any?, property: KProperty<*>) = Store.int(key, default)
        operator fun setValue(owner: Any?, property: KProperty<*>, value: Int) = Store.set(key, value)
    }

    var moto: Boolean
        get() = Store.int("mode", 0) == 1
        set(v) = Store.set("mode", if (v) 1 else 0)
    val mode get() = if (moto) RideMode.MOTO else RideMode.CAR

    /** 0 語音、1 只有提示音、2 關閉 */
    var voice by Number("voice", 0)
    /** 相對於手機音量：0 小聲一點、1 一般、2 大聲一點 */
    var level: Int
        get() = Store.int("level", if (Store.int("volume", 2) == 0) 0 else 1)
        set(v) = Store.set("level", v)
    var speaker by Number("speaker", 0)
    /** 0 慢、1 標準、2 快 */
    var rate by Number("voiceRate", 1)
    /** 播報時的音樂：0 降低音量、1 暫停、2 不變 */
    var music by Number("music", 0)
    /** 1 表示播報前先放 0.7 秒靜音，喚醒藍牙耳機 */
    var bluetoothLead by Number("bluetoothLead", 0)
    /** 顏色，順序同 [Tint]；舊版的選擇換成最接近的 */
    var color: Int
        get() = Store.int("tint", Tint.old(Store.int("color", 0)))
        set(v) = Store.set("tint", v)
    /** 動態島與鎖定畫面：0 關閉、1 顯示、2 接近測速點時自動展開 */
    var island by Number("island", 2)

    /** 恢復所有調整項目；標記的測速點與下載的圖資保留 */
    fun reset() {
        Store.clear(setOf("marked", "muted", "roadsFile"))
        cached = null
    }

    fun tone(t: Tone) = Store.int("tone_${t.key}", 0)
    fun setTone(t: Tone, style: Int) = Store.set("tone_${t.key}", style)

    fun isOn(kind: CamKind) = Store.int("kind_${kind.name}", 1) == 1
    fun setOn(kind: CamKind, on: Boolean) = Store.set("kind_${kind.name}", if (on) 1 else 0)

    private var cached: Pair<RideMode, AlertOptions>? = null

    /** 目前模式的播報選項；汽車與機車各有一份 */
    var alerts: AlertOptions
        get() {
            val m = mode
            cached?.let { if (it.first == m) return it.second }
            val d = AlertOptions.defaults(m)
            val k = m.name
            return AlertOptions(
                Store.text("${k}_stages", d.stages.joinToString(",")).split(',').mapNotNull { it.toIntOrNull() }.toSet(),
                Detail.entries[Store.int("${k}_detail", d.detail.ordinal).coerceIn(Detail.entries.indices)],
                Store.int("${k}_tolerance", d.tolerance), Store.int("${k}_overRepeat", d.overRepeat), Store.int("${k}_beep", d.beep), Store.int("${k}_pass", d.pass),
                Store.int("${k}_speed", if (d.saySpeed) 1 else 0) == 1, Store.int("${k}_section", if (d.sectionReport) 1 else 0) == 1, Store.int("${k}_cap", d.cap)
            ).also { cached = m to it }
        }
        set(v) {
            val k = mode.name
            Store.set("${k}_stages", v.stages.joinToString(","))
            Store.set("${k}_detail", v.detail.ordinal)
            Store.set("${k}_tolerance", v.tolerance)
            Store.set("${k}_overRepeat", v.overRepeat)
            Store.set("${k}_beep", v.beep)
            Store.set("${k}_pass", v.pass)
            Store.set("${k}_speed", if (v.saySpeed) 1 else 0)
            Store.set("${k}_section", if (v.sectionReport) 1 else 0)
            Store.set("${k}_cap", v.cap)
            cached = null
        }

    private inline fun edit(change: AlertOptions.() -> AlertOptions) {
        alerts = alerts.change()
    }

    // 畫面逐項調整用
    var detail
        get() = alerts.detail.ordinal
        set(v) = edit { copy(detail = Detail.entries[v]) }
    var tolerance
        get() = alerts.tolerance
        set(v) = edit { copy(tolerance = v) }
    var overRepeat
        get() = alerts.overRepeat
        set(v) = edit { copy(overRepeat = v) }
    var beep
        get() = alerts.beep
        set(v) = edit { copy(beep = v) }
    var pass
        get() = alerts.pass
        set(v) = edit { copy(pass = v) }
    var saySpeed
        get() = alerts.saySpeed
        set(v) = edit { copy(saySpeed = v) }
    var sectionReport
        get() = alerts.sectionReport
        set(v) = edit { copy(sectionReport = v) }
    var cap
        get() = alerts.cap
        set(v) = edit { copy(cap = v) }
    val stages get() = alerts.stages.sortedDescending()

    fun toggleStage(meters: Int) {
        val now = alerts
        val next = if (meters in now.stages) now.stages - meters else now.stages + meters
        // 至少留一個距離，否則完全不會提醒
        if (next.isNotEmpty()) alerts = now.copy(stages = next)
    }
}
