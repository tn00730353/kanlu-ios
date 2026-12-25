package kanlu

import kotlin.reflect.KProperty

/** 機車模式的圖案與車色；同一款車的各種車色名稱相同，畫面上用色點選。[tone] 為行駛頁風的顏色 */
enum class Ride(val label: String, val icon: String, val tone: Int) {
    PLAIN("一般機車", "mode_moto", 0xDBEBF2),
    PULSE_1("Pulse Ultra", "ride_pulse_1", 0xD3DDE6),
    PULSE_2("Pulse Ultra", "ride_pulse_2", 0x8FA0AE),
    PULSE_3("Pulse Ultra", "ride_pulse_3", 0xFFFFFF),
    LX("LX125", "ride_lx", 0xB4CDD6);

    companion object {
        fun at(i: Int) = entries.getOrElse(i) { PLAIN }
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
    /** 0 小、1 中、2 大、3 最大；只調播報本身，不動手機音量 */
    var volume by Number("volume", 2)
    var speaker by Number("speaker", 0)
    /** 0 慢、1 標準、2 快 */
    var rate by Number("voiceRate", 1)
    /** 播報時的音樂：0 降低音量、1 暫停、2 不變 */
    var music by Number("music", 0)
    /** 1 表示偵測時螢幕保持開啟 */
    var keepScreen by Number("keepScreen", 1)
    /** 1 表示播報前先放 0.7 秒靜音，喚醒藍牙耳機 */
    var bluetoothLead by Number("bluetoothLead", 0)
    /** 1 表示行駛頁的風隨車速流動 */
    var wind by Number("wind", 1)
    /** 平常的風是什麼顏色：0 到 3 為固定的顏色、4 為愛車的車色 */
    var windColor by Number("windColor", 0)
    /** 愛車，順序同 Ride */
    var ride by Number("ride", 0)
    /** 玻璃：0 通透、1 標準、2 霧面 */
    var glass by Number("glass", 0)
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
