// 由 scripts/sync_core.py 產生，請改安卓版的原始檔
package kanlu

/** 顯示於手機與手環的測速狀態。 */
data class CamInfo(
    val type: String,
    val limit: Int,
    val distanceMeters: Int,
    val distanceText: String,
    val avgSpeed: Int,
    val currentSpeed: Int,
    /** 區分不同測速點，用來判斷是否需要重新提醒 */
    val id: String = "",
    val over: Boolean = false,
    /** 只顯示在手機上的補充說明 */
    val hint: String = "",
    val sign: Sign = Sign.FIXED,
    /** 慢車道另訂的速限；0 表示沒有或不知道。[limit] 是快車道或不分車道的 */
    val slow: Int = 0
) {
    val limitText: String
        get() = limitText(limit, slow)

    /** 手機畫面的標題；科技執法直接寫取締項目 */
    val title: String
        get() = if (sign.clip.isNotEmpty()) sign.title else type

    companion object {
        fun limitText(limit: Int, slow: Int, name: String = "速限") = when {
            limit > 0 && slow > 0 -> "快車道 $limit・慢車道 $slow"
            slow > 0 -> "慢車道 $slow"
            limit > 0 -> "$name $limit"
            else -> ""
        }
    }
}

/** 一次播報：依序播放的音檔。[urgent] 會略過排隊中的其他播報。 */
data class Cue(val clips: List<String>, val urgent: Boolean = false, /** 倒數提示音：正在播報時直接略過 */ val quiet: Boolean = false)

/** 提示音開始到唸出公尺數的時間；以實測車速扣掉這段路，唸到時的距離才正確 */
const val SPEECH_LEAD_SECONDS = 1.1

/** 播報內容的詳細程度 */
enum class Detail { FULL, NORMAL, BRIEF }

/** 播報選項；由使用者在「播報」頁調整，汽車與機車各有一份。 */
data class AlertOptions(
    /** 在哪些距離（公尺）播報 */
    val stages: Set<Int> = setOf(1000, 500, 300, 100),
    val detail: Detail = Detail.NORMAL,
    /** 超過速限多少 km/h 才提醒 */
    val tolerance: Int = 0,
    /** 持續超速時每隔幾秒重複；0 表示只報一次 */
    val overRepeat: Int = 8,
    /** 倒數提示音：0 關閉、1 超速時、2 一律 */
    val beep: Int = 1,
    /** 通過測速點：0 關閉、1 提示音、2 說「通過」、3 兩者 */
    val pass: Int = 3,
    /** 超速時一併報出目前車速 */
    val saySpeed: Boolean = true,
    /** 區間內每公里報均速與剩餘距離 */
    val sectionReport: Boolean = true,
    /** 自訂車速上限；0 表示不使用 */
    val cap: Int = 0
) {
    companion object {
        val STAGES = listOf(1000, 800, 500, 300, 200, 100)
        fun defaults(mode: RideMode) =
            if (mode == RideMode.MOTO) AlertOptions(stages = setOf(500, 300, 100), detail = Detail.BRIEF, beep = 2) else AlertOptions()
    }
}

/**
 * 決定何時播報什麼內容。純邏輯，不依賴 Android API，由 AlertPlannerTest 覆蓋。
 * 每到一個使用者選的距離就播報一次，最後 150 公尺可用提示音倒數；1000 與 800 公尺只在快速道路的車速下偵測得到。
 */
