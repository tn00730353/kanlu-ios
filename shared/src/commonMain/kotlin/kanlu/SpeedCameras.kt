// 由 scripts/sync_core.py 產生，請改安卓版的原始檔
package kanlu

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** 台灣官方公告使用的照相種類。[clip] 為對應的語音檔名。 */
enum class CamKind(val label: String, val clip: String) {
    FIXED("固定式測速照相", "fixed"),
    RED_SPEED("闖紅燈及測速照相", "redspeed"),
    RED("闖紅燈照相", "red"),
    SECTION("區間測速", "section"),
    MOBILE("移動式測速照相", "mobile"),
    TECH("科技執法", "tech")
}

enum class RideMode { CAR, MOTO }

/**
 * [heading] 為取締的行車方向（度，北為 0）；資料未寫明單一方向時為 null。
 * [limit] 為 0 表示資料未標示速限。快、慢車道速限不同時看 [mainLimit] 與 [slowLimit]。
 */
class SpeedCamera(
    val lat: Double, val lon: Double, val limit: Int, val address: String, val heading: Int?, val kind: CamKind,
    private val source: String = "",
    /** 啟用日（yyyy-MM-dd）；空字串為已啟用，? 為公布了但日期未定 */ val since: String = ""
) {
    fun startedBy(today: String) = since.isEmpty() || (since != "?" && since <= today)

    private val writtenSlow = SLOW_LANE_LIMIT.find(address)?.groupValues?.get(1)?.toInt() ?: 0
    /** 桿子設在慢車道，[limit] 是慢車道的速限 */
    private val onSlowLane = writtenSlow == 0 && ON_SLOW_LANE.containsMatchIn(address)
    /** 慢車道的速限；公告沒有另外寫時為 0 */
    val slowLimit: Int = if (onSlowLane) limit else writtenSlow
    /** 快車道或不分車道的速限；只寫了慢車道的為 0 */
    val mainLimit: Int = if (onSlowLane) 0 else limit
    private val motoOnly = MOTO_LANE.containsMatchIn(address) && writtenSlow == 0
    private val carOnly = !motoOnly && (source.startsWith("nfb") || FREEWAY.containsMatchIn(address))
    /** 區間測速全長；公告沒有寫明單一起訖里程或方向時為 0，不計算均速。 */
    val sectionMeters: Int = if (kind == CamKind.SECTION && heading != null) sectionLength(address) else 0
    /** 公告寫明的區間全長，供播報；不分方向，沒有寫時為 0 */
    val totalMeters: Int = if (kind == CamKind.SECTION) sectionLength(address) else 0
    val sign = Sign.of(kind, address, source)
    val nearSchool = SCHOOL.containsMatchIn(address)
    val inTunnel = "隧道" in address

    /** 高雄市固定式公告與 [other] 是同一支，但速限不同 */
    fun replacesLimit(other: SpeedCamera) =
        source == "kh-fixed" && heading != null && limit > 0 && (mainLimit != other.mainLimit || slowLimit != other.slowLimit)

    /** 每日彙整把固定桿一律寫成測速；[other] 是同一份公告，且寫明取締的不是超速 */
    fun mislabeled(other: SpeedCamera) = kind == CamKind.FIXED && limit == 0 && other.kind == CamKind.TECH && source == other.source

    fun appliesTo(mode: RideMode) = if (mode == RideMode.MOTO) !carOnly else !motoOnly

    companion object {
        private val SLOW_LANE_LIMIT = Regex("(?:機[/／、]?慢車道|慢車道|機車道)(?:速限|限速)(\\d{2})")
        private val ON_SLOW_LANE = Regex("慢車道(?:外側)?[)）]|[(（]機車道[)）]")
        private val MOTO_LANE = Regex("(?<!禁行)機車道|機慢車專用道|機車便道|禁行普通重機")
        private val FREEWAY = Regex("^(?:..[縣市])?(?:..區)?國道(?:\\d|[一二三四五六八十]|高速)")
        private val SCHOOL = Regex("國小|國中|高中|學校|小學|中學")
        private val LENGTH = Regex("全長(\\d+(?:\\.\\d+)?)公尺")
        private val SECTION_RANGE = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:[Kk]|公里)?[^\\d至]{0,8}至[^\\d]{0,2}(\\d+(?:\\.\\d+)?)\\s*(?:[Kk]|公里)")

        fun sectionLength(address: String): Int {
            if (address.endsWith("迄")) return 0
            LENGTH.find(address)?.let { return round(it.groupValues[1].toDouble()).toInt() }
            val m = SECTION_RANGE.findAll(address).toList().singleOrNull() ?: return 0
            val meters = abs(m.groupValues[1].toDouble() - m.groupValues[2].toDouble()) * 1000
            return if (meters in 300.0..20_000.0) round(meters).toInt() else 0
        }
    }
}

