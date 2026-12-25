// 由 scripts/sync_core.py 產生，請改安卓版的原始檔
package kanlu

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/** 導航的下一個動作，來自 Maps 通知。[meters] 為到轉彎處的距離，[road] 為要進入的路名。 */
class Maneuver(val turn: String?, val meters: Double, val road: String)

/** 前方要走的路線。[turnAt] 為轉彎處離目前位置的公尺數。 */
class RoutePath(private val lats: DoubleArray, private val lons: DoubleArray, val turnAt: Double, val turnLat: Double = 0.0, val turnLon: Double = 0.0) {
    private companion object {
        const val METERS_PER_DEGREE = 111_320.0
        /** 照相桿多半立在路邊，寬路加上座標誤差 */
        const val WIDTH = 45.0
        /** 離道路這麼遠，就算座標有誤差也不在這條路上 */
        const val APART = 70.0
    }

    val length = (0 until lats.size - 1).sumOf { SpeedCameras.meters(lats[it], lons[it], lats[it + 1], lons[it + 1]) }

    /** 這一點確定不在路線旁：直線距離還在路線涵蓋的長度內，卻離路線很遠 */
    fun misses(lat: Double, lon: Double): Boolean =
        SpeedCameras.meters(lats[0], lons[0], lat, lon) < length * .8 && locate(lat, lon, APART) == null

    /** 沿路線到某一點的距離與該處的行進方向；不在路線旁時為 null。 */
    fun locate(lat: Double, lon: Double, width: Double = WIDTH): Pair<Double, Float>? {
        val kx = METERS_PER_DEGREE * cos(toRadians(lat))
        var walked = 0.0
        var nearest = width
        var found: Pair<Double, Float>? = null
        for (i in 0 until lats.size - 1) {
            val ax = (lons[i] - lon) * kx
            val ay = (lats[i] - lat) * METERS_PER_DEGREE
            val dx = (lons[i + 1] - lons[i]) * kx
            val dy = (lats[i + 1] - lats[i]) * METERS_PER_DEGREE
            val length = hypot(dx, dy)
            if (length > 0) {
                val t = -(ax * dx + ay * dy) / (length * length)
                val c = t.coerceIn(0.0, 1.0)
                val off = hypot(ax + c * dx, ay + c * dy)
                // 起點之前的不算
                if (off < nearest && !(i == 0 && t < 0)) {
                    nearest = off
                    found = walked + c * length to SpeedCameras.azimuth(lats[i], lons[i], lats[i + 1], lons[i + 1])
                }
            }
            walked += length
        }
        return found
    }
}

/**
 * 由目前所在的路、導航的下一個動作與路網，找出接下來要走的路線。
 * 路口、路名或轉向有任何一項對不上就回傳 null，改用一般的前方偵測。
 */
class RouteFinder(private val near: (Double, Double) -> List<Road>) {
    private companion object {
        const val AFTER_TURN = 1000.0
        const val MAX_LINK = 800.0
        const val MAX_STEPS = 1000
        /** 沒有導航路線時，沿目前這條路往前看多遠 */
        const val AHEAD = 1150.0
    }

    /** 站在 [road] 的第 [at] 點，往 [step]（1 或 -1）方向走 */
    private class Spot(val road: Road, val at: Int, val step: Int) {
        val lat get() = road.lats[at]
        val lon get() = road.lons[at]
        fun next() = Spot(road, at + step, step).takeIf { it.at in road.lats.indices }
        fun bearing(): Float? = next()?.let { SpeedCameras.azimuth(lat, lon, it.lat, it.lon) }
    }

    fun find(state: RoadMatcher.Position, lat: Double, lon: Double, maneuver: Maneuver): RoutePath? {
        val target = clean(maneuver.road)
        if (target.length < 2 || matches(state.road, target)) return null
        val lats = arrayListOf(lat)
        val lons = arrayListOf(lon)
        var walked = 0.0
        val slack = 50 + maneuver.meters * .1
        var spot = Spot(state.road, if (state.reverse) state.segment else state.segment + 1, if (state.reverse) -1 else 1)
        // 通知的距離有四捨五入，在誤差內找最接近的路口
        var best: Triple<Double, Int, List<Spot>>? = null
        while (lats.size < MAX_STEPS) {
            val before = SpeedCameras.azimuth(lats.last(), lons.last(), spot.lat, spot.lon)
            walked += SpeedCameras.meters(lats.last(), lons.last(), spot.lat, spot.lon)
            lats += spot.lat
            lons += spot.lon
            if (walked > maneuver.meters + slack) break
            val error = abs(walked - maneuver.meters)
            if (error <= slack && (best == null || error < best.first)) {
                turn(spot, before, target, maneuver.turn)?.let { best = Triple(error, lats.size, it) }
            }
            spot = depart(spot, before)?.next() ?: break
        }
        val (_, size, after) = best ?: return null
        val pathLats = lats.take(size) + after.map { it.lat }
        val pathLons = lons.take(size) + after.map { it.lon }
        val turnAt = (1 until size).sumOf { SpeedCameras.meters(lats[it - 1], lons[it - 1], lats[it], lons[it]) }
        return RoutePath(pathLats.toDoubleArray(), pathLons.toDoubleArray(), turnAt, lats[size - 1], lons[size - 1])
    }