class AlertPlanner {
    companion object {
        private val SPOKEN_LIMITS = setOf(20, 25, 30, 35, 40, 50, 60, 70, 80, 90, 100, 110)
        /** 有錄音的慢車道速限 */
        private val SPOKEN_SLOW = setOf(30, 40, 50, 60)
        private const val SAME_PLACE_METERS = 120
        private const val SAME_PLACE_MS = 90_000L
        /** 同一個路口最多再接著講幾項 */
        private const val MAX_EXTRAS = 3
        private const val TECH_GAP_MS = 2_500L
        /** 輕軌沿線每個路口都有偵測，這段時間內只播報一次；畫面仍逐一顯示 */
        private const val LRT_REPEAT_MS = 3 * 60_000L
        private const val STAGE_SLACK = 15
        private const val BEEP_METERS = 150
        private const val BEEP_FAST_METERS = 70
        /** 「請減速」整句的最短間隔；其間只響提示音並報目前時速 */
        private const val SLOW_DOWN_MS = 60_000L
        private const val CAP_REPEAT_MS = 15_000L
        private val SPOKEN_SPEEDS = 20..150
        private const val ROAD_OVER_REPEAT_MS = 25_000L
        private const val ROAD_REPEAT_MS = 10 * 60_000L
        private const val ROAD_SHOW_MS = 12_000L
        private const val ROAD_LEAVE_MS = 20_000L
        const val ROAD_TYPE = "移動式測速路段"
        const val SECTION_TYPE = "區間測速中"
        /** 有錄音的區間全長，單位 0.1 公里 */
        val SPOKEN_TOTALS = setOf(5, 6, 7, 8, 9, 10, 12, 13, 18, 20, 29, 30, 32, 34, 38, 40, 50, 51, 60, 62, 70, 80, 83, 85, 89, 90, 100)

        private fun spoken(prefix: String, speed: Int) = if (speed in SPOKEN_SPEEDS) listOf(prefix, "speed_$speed") else emptyList()

        private fun withLimit(clip: String, limit: Int) = if (limit in SPOKEN_LIMITS) "${clip}_$limit" else clip
    }

    /** 行進中的區間測速；自通過公告設置點起，以實測位置累計距離。 */
    private class Section(val camera: SpeedCamera, val startedAt: Long) {
        var meters = 0.0
        /** 尚未播報的剩餘公里數 */
        var nextKm = (camera.sectionMeters - 1) / 1000
    }

    class Result(val info: CamInfo?, val cues: List<Cue>)

    private class Announced(val camera: SpeedCamera, var at: Long)

    private val recent = ArrayList<Announced>()
    private var camera: SpeedCamera? = null
    private var stage = 0
    private var lag = 0.0
    private var over = false
    private var overSpokenAt = Long.MIN_VALUE / 2
    private var overFullAt = Long.MIN_VALUE / 2
    private var overFullLimit = 0
    private var section: Section? = null
    private var sectionOverAt = Long.MIN_VALUE / 2
    private var capAt = Long.MIN_VALUE / 2
    private var techAt = Long.MIN_VALUE / 2
    private var lrtAt = Long.MIN_VALUE / 2
    private var lastPassAt = Long.MIN_VALUE / 2
    private var last: DoubleArray? = null

    private var road: MobileRoad? = null
    private var roadFixes = 0
    private var roadSeenAt = 0L
    private var roadShownAt = 0L
    private val roadSpoken = HashMap<String, Long>()

    /** 目前所在的移動式測速路段，供手機畫面持續顯示 */
    val currentRoad: MobileRoad?
        get() = road?.takeIf { roadFixes >= 3 }

    fun update(
        match: SpeedCameras.Match?, passed: SpeedCamera?, onRoad: MobileRoad?,
        lat: Double, lon: Double, speed: Int?, mode: RideMode, options: AlertOptions, now: Long, /** [match] 以外的科技執法 */ beside: List<SpeedCameras.Match> = emptyList(),
        /** 與 [match] 同一個路口的其他項目 */ together: List<SpeedCamera> = emptyList(), /** 定位取得後已經過的秒數，這段時間車子還在前進 */ lag: Double = 0.0
    ): Result {
        val cues = ArrayList<Cue>()
        this.lag = lag
        section?.let { s -> last?.let { s.meters += SpeedCameras.meters(it[0], it[1], lat, lon) } }
        last = doubleArrayOf(lat, lon)
        if (passed != null) onPassed(passed, options, now, cues)
        updateRoad(onRoad, now)

        val inSection = section != null
        val info = when {
            match != null && match.camera.kind != CamKind.TECH -> onCamera(match, together, speed, mode, options, now, cues)
            section != null -> onSection(section!!, speed, options, now, cues)
            match != null -> onCamera(match, together, speed, mode, options, now, cues)
            else -> onMobileRoad(speed, options, now, cues)
        }
        // 區間測速進行中時畫面留給區間，途中的科技執法一樣要講
        val tech = if (inSection && match != null && match.camera.kind == CamKind.TECH) listOf(match) + beside else beside
        onBeside(tech.map { it.camera }, now, cues)
        if (match == null) camera = null
        if (info == null) over = false
        if (options.cap > 0 && speed != null && speed > options.cap && info?.over != true && now - capAt >= CAP_REPEAT_MS) {
            capAt = now
            cues += Cue(listOf("sfx_over", "cap") + if (options.saySpeed) spoken("cur", speed) else emptyList(), urgent = true)
        }
        return Result(info, cues)
    }