/** 警察局公布的移動式測速常設路段；只知道路段，實際架設位置與時間未公布。 */
class MobileRoad(val district: String, val name: String, val limit: Int, val heading: Int?, val lines: List<DoubleArray>)

/** 公開測速點資料的解析與比對。不依賴 Android API，由 SpeedCamerasTest 覆蓋。 */
object SpeedCameras {
    private const val METERS_PER_DEGREE = 111_320.0
    private const val MIN_HEADING_KMH = 12
    private const val PASSED_METERS = 30.0
    private const val PASS_CONFIRM_METERS = 60.0
    private const val TECH_RANGE = 180.0
    private const val SECTION_NEAR = 3000.0
    private const val ROAD_WIDTH = 25.0
    private const val SAME_PLACE = 60.0
    private const val FOLLOWING_RANGE = 1000.0
    /** 同一個路口的範圍；播報時一起講 */
    const val JUNCTION = 60.0
    private const val SAME_LIMIT_RANGE = 1500.0
    private const val POSTED_RANGE = 300.0

    private const val DIR = "東北|東南|西北|西南|東|西|南|北"
    private val DEGREES = mapOf("北" to 0, "東北" to 45, "東" to 90, "東南" to 135, "南" to 180, "西南" to 225, "西" to 270, "西北" to 315)
    private val FROM_TO = Regex("^($DIR)[向往]($DIR)$")
    private val TOWARD = Regex("^(?:往($DIR)|($DIR)向)(?:方向|車道|\\(區間測速\\))?$")
    private val ROAD_NAME = Regex("台\\d+[甲乙丙丁戊]?線|縣道\\d+|[\\u4e00-\\u9fff]{2}(?:路|隧道)")
    private val IN_ADDRESS = Regex("\\(\\s*((?:$DIR)[向往](?:$DIR)|往(?:$DIR))(?!向)")

    /** 資料格式：緯度、經度、速限、地址、方向、自訂、種類、來源、啟用日（Tab 分隔，gzip；啟用日可省略）。 */
    fun parse(input: ByteArray): List<SpeedCamera> =
        gunzip(input).decodeToString().lineSequence().mapNotNull(::parseLine).toList()

    /**
     * 每日彙整 [official] 加上各警察局公告 [extra]。彙整時只看地點，同一處的另一個方向、另一種取締會漏掉，
     * 因此逐筆比對種類與方向，沒有的才補；彙整只寫「固定式」而公告是區間或兼取締闖紅燈時，以公告為準。
     */
    fun merge(official: List<SpeedCamera>, extra: List<SpeedCamera>): List<SpeedCamera> {
        val out = HashMap<Int, ArrayList<SpeedCamera>>()
        // 每日彙整把來回兩個方向的區間測速合成一筆；公告有逐方向的起點與全長時，改用公告的
        val sections = extra.filter { it.kind == CamKind.SECTION && (it.heading != null || it.totalMeters > 0) }
        val daily = official.filterNot { o ->
            o.kind == CamKind.SECTION && o.heading == null && sections.any { meters(o.lat, o.lon, it.lat, it.lon) < SECTION_NEAR && sameRoad(o.address, it.address) }
        }.toHashSet()
        fun cell(lat: Double, lon: Double) = kotlin.math.floor(lat * 500).toInt() * 200_000 + kotlin.math.floor(lon * 500).toInt()
        official.filter { it in daily }.forEach { out.getOrPut(cell(it.lat, it.lon), ::ArrayList) += it }
        for (e in extra) {
            val around = (-1..1).flatMap { y -> (-1..1).mapNotNull { x -> out[cell(e.lat + y / 500.0, e.lon + x / 500.0)] } }
            fun here(o: SpeedCamera) = meters(o.lat, o.lon, e.lat, e.lon) < SAME_PLACE &&
                (o.heading == null || e.heading == null || angleBetween(o.heading.toFloat(), e.heading.toFloat()) <= 45)
            // 高雄市公告會分快車道、慢車道兩種速限，每日彙整只留一種，以公告為準
            val lanes = around.any { list -> list.removeAll { it in daily && here(it) && it.kind == e.kind && it.heading != null && e.replacesLimit(it) } }
            if (!lanes && around.any { list -> list.any { here(it) && covers(it, e) && (it in daily || it.kind == CamKind.TECH || it.limit == e.limit) } }) continue
            if (e.kind == CamKind.SECTION || e.kind == CamKind.RED_SPEED) around.forEach { list -> list.removeAll { it.kind == CamKind.FIXED && here(it) } }
            // 每日彙整沒有寫取締項目的，換成公告寫明的項目
            if (e.kind == CamKind.TECH) around.forEach { list -> list.removeAll { it in daily && here(it) && (it.sign == Sign.TECH || it.mislabeled(e)) } }
            out.getOrPut(cell(e.lat, e.lon), ::ArrayList) += e
        }
        return out.values.flatten()
    }

