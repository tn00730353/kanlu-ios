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
        /** 「前方」清單沿路看多遠（公尺） */
        private const val FAR = 10_000.0
        /** 低於這個車速時行進方向不準 */
        private const val HEADING_KMH = 12
    }

    var running = false
        private set
    var speed: Int? = null
        private set
    var info: CamInfo? = null
        private set
    var place: RoadState? = null
        private set
    /** [place] 更新的時間，開機起的毫秒數；畫面用來補上兩次定位之間的移動 */
    var placeAt = 0L
        private set
    var trip = Trip()
        private set
    /** 使用者自己標記的測速點 */
    val points = UserPoints()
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
    /** 目前正在提醒的測速點 */
    private var shown: SpeedCameras.Match? = null
    private var joined: List<SpeedCamera> = emptyList()
    private var joinedFrom: Pair<List<SpeedCamera>, List<SpeedCamera>>? = null

    val hasFix get() = lastFixAt > 0 && clock() - lastFixAt < FIX_TIMEOUT_MS
    val status get() = if (!running) "待命" else if (hasFix) "偵測中" else "GPS 定位中"
    /** 畫面上的速限牌：前方測速點有寫的優先，其次為目前路段；0 表示不知道 */
    val shownLimit get() = listOf(info?.limit, road?.limit).firstOrNull { it != null && it > 0 } ?: limit
    val shownSlow get() = info?.slow ?: 0
    /** 正在移動式測速的常設路段上 */
    val road get() = if (running) planner.currentRoad else null
    val following get() = if (running) tracker.following else emptyList()
    val over get() = info?.over == true

    fun start() {
        if (running) return
        running = true
        trip = Trip()
        lastMovingAt = clock()
        Diary.note("開始偵測，${if (Options.moto) "機車" else "汽車"}，測速點 ${data.cameras.size}")
    }

    fun stop() {
        if (!running) return
        Diary.note("停止偵測，${trip.kilometers} 公里")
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
        shown = null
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
                Diary.note("定位中斷")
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
            Diary.note("定位完成，誤差 ${fix.accuracy.toInt()} 公尺")
            speech.play(Cue(listOf("gps_ok")))
        }
        val kmh = fix.speed?.let { round(it * 3.6).toInt() }
        val bearing = fix.course?.toFloat()
        speed = kmh
        if (kmh != null && kmh >= 5) lastMovingAt = now
        trip.add(fix.lat, fix.lon, kmh, now)
        val seen = matcher.update(data::tile, fix.lat, fix.lon, bearing, kmh, fix.accuracy.toFloat())
        place = steady.update(seen, bearing != null && kmh != null && kmh >= RoadMatcher.MIN_KMH, walked, bearing)
        placeAt = now
        Diary.state("道路", place?.title.orEmpty())
        Diary.state("車速", if (kmh == null) "讀不到" else "正常")
        val street = if (bearing != null && kmh != null) matcher.position?.let { finder.ahead(it, fix.lat, fix.lon) } else null
        val mode = Options.mode
        val cameras = cameras()
        val match = tracker.update(cameras, fix.lat, fix.lon, bearing, kmh, null, lag, street, ::wanted)
        shown = match
        val road = if (bearing != null && kmh != null && kmh >= HEADING_KMH && Options.isOn(CamKind.MOBILE)) SpeedCameras.roadAt(data.roads, fix.lat, fix.lon, bearing) else null
        limit = SpeedCameras.limitNow(cameras, place, fix.lat, fix.lon).value
        val result = planner.update(match, tracker.passed, road, fix.lat, fix.lon, kmh, mode, Options.alerts, now, tracker.beside, tracker.together, lag)
        info = result.info
        result.cues.forEach {
            if (!it.quiet) Diary.note("播報 ${it.clips.joinToString(" ")}")
            speech.play(it)
        }
    }

    /** 公開資料加上使用者標記的測速點 */
    private fun cameras(): List<SpeedCamera> {
        val from = data.cameras to points.marked
        if (joinedFrom?.first !== from.first || joinedFrom?.second !== from.second) {
            joinedFrom = from
            joined = from.first + from.second
        }
        return joined
    }

    private fun wanted(camera: SpeedCamera) = Options.isOn(camera.kind) && camera.appliesTo(Options.mode) && !points.isMuted(camera)

    /** 沿目前這條路往前會遇到的測速點，由近到遠。畫面需要時才算 */
    fun ahead(): List<SpeedCameras.Match> {
        val here = last ?: return emptyList()
        if (!running || !hasFix) return emptyList()
        val near = listOfNotNull(shown) + tracker.following
        val path = matcher.position?.let { finder.ahead(it, here.lat, here.lon, FAR, through = true) } ?: return near
        val reach = FAR / 111_000
        return SpeedCameras.along(cameras().filter { abs(it.lat - here.lat) < reach && wanted(it) }, path, near)
    }

    /** 在目前位置標記測速點；行進中會記住方向，對向不提醒。@return 沒有定位時為 false */
    fun mark(kind: CamKind, limit: Int): Boolean {
        val here = last?.takeIf { running && hasFix } ?: return false
        val heading = here.course?.takeIf { (speed ?: 0) >= HEADING_KMH }?.toInt()
        points.add(SpeedCamera(here.lat, here.lon, limit, UserPoints.NAME, heading, kind))
        speech.play(Cue(listOf("sfx_detect", "marked")))
        return true
    }
}