    private fun onPassed(passed: SpeedCamera, options: AlertOptions, now: Long, cues: MutableList<Cue>) {
        if (passed.kind == CamKind.TECH) return
        // 北宜公路等處是一段接一段：前一段快走完時遇到下一段起點，直接換成下一段
        if (passed.sectionMeters > 0 && section.let { it == null || it.camera !== passed && it.meters > it.camera.sectionMeters * 0.7 }) {
            section = Section(passed, now)
            cues += Cue(listOf("sfx_pass", "section_in") + total(passed))
        } else if (options.pass > 0 && now - lastPassAt > 6_000) {
            cues += Cue(listOfNotNull("sfx_pass".takeIf { options.pass != 2 }, "passed".takeIf { options.pass >= 2 }))
        }
        lastPassAt = now
    }

    private fun onCamera(match: SpeedCameras.Match, together: List<SpeedCamera>, speed: Int?, mode: RideMode, options: AlertOptions, now: Long, cues: MutableList<Cue>): CamInfo {
        val cam = match.camera
        // 同一處快、慢車道各登錄一支時合起來看
        val same = listOf(cam) + together.filter { it.kind == cam.kind }
        // 只用公告寫明的速限，沒寫就不顯示也不判斷超速
        val limit = same.firstNotNullOfOrNull { it.mainLimit.takeIf { v -> v > 0 } } ?: 0
        val slowOwn = same.firstNotNullOfOrNull { it.slowLimit.takeIf { v -> v > 0 } } ?: 0
        // 只取締闖紅燈的與科技執法不管車速；汽車模式只在桿子就設在慢車道時才提
        val slow = when {
            cam.kind == CamKind.TECH || cam.kind == CamKind.RED -> 0
            slowOwn > 0 && (mode == RideMode.MOTO || cam.slowLimit > 0 && cam.mainLimit == 0) -> slowOwn
            else -> 0
        }.takeIf { limit == 0 || it < limit } ?: 0
        val meters = (match.meters - (speed ?: 0) / 3.6 * lag).toInt().coerceAtLeast(0)
        if (cam !== camera) {
            // 同一個路口的另一支：接續原本的播報進度
            val sameJunction = camera?.let { it.kind != CamKind.TECH && cam.kind != CamKind.TECH && near(it, cam) } == true
            camera = cam
            // 不同機關常重複登錄同一支照相，座標略有出入：同一處只播報一次
            if (!sameJunction) stage = if (announced(cam, now)) Int.MAX_VALUE else 0
            recent += Announced(cam, now)
        }
        recent.forEach { r -> if (r.camera === cam || together.any { it === r.camera }) r.at = now }
        // 前方測速點的速限可能與目前路段不同，接近時才判斷超速
        val judged = speed?.takeIf { meters <= if (it >= 75) 500 else 300 }
        // 進入判斷範圍後由超速提醒負責，兩邊不重複講「請減速」
        val tooFast = judged == null && limit > 0 && (speed ?: 0) > limit + options.tolerance
        speak(cam, extras(cam, together, now), limit, slow, (meters - (speed ?: 0) / 3.6 * SPEECH_LEAD_SECONDS).toInt().coerceAtLeast(0), tooFast, mode, options, now, cues)
        val isOver = checkOver(judged, limit, options, now, options.overRepeat * 1000L, cues)
        val beeping = options.beep == 2 || options.beep == 1 && isOver
        if (beeping && cam.kind != CamKind.TECH && meters in 1..BEEP_METERS && (speed ?: 0) >= 5) {
            cues += Cue(listOf(if (meters <= BEEP_FAST_METERS) "sfx_beep2" else "sfx_beep"), quiet = true)
        }
        val shown = meters / 10 * 10
        val text = cam.sign.note.ifEmpty { "$shown 公尺" }
        return CamInfo(cam.kind.label, limit, shown, text, 0, speed ?: 0, cam.address + cam.lat, isOver,
            listOf(totalText(cam), alsoText(cam, together)).filter { it.isNotEmpty() }.joinToString("\n"), cam.sign, slow)
    }