    /** 還沒啟用的點，依啟用日排列；日期未定而每日彙整或公告已經列出同一處時，視為已啟用。 */
    fun pending(later: List<SpeedCamera>, active: List<SpeedCamera>): List<SpeedCamera> = later.filterNot { p ->
        p.since == "?" && active.any { it.kind == p.kind && it.sign == p.sign && meters(it.lat, it.lon, p.lat, p.lon) < SAME_PLACE }
    }.sortedBy { if (it.since == "?") "9" else it.since }

    private fun roadsIn(address: String) =
        ROAD_NAME.findAll(address.replace('臺', '台').replace("台三線", "台3線")).map { it.value }.toSet()

    private fun sameRoad(a: String, b: String) = roadsIn(a).any { it in roadsIn(b) }

    private fun covers(o: SpeedCamera, e: SpeedCamera) = when (e.kind) {
        CamKind.TECH -> o.sign == e.sign
        CamKind.FIXED, CamKind.RED -> o.kind == e.kind || o.kind == CamKind.RED_SPEED || (e.kind == CamKind.FIXED && o.kind == CamKind.SECTION)
        else -> o.kind == e.kind
    }

    private fun parseLine(line: String): SpeedCamera? {
        val f = line.split('\t')
        if (f.size < 7) return null
        val lat = f[0].toDoubleOrNull() ?: return null
        val lon = f[1].toDoubleOrNull() ?: return null
        val source = f.getOrElse(7) { "" }
        val kind = when (f[6]) {
            "8", "9", "12", "13", "17" -> CamKind.SECTION
            "16" -> CamKind.MOBILE
            "2" -> CamKind.RED
            "3" -> if (source == "kh-fixed") CamKind.RED else CamKind.RED_SPEED
            "5", "7" -> CamKind.RED_SPEED
            "4", "6" -> CamKind.TECH
            else -> if ("區間測速" in f[4]) CamKind.SECTION else CamKind.FIXED
        }
        val heading = headingOf(f[4]) ?: if (kind == CamKind.SECTION) IN_ADDRESS.find(f[3])?.let { headingOf(it.groupValues[1]) } else null
        return SpeedCamera(lat, lon, f[2].toIntOrNull() ?: 0, f[3], heading, kind, source, f.getOrElse(8) { "" })
    }

    /** 隨 App 內建的移動式測速清單：R 為路段（區、路名、速限、方向、線形），P 為公告寫明路口或座標的地點。 */
    fun parseMobile(input: ByteArray): Pair<List<MobileRoad>, List<SpeedCamera>> {
        val roads = ArrayList<MobileRoad>()
        val points = ArrayList<SpeedCamera>()
        gunzip(input).decodeToString().lineSequence().filter { it.isNotEmpty() }.forEach { line ->
            val f = line.split('\t')
            if (f[0] == "R") {
                roads += MobileRoad(f[1], f[2], f[3].toInt(), f[4].toIntOrNull(), f[5].split('|').map { part ->
                    part.split(';', ',').map { it.toDouble() }.toDoubleArray()
                })
            } else if (f[0] == "P") {
                points += SpeedCamera(f[1].toDouble(), f[2].toDouble(), f[3].toInt(), f[4], f[5].toIntOrNull(), CamKind.MOBILE)
            }
        }
        return roads to points
    }

