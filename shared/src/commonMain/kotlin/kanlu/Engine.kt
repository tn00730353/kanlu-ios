package kanlu

import kotlin.math.abs

/** 一次定位。讀不到的項目為 null，不推測 */
class Fix(val lat: Double, val lon: Double, /** 公尺 */ val accuracy: Double, /** 公尺每秒，由 GPS 直接量到 */ val speed: Double?, /** 正北為 0 */ val course: Double?, /** 取得到現在過了幾秒 */ val age: Double)

/** 播放語音與提示音 */
interface Speech {
    fun play(cue: Cue, test: Boolean = false)
    fun stop()
}

/** 本次行程，由 GPS 實測累計 */
class Trip {
    var meters = 0.0
        private set
    var movingMs = 0L
        private set
    var maxSpeed = 0
        private set
    val averageSpeed get() = if (movingMs < 5_000) 0 else round(meters / movingMs * 3600).toInt()
    val kilometers get() = oneDecimal(meters / 1000)
    val time get() = (movingMs / 60_000).let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }

    private var last: Pair<Double, Double>? = null
    private var lastAt = 0L

    /** 讀不到車速或靜止時不累計，避免 GPS 飄移灌水 */
    fun add(lat: Double, lon: Double, speed: Int?, now: Long) {
        val before = last
        if (before != null && speed != null && speed >= 3 && now - lastAt in 1..5_000) {
            meters += SpeedCameras.meters(before.first, before.second, lat, lon)
            movingMs += now - lastAt
            maxSpeed = maxOf(maxSpeed, speed)
        }
        last = lat to lon
        lastAt = now
    }
}

/** 以 GPS 比對測速點並決定播報。位置只在手機內比對，不儲存也不送出。只在主執行緒使用 */
class Engine(val data: MapData, private val speech: Speech, private val clock: () -> Long = ::uptime) {
    companion object {
        private const val FIX_TIMEOUT_MS = 10_000L
        private const val MAX_ACCURACY = 40.0
        private const val MAX_LAG = 2.0
        /** 停著不動多久就自動停止，省電 */
        const val STILL_MS = 20 * 60_000L
    }

    var running = false
        private set
    var speed: Int? = null
        private set
    var info: CamInfo? = null
        private set
    var place: RoadState? = null
        private set
    var trip = Trip()
        private set
    private var limit = 0
    private var last: Fix? = null
    private var lastFixAt = 0L
    private var lastMovingAt = 0L
    private var announced = false
    private var tracker = SpeedCameras.Tracker()
    private var planner = AlertPlanner()
    private val matcher = RoadMatcher()
    private val steady = SteadyRoad()
    private val finder = RouteFinder { lat, lon -> data.tile(lat, lon).roads }

    val hasFix get() = lastFixAt > 0 && clock() - lastFixAt < FIX_TIMEOUT_MS
    val status get() = if (!running) "待命" else if (hasFix) "偵測中" else "GPS 定位中"
    /** 畫面上的速限牌：前方測速點有寫的優先，其次為目前路段；0 表示不知道 */
    val shownLimit get() = listOf(info?.limit, if (running) planner.currentRoad?.limit else null).firstOrNull { it != null && it > 0 } ?: limit
    val shownSlow get() = info?.slow ?: 0
    val following get() = if (running) tracker.following else emptyList()
    val over get() = info?.over == true

    fun start() {
        if (running) return
        running = true
        trip = Trip()
        lastMovingAt = clock()
    }

    fun stop() {
        if (!running) return
        running = false
        lastFixAt = 0
        last = null
        announced = false
        tracker = SpeedCameras.Tracker()
        planner = AlertPlanner()
        speech.stop()
        clear()
    }

    private fun clear() {
        speed = null
        info = null
        place = null
        limit = 0
        matcher.reset()
        steady.reset()
    }

    /** 每秒呼叫一次。@return 停太久，該停止偵測了 */
    fun tick(): Boolean {
        if (!running) return false
        if (!hasFix) {
            clear()
            if (announced) {
                announced = false
                speech.play(Cue(listOf("gps_lost")))
            }
        }
        return clock() - lastMovingAt > STILL_MS
    }

    fun onFix(fix: Fix) {
        if (!running || fix.accuracy <= 0 || fix.accuracy > MAX_ACCURACY) return
        val now = clock()
        val lag = fix.age.coerceIn(0.0, MAX_LAG)
        val walked = last?.let { SpeedCameras.meters(it.lat, it.lon, fix.lat, fix.lon) } ?: 0.0
        lastFixAt = now
        last = fix
        if (!announced) {
            announced = true
            speech.play(Cue(listOf("gps_ok")))
        }
        val kmh = fix.speed?.let { round(it * 3.6).toInt() }
        val bearing = fix.course?.toFloat()
        speed = kmh
        if (kmh != null && kmh >= 5) lastMovingAt = now
        trip.add(fix.lat, fix.lon, kmh, now)
        val seen = matcher.update(data::tile, fix.lat, fix.lon, bearing, kmh, fix.accuracy.toFloat())
        place = steady.update(seen, bearing != null && kmh != null && kmh >= RoadMatcher.MIN_KMH, walked, bearing)
        val street = if (bearing != null && kmh != null) matcher.position?.let { finder.ahead(it, fix.lat, fix.lon) } else null
        val mode = Options.mode
        val match = tracker.update(data.cameras, fix.lat, fix.lon, bearing, kmh, null, lag, street) { Options.isOn(it.kind) && it.appliesTo(mode) }
        val road = if (bearing != null && kmh != null && kmh >= 12 && Options.isOn(CamKind.MOBILE)) SpeedCameras.roadAt(data.roads, fix.lat, fix.lon, bearing) else null
        limit = SpeedCameras.limitNow(data.cameras, place, fix.lat, fix.lon).value
        val result = planner.update(match, tracker.passed, road, fix.lat, fix.lon, kmh, mode, Options.alerts, now, tracker.beside, tracker.together, lag)
        info = result.info
        result.cues.forEach { speech.play(it) }
    }

    /** 半徑內各種測速點的數量，供設定頁確認圖資有載入 */
    fun nearby(radius: Double): Int {
        val here = last ?: return 0
        return data.cameras.count { abs(it.lat - here.lat) < radius / 111_000 && SpeedCameras.meters(here.lat, here.lon, it.lat, it.lon) <= radius }
    }
}