    /** 剛才已經播報過同一處；科技執法的取締項目不同時不算重複 */
    private fun announced(cam: SpeedCamera, now: Long): Boolean {
        recent.removeAll { now - it.at > SAME_PLACE_MS }
        return recent.any {
            it.camera.kind == cam.kind && (cam.kind != CamKind.TECH || it.camera.sign == cam.sign) &&
                (it.camera.limit == cam.limit || it.camera.limit == 0 || cam.limit == 0) &&
                SpeedCameras.meters(it.camera.lat, it.camera.lon, cam.lat, cam.lon) < SAME_PLACE_METERS
        }
    }

    private fun near(a: SpeedCamera, b: SpeedCamera) = SpeedCameras.meters(a.lat, a.lon, b.lat, b.lon) < SpeedCameras.JUNCTION

    private fun mark(cam: SpeedCamera, now: Long) {
        if (cam.kind == CamKind.TECH) techAt = now
        if (cam.sign == Sign.TECH_LRT) lrtAt = now
        recent += Announced(cam, now)
    }

    /** 同一個路口要跟著 [cam] 一起講的項目：每種一次，已經講過或已經包含在內的不講 */
    private fun extras(cam: SpeedCamera, together: List<SpeedCamera>, now: Long): List<SpeedCamera> {
        val fresh = together.filter { it.sign != cam.sign && !covered(it, cam) && !lrtSpoken(it, now) && !announced(it, now) }.distinctBy { it.sign }
        // 有寫明項目的就不必再講籠統的「科技執法」
        val named = fresh.filter { it.sign != Sign.TECH }
        return (if (cam.kind == CamKind.TECH || named.any { it.kind == CamKind.TECH }) named else fresh).sortedBy { it.kind == CamKind.TECH }.take(MAX_EXTRAS)
    }

    /** [cam] 的說法已經包含 [other]：闖紅燈及測速照相涵蓋測速與闖紅燈 */
    private fun covered(other: SpeedCamera, cam: SpeedCamera) = when (cam.kind) {
        CamKind.RED_SPEED -> other.kind == CamKind.FIXED || other.kind == CamKind.RED || other.sign == Sign.TECH_RED
        CamKind.RED -> other.sign == Sign.TECH_RED
        else -> false
    }

    /** 畫面上註明同一個路口還有什麼 */
    private fun alsoText(cam: SpeedCamera, together: List<SpeedCamera>): String {
        val names = together.filter { it.sign != cam.sign && !covered(it, cam) }.map { it.sign.title }.distinct()
        return if (names.isEmpty()) "" else "同路口：" + names.joinToString("、")
    }