    /**
     * 沒有導航指示時：沿目前這條路往前，走到路名改變或沒有直行的路為止。彎路上用它算距離才準。
     * [through] 為 true 時路名改變（博愛一路接博愛二路）仍繼續直行。
     */
    fun ahead(state: RoadMatcher.Position, lat: Double, lon: Double, reach: Double = AHEAD, through: Boolean = false): RoutePath? {
        val name = label(state.road)
        if (name.isEmpty()) return null
        val step = if (state.reverse) -1 else 1
        val first = Spot(state.road, if (state.reverse) state.segment + 1 else state.segment, step)
        // 起點取道路中心線上離車子最近的位置，不受 GPS 左右偏移影響
        val next = first.next() ?: return null
        val k = cos(toRadians(lat))
        val dx = (next.lon - first.lon) * k
        val dy = next.lat - first.lat
        val size = dx * dx + dy * dy
        val t = if (size == 0.0) 0.0 else (((lon - first.lon) * k * dx + (lat - first.lat) * dy) / size).coerceIn(0.0, 1.0)
        val start = first.lat + t * dy to first.lon + t * (next.lon - first.lon)
        val points = arrayListOf(next)
        // 正在這段路的最後一小節時，要先接到下一段
        points += follow(depart(next, first.bearing()!!) ?: next, reach) { through || label(it) == name }
        while (!through && points.isNotEmpty() && label(points.last().road) != name) points.removeAt(points.size - 1)
        if (points.isEmpty()) return null
        val lats = doubleArrayOf(start.first) + points.map { it.lat }
        val lons = doubleArrayOf(start.second) + points.map { it.lon }
        return RoutePath(lats, lons, Double.MAX_VALUE)
    }

    /** 在這個路口依指示轉彎後要走的點；轉向或路名不符時為 null。 */
    private fun turn(spot: Spot, before: Float, target: String, code: String?): List<Spot>? {
        for (exit in exits(spot)) {
            val out = exit.bearing() ?: continue
            if (!fits(code, signed(before, out))) continue
            val points = when {
                matches(exit.road, target) -> follow(exit, AFTER_TURN) { true }
                // 先走匝道再接到目標道路
                'k' in exit.road.type -> {
                    val ramp = follow(exit, MAX_LINK) { !matches(it, target) }
                    if (ramp.isEmpty() || !matches(ramp.last().road, target)) continue
                    ramp + follow(ramp.last(), AFTER_TURN) { true }
                }
                else -> continue
            }
            if (points.isNotEmpty()) return points
        }
        return null
    }

    /** 沿路往前走 [limit] 公尺；[keep] 為 false 時走到該路的第一點為止。 */
    private fun follow(from: Spot, limit: Double, keep: (Road) -> Boolean): List<Spot> {
        val points = ArrayList<Spot>()
        var spot = from
        var walked = 0.0
        while (walked < limit && points.size < MAX_STEPS) {
            val before = spot.bearing() ?: break
            val next = spot.next()!!
            walked += SpeedCameras.meters(spot.lat, spot.lon, next.lat, next.lon)
            spot = depart(next, before) ?: next
            points += spot
            if (!keep(spot.road) || spot.next() == null) break
        }
        return points
    }

    /** 到了某一點之後從哪裡繼續：路還沒走完就照走；走完時接夾角最小的一段，優先同名。 */
    private fun depart(spot: Spot, before: Float): Spot? {
        if (spot.next() != null) return spot
        return exits(spot).filter { it.road !== spot.road }.map { exit ->
            exit to abs(signed(before, exit.bearing()!!)) - if (label(exit.road) == label(spot.road)) 30 else 0
        }.filter { it.second < 40 }.minByOrNull { it.second }?.first
    }

    /** 從這一點可以合法駛出的方向 */
    private fun exits(spot: Spot): List<Spot> = near(spot.lat, spot.lon).flatMap { road ->
        road.lats.indices.filter { abs(road.lats[it] - spot.lat) < 2.5e-5 && abs(road.lons[it] - spot.lon) < 2.5e-5 }
            .flatMap { i -> listOfNotNull(Spot(road, i, 1), Spot(road, i, -1).takeIf { !road.oneway }) }.filter { it.next() != null }
    }

    private fun fits(code: String?, angle: Float) = when {
        code == null || code == "UNKNOWN" -> true
        "UTURN" in code -> abs(angle) > 120
        "SLIGHT_LEFT" == code -> angle in -100f..5f
        "SLIGHT_RIGHT" == code -> angle in -5f..100f
        "LEFT" in code -> angle in -165f..-25f
        "RIGHT" in code -> angle in 25f..165f
        code == "STRAIGHT" || code == "MERGE" -> abs(angle) < 45
        else -> true
    }

    private fun signed(from: Float, to: Float) = ((to - from + 540) % 360) - 180
    private fun label(r: Road) = r.name.ifEmpty { r.ref }
    private fun clean(text: String) = text.replace('臺', '台').replace(" ", "")
    private fun matches(road: Road, target: String) = listOf(clean(road.name), clean(road.ref)).any { it.length >= 2 && (it in target || target in it) }
}