    /** 只在寫明單一方向時才回傳；雙向、轉彎或地名方向一律視為不限方向。 */
    fun headingOf(text: String): Int? {
        FROM_TO.find(text)?.let { m ->
            val from = DEGREES.getValue(m.groupValues[1])
            val to = DEGREES.getValue(m.groupValues[2])
            return if (angleBetween(from.toFloat(), to.toFloat()) == 180f) to else null
        }
        TOWARD.find(text)?.let { return DEGREES.getValue(it.groupValues[1] + it.groupValues[2]) }
        return when {
            text.startsWith("南下") -> 180
            text.startsWith("北上") -> 0
            else -> null
        }
    }

    fun angleBetween(a: Float, b: Float): Float = abs((a - b) % 360).let { if (it > 180) 360 - it else it }

    fun meters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
        hypot((lon2 - lon1) * METERS_PER_DEGREE * cos(toRadians(lat1)), (lat2 - lat1) * METERS_PER_DEGREE)

    /** 由第一點看第二點的方位角，正北為 0，順時針 0 到 360。 */
    fun azimuth(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float =
        ((toDegrees(atan2((lon2 - lon1) * cos(toRadians(lat1)), lat2 - lat1)) + 360) % 360).toFloat()

    class Match(val camera: SpeedCamera, val meters: Int)

    /** 依實測位置與行進方向追蹤前方的測速點。 */
    class Tracker {
        private var current: SpeedCamera? = null
        private var closest = Double.MAX_VALUE

        /** 上一次 [update] 中剛通過的測速點 */
        var passed: SpeedCamera? = null
            private set

        /** @param bearing 行進方向；@param speedKmh 實測車速。讀不到時為 null，不推測。 */
        fun update(
            cameras: List<SpeedCamera>, lat: Double, lon: Double, bearing: Float?, speedKmh: Int?, route: RoutePath? = null, /** 定位取得後已經過的秒數 */ lag: Double = 0.0,
            /** 沒有導航路線時，目前這條路往前的線形 */ street: RoutePath? = null,
            wanted: (SpeedCamera) -> Boolean = { true }
        ): Match? {
            passed = null
            together = emptyList()
            beside = emptyList()
            following = emptyList()
            val moving = bearing != null && speedKmh != null && speedKmh >= MIN_HEADING_KMH
            if (!moving) {
                // 停等紅燈時方向不可靠：沿用已在提醒的測速點，但不新增
                val held = current ?: return null
                val meters = distance(held, lat, lon)
                if (meters > closest + PASSED_METERS) return leave()
                closest = minOf(closest, meters)
                return Match(held, meters.toInt())
            }
            // 上限略大於 1000 與 500，並加上唸出距離前會開過的路，才來得及播報這兩個距離
            val lead = speedKmh!! / 3.6 * (SPEECH_LEAD_SECONDS + lag)
            val range = (if (speedKmh >= 75) 1015.0 else 515.0) + lead
            val ahead = cameras.asSequence()
                .filter { abs(it.lat - lat) < 0.01 && abs(it.lon - lon) < 0.011 && wanted(it) }
                .mapNotNull { cam ->
                    metersTo(cam, lat, lon, bearing!!, route, street, cam === current)
                        ?.takeIf { it <= if (cam.kind == CamKind.TECH) TECH_RANGE + lead else range }?.let { cam to it }
                }
                .toList()
            // 測速優先於與車速無關的科技執法
            val found = ahead.minWithOrNull(compareBy({ it.first.kind == CamKind.TECH }, { it.second })) ?: return leave()
            beside = ahead.filter { it.first.kind == CamKind.TECH && it.first !== found.first }.sortedBy { it.second }
                .map { Match(it.first, it.second.toInt()) }
            together = cameras.filter {
                abs(it.lat - lat) < 0.011 && it !== found.first && meters(it.lat, it.lon, found.first.lat, found.first.lon) < JUNCTION && wanted(it) && metersTo(it, lat, lon, bearing!!, route, street) != null
            }
            if (found.first !== current) leave()
            current = found.first
            closest = minOf(closest, found.second)
            following = (beside.filter { it.meters < found.second.toInt() } + after(cameras, found, lat, lon, bearing!!, route, street, wanted)).take(2)
            return Match(found.first, found.second.toInt())
        }

        /** 目前這一處以外、已在播報距離內的科技執法；畫面只顯示一處，其餘仍要播報 */
        var beside: List<Match> = emptyList()
            private set

        /** 與目前這一處在同一個路口的其他測速照相與科技執法 */
        var together: List<SpeedCamera> = emptyList()
            private set

        /** 目前這一處之後還有哪些，由近到遠；同一處重複登錄的只留一筆 */
        var following: List<Match> = emptyList()
            private set

        private fun after(
            cameras: List<SpeedCamera>, now: Pair<SpeedCamera, Double>, lat: Double, lon: Double, bearing: Float, route: RoutePath?, street: RoutePath?, wanted: (SpeedCamera) -> Boolean
        ): List<Match> {
            val shown = arrayListOf(now)
            cameras.asSequence().filter { abs(it.lat - lat) < 0.01 && abs(it.lon - lon) < 0.011 && it !== now.first && wanted(it) }
                .mapNotNull { cam -> metersTo(cam, lat, lon, bearing, route, street)?.takeIf { it in now.second..FOLLOWING_RANGE }?.let { cam to it } }
                .sortedBy { it.second }
                .forEach { next -> if (shown.size < 3 && shown.none { it.first.sign == next.first.sign && next.second - it.second < 80 }) shown += next }
            return shown.drop(1).map { Match(it.first, it.second.toInt()) }
        }

        private fun leave(): Match? {
            if (closest <= PASS_CONFIRM_METERS) passed = current
            current = null
            closest = Double.MAX_VALUE
            return null
        }
    }

    /**
     * 目前路段的速限：同一條路附近測速點公告的速限，加上道路圖資寫的。
     * 兩邊不一致、或附近各點速限不同而圖資也沒寫時回傳 0，不下結論。
     */
    fun roadLimit(cameras: List<SpeedCamera>, road: RoadState?, lat: Double, lon: Double): Int {
        if (road == null || road.unsure) return 0
        val mapped = if (road.limit > 0) road.limit else road.listed
        val name = road.name.replace('臺', '台')
        if (name.length < 2) return mapped
        val posted = cameras.asSequence()
            .filter { abs(it.lat - lat) < 0.014 && abs(it.lon - lon) < 0.015 && it.kind != CamKind.TECH && it.kind != CamKind.RED && it.mainLimit > 0 }
            // 地址要以這條路開頭；寫在「與某路口」後面的是橫向道路
            .filter { AREA.replace(it.address.replace('臺', '台'), "").startsWith(name) && meters(it.lat, it.lon, lat, lon) < SAME_LIMIT_RANGE }
            .toList()
        val limits = posted.map { it.mainLimit }.toSet()
        return when {
            limits.isEmpty() -> mapped
            // 公告只代表那一支附近，離遠了就當作不知道
            mapped == 0 -> limits.singleOrNull()?.takeIf { posted.any { c -> meters(c.lat, c.lon, lat, lon) < POSTED_RANGE } } ?: 0
            else -> if (mapped in limits) mapped else 0
        }
    }

    /** 目前路段的速限，0 表示沒有資料。只用寫明的，不推算 */
    class LimitNow(val value: Int, val note: String)

    fun limitNow(cameras: List<SpeedCamera>, road: RoadState?, lat: Double, lon: Double) = LimitNow(roadLimit(cameras, road, lat, lon), ROAD_LIMIT)

    const val ROAD_LIMIT = "路段速限"
    const val SLOW_LANE = "慢車道"

    private val AREA = Regex("^(?:..[縣市])?(?:[^路街道]{1,3}?[區鄉鎮市])?")

    /** 沿 [path] 走會經過的測速點，由近到遠；[near] 為已經在提醒的。同一處重複登錄的只留一筆 */
    fun along(cameras: List<SpeedCamera>, path: RoutePath, near: List<Match> = emptyList()): List<Match> {
        val found = near + cameras.filter { cam -> near.none { it.camera === cam } }.mapNotNull { cam ->
            val (meters, way) = path.locate(cam.lat, cam.lon) ?: return@mapNotNull null
            Match(cam, meters.toInt()).takeIf { cam.heading == null || angleBetween(cam.heading.toFloat(), way) <= 120 }
        }
        val shown = ArrayList<Match>()
        for (next in found.sortedBy { it.meters }) if (shown.none { it.camera.sign == next.camera.sign && next.meters - it.meters < 80 }) shown += next
        return shown
    }

    /** 目前行駛中的移動式測速路段：須在路寬內且行進方向與道路平行。 */
    fun roadAt(roads: List<MobileRoad>, lat: Double, lon: Double, bearing: Float): MobileRoad? {
        val kx = METERS_PER_DEGREE * cos(toRadians(lat))
        var best: MobileRoad? = null
        var bestMeters = ROAD_WIDTH
        for (road in roads) {
            if (road.heading != null && angleBetween(road.heading.toFloat(), bearing) > 100) continue
            for (line in road.lines) {
                for (i in 0 until line.size - 3 step 2) {
                    val ax = (line[i + 1] - lon) * kx
                    val ay = (line[i] - lat) * METERS_PER_DEGREE
                    val bx = (line[i + 3] - lon) * kx
                    val by = (line[i + 2] - lat) * METERS_PER_DEGREE
                    if (minOf(ax, bx) > bestMeters || maxOf(ax, bx) < -bestMeters || minOf(ay, by) > bestMeters || maxOf(ay, by) < -bestMeters) continue
                    val dx = bx - ax
                    val dy = by - ay
                    val length2 = dx * dx + dy * dy
                    if (length2 == 0.0) continue
                    val t = (-(ax * dx + ay * dy) / length2).coerceIn(0.0, 1.0)
                    val meters = hypot(ax + t * dx, ay + t * dy)
                    if (meters >= bestMeters) continue
                    val along = angleBetween(toDegrees(atan2(dx, dy)).toFloat(), bearing)
                    if (minOf(along, 180 - along) > 30) continue
                    best = road
                    bestMeters = meters
                }
            }
        }
        return best
    }

    private fun offset(cam: SpeedCamera, lat: Double, lon: Double): Pair<Double, Double> =
        (cam.lon - lon) * METERS_PER_DEGREE * cos(toRadians(lat)) to (cam.lat - lat) * METERS_PER_DEGREE

    private fun distance(cam: SpeedCamera, lat: Double, lon: Double): Double = offset(cam, lat, lon).let { (x, y) -> hypot(x, y) }

    /** 有導航路線時只看路線旁的測速點，距離沿路線計算；沒有路線時先沿目前這條路算，對不上再看行進方向的前方。 */
    private fun metersTo(cam: SpeedCamera, lat: Double, lon: Double, bearing: Float, route: RoutePath?, street: RoutePath? = null, /** 已經在提醒的不因路線對不上而中斷 */ held: Boolean = false): Double? {
        if (route == null) {
            val on = street?.locate(cam.lat, cam.lon)?.takeIf { cam.heading == null || angleBetween(cam.heading.toFloat(), it.second) <= 120 }
            if (on != null) return on.first
            if (!held && street?.misses(cam.lat, cam.lon) == true) return null
            return aheadMeters(cam, lat, lon, bearing)
        }
        val (meters, along) = route.locate(cam.lat, cam.lon) ?: return null
        return meters.takeIf { cam.heading == null || angleBetween(cam.heading.toFloat(), along) <= 120 }
    }

    /** @return 測速點在行進方向前方時的距離；在後方、平行道路或明確為對向車道時為 null */
    private fun aheadMeters(cam: SpeedCamera, lat: Double, lon: Double, bearing: Float): Double? {
        if (cam.heading != null && angleBetween(cam.heading.toFloat(), bearing) > 120) return null
        val (x, y) = offset(cam, lat, lon)
        val meters = hypot(x, y)
        val angle = toRadians(toDegrees(atan2(x, y)) - bearing)
        if (cos(angle) <= 0) return null
        // 越近容許的橫向偏差越小，避免誤報隔壁平行道路，同時容許遠處道路彎曲
        val lateral = abs(sin(angle)) * meters
        return meters.takeIf { lateral <= 35 + meters * 0.15 }
    }
}