    /** 畫面被其他測速點佔著時，途中的科技執法只播報一次；同一個路口的一起講，不同路口隔幾秒再講 */
    private fun onBeside(cams: List<SpeedCamera>, now: Long, cues: MutableList<Cue>) {
        val pending = ArrayList<SpeedCamera>()
        for (cam in cams) {
            val own = recent.lastOrNull { it.camera === cam }
            if (own != null) own.at = now
            else if (announced(cam, now) || lrtSpoken(cam, now)) recent += Announced(cam, now)
            else pending += cam
        }
        val first = pending.firstOrNull() ?: return
        if (now - techAt < TECH_GAP_MS) return
        val here = pending.filter { near(first, it) }
        speakTech(here.filter { it.sign != Sign.TECH }.ifEmpty { here }.distinctBy { it.sign }.take(MAX_EXTRAS + 1), now, cues)
        here.forEach { mark(it, now) }
    }

    private fun lrtSpoken(cam: SpeedCamera, now: Long) = cam.sign == Sign.TECH_LRT && now - lrtAt < LRT_REPEAT_MS

    private fun speakTech(cams: List<SpeedCamera>, now: Long, cues: MutableList<Cue>) {
        cams.forEach { mark(it, now) }
        cues += Cue(listOf("sfx_detect", cams.first().sign.clip) + cams.drop(1).map { it.sign.also })
    }

    private fun speak(cam: SpeedCamera, extras: List<SpeedCamera>, limit: Int, slow: Int, meters: Int, tooFast: Boolean, mode: RideMode, options: AlertOptions, now: Long, cues: MutableList<Cue>) {
        if (cam.kind == CamKind.TECH) {
            if (stage == 0 && !lrtSpoken(cam, now)) speakTech(listOf(cam) + extras, now, cues)
            stage = Int.MAX_VALUE
            return
        }
        val steps = options.stages
        val reached = steps.count { meters <= it + STAGE_SLACK }
        if (reached <= stage) return
        val first = stage == 0
        stage = reached
        val base = if (mode == RideMode.MOTO && cam.kind == CamKind.FIXED) "moto" else cam.kind.clip
        val clips = arrayListOf(if (reached == steps.size && !first) "sfx_near" else "sfx_detect")
        // 距離太近時不報公尺數，直接報種類與速限
        if (meters >= 80) clips += "dist_${((meters + 50) / 100 * 100).coerceAtMost(1000)}"
        when {
            first || options.detail == Detail.FULL -> clips += withLimit(base, limit)
            options.detail == Detail.NORMAL && tooFast && limit in SPOKEN_LIMITS -> clips += "limit_$limit"
        }
        if (first && slow in SPOKEN_SLOW) clips += "slow_$slow"
        if (first && options.detail != Detail.BRIEF) {
            clips += total(cam)
            if (cam.inTunnel) clips += "tunnel" else if (cam.nearSchool) clips += "school"
        }
        if (first) for (e in extras) {
            clips += if (e.kind == CamKind.TECH) e.sign.also else e.kind.clip
            if (e.kind == CamKind.SECTION && options.detail != Detail.BRIEF) clips += total(e)
            mark(e, now)
        }
        cues += Cue(clips)
    }

    /** 區間全長的語音；沒有錄到的長度取整數公里，並說「約」。 */
    private fun total(cam: SpeedCamera): List<String> {
        val tenths = round(cam.totalMeters / 100.0).toInt()
        return when {
            tenths == 0 -> emptyList()
            tenths in SPOKEN_TOTALS -> listOf("total_$tenths")
            tenths in 10..104 -> listOf("about_${round(tenths / 10.0)}")
            else -> emptyList()
        }
    }

    private fun totalText(cam: SpeedCamera) = when {
        cam.totalMeters == 0 -> ""
        cam.totalMeters < 1000 -> "全長 ${cam.totalMeters} 公尺"
        else -> "全長 " + oneDecimal(cam.totalMeters / 1000.0) + " 公里"
    }

    private fun checkOver(speed: Int?, limit: Int, options: AlertOptions, now: Long, repeat: Long, cues: MutableList<Cue>): Boolean {
        if (speed == null || limit <= 0) {
            over = false
            return false
        }
        // 降到門檻以下 3 km/h 才重新警戒，避免在邊緣反覆播報
        val threshold = limit + options.tolerance
        val before = over
        over = speed > if (before) threshold - 3 else threshold
        val due = if (repeat == 0L) !before else now - overSpokenAt >= repeat
        if (over && due) {
            overSpokenAt = now
            val full = limit != overFullLimit || now - overFullAt >= SLOW_DOWN_MS
            if (full) {
                overFullAt = now
                overFullLimit = limit
            }
            cues += Cue(listOf("sfx_over") + (if (full) listOf(withLimit("over", limit)) else emptyList()) + if (options.saySpeed) spoken("cur", speed) else emptyList(), urgent = true)
        }
        return over
    }

    private fun onSection(s: Section, speed: Int?, options: AlertOptions, now: Long, cues: MutableList<Cue>): CamInfo? {
        val left = s.camera.sectionMeters - s.meters
        val seconds = (now - s.startedAt) / 1000.0
        // 走完公告長度，或時間長到不可能仍在區間內（停車、已離開道路）
        if (left <= 0 || seconds > s.camera.sectionMeters / 1000.0 * 360) {
            section = null
            cues += Cue(listOf("sfx_pass", "section_out"))
            return null
        }
        val limit = s.camera.mainLimit
        val average = if (s.meters >= 200 && seconds > 5) round(s.meters / seconds * 3.6).toInt() else 0
        val isOver = average > limit + options.tolerance && limit > 0
        if (isOver && now - sectionOverAt >= SLOW_DOWN_MS) {
            sectionOverAt = now
            cues += Cue(listOf("sfx_over", "avg_over"), urgent = true)
        }
        if (left <= s.nextKm * 1000 && s.nextKm > 0) {
            val km = s.nextKm--
            // 被其他測速點佔住畫面而過了頭的，公里數已不正確
            if (options.sectionReport && average > 0 && left > km * 1000 - 150) cues += Cue(listOf("sfx_near") + (if (km <= 10) listOf("left_$km") else emptyList()) + spoken("avg", average))
        }
        val km = oneDecimal(left / 1000)
        return CamInfo(SECTION_TYPE, limit, 0, if (average > 0) "均速 $average・剩 $km 公里" else "剩 $km 公里", average, speed ?: 0, "S" + s.camera.address, isOver, pace(s, left, seconds, limit, average), Sign.SECTION)
    }

    /** 後段要維持多少均速，整段平均才不會超過速限。 */
    private fun pace(s: Section, left: Double, seconds: Double, limit: Int, average: Int): String {
        if (limit <= 0 || average <= limit) return if (average > 0) "均速正常" else ""
        val remaining = s.camera.sectionMeters / (limit / 3.6) - seconds
        val need = if (remaining > 0) (left / remaining * 3.6).toInt() else 0
        return if (need >= 10) "之後均速壓在 $need 以下" else "均速超標"
    }

    private fun updateRoad(found: MobileRoad?, now: Long) {
        if (found == null) {
            if (road != null && now - roadSeenAt > ROAD_LEAVE_MS) {
                road = null
                roadFixes = 0
            }
            return
        }
        if (found.name != road?.name) roadFixes = 0
        road = found
        roadFixes++
        roadSeenAt = now
    }

    private fun onMobileRoad(speed: Int?, options: AlertOptions, now: Long, cues: MutableList<Cue>): CamInfo? {
        val r = currentRoad ?: return null
        val spoken = roadSpoken[r.name]
        roadSpoken[r.name] = now
        if (spoken == null || now - spoken > ROAD_REPEAT_MS) {
            roadShownAt = now
            cues += Cue(listOf("sfx_detect", withLimit("mobile_road", r.limit)))
        }
        val isOver = checkOver(speed, r.limit, options, now, if (options.overRepeat == 0) 0 else ROAD_OVER_REPEAT_MS, cues)
        // 整條路都算常設路段：剛進入或超速時才佔用畫面
        if (!isOver && now - roadShownAt > ROAD_SHOW_MS) return null
        return CamInfo(ROAD_TYPE, r.limit, 0, r.name, 0, speed ?: 0, "R" + r.name, isOver, sign = Sign.ROAD)
    }
}
