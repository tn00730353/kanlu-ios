package kanlu

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RouteFinderTest {
    private val lat = 22.63
    private val lon = 120.30
    private fun n(m: Double) = lat + m / 111_320
    private fun e(m: Double) = lon + m / 111_320 / Math.cos(Math.toRadians(lat))

    /** 各點為（東, 北）公尺 */
    private fun road(name: String, vararg p: Pair<Int, Int>, tags: Map<String, String> = emptyMap()) = RoadPack.decode(RoadPack.encode(
        mapOf("highway" to "primary", "name" to name) + tags, p.map { n(it.second.toDouble()) }.toDoubleArray(), p.map { e(it.first.toDouble()) }.toDoubleArray())!!)

    private fun cam(x: Int, y: Int, heading: Int? = null) = SpeedCamera(n(y.toDouble()), e(x.toDouble()), 50, "$x,$y", heading, CamKind.FIXED)

    // 往北走中山路，400 公尺處與中正路交會
    private val main = road("中山路", 0 to -200, 0 to 0, 0 to 400, 0 to 1500)
    private val cross = road("中正路", -1500 to 400, 0 to 400, 1500 to 400)
    private val roads = listOf(main, cross)
    private val finder = RouteFinder { _, _ -> roads }

    private fun route(turn: String?, meters: Double, target: String, all: RouteFinder = finder, from: List<Road> = roads): RoutePath? {
        val matcher = RoadMatcher()
        matcher.update({ _, _ -> Tile(from) }, lat, lon, 0f, 40, 5f)
        return all.find(matcher.position!!, lat, lon, Maneuver(turn, meters, target))
    }

    @Test fun camerasAfterTheTurn() {
        val r = route("RIGHT", 400.0, "中正路")!!
        assertEquals(400.0, r.turnAt, 5.0)
        val right = cam(84, 405)
        val left = cam(-84, 400)
        val straight = cam(0, 484)
        val before = cam(5, 300)
        fun seen(route: RoutePath?, vararg c: SpeedCamera) = SpeedCameras.Tracker().update(c.toList(), lat, lon, 0f, 50, route)?.let { it.camera.address to it.meters / 10 }
        assertEquals("84,405" to 48, seen(r, right))
        assertNull(seen(r, left))
        assertNull("past the turn", seen(r, straight))
        assertEquals("5,300" to 30, seen(r, before))
        assertEquals("no route: straight ahead", "0,484" to 48, seen(null, straight))
        // 對向的測速照相不提醒
        assertNull(seen(r, cam(84, 405, heading = 270)))
        // 改道：同一路口改成左轉
        assertEquals("-84,400" to 48, seen(route("LEFT", 400.0, "中正路"), left))
    }

    @Test fun mismatchFallsBack() {
        assertNull("no such road", route("RIGHT", 400.0, "民生路"))
        assertNull("wrong distance", route("RIGHT", 900.0, "中正路"))
        assertNull("already on it", route("STRAIGHT", 400.0, "中山路"))
        val oneway = listOf(main, road("中正路", 1500 to 400, 0 to 400, -1500 to 400, tags = mapOf("oneway" to "yes")))
        assertNull("one-way the other way", route("RIGHT", 400.0, "中正路", RouteFinder { _, _ -> oneway }, oneway))
        assertNotNull(route("LEFT", 400.0, "中正路", RouteFinder { _, _ -> oneway }, oneway))
    }

    @Test fun followsRampToTarget() {
        val ramp = road("", 0 to 400, 40 to 500, 60 to 600, tags = mapOf("highway" to "primary_link", "oneway" to "yes"))
        val high = road("中山高架道路", 60 to 600, 60 to 1500, tags = mapOf("oneway" to "yes", "bridge" to "yes"))
        val all = listOf(road("中山路", 0 to -200, 0 to 0, 0 to 400, 0 to 1500), ramp, high)
        val r = route("SLIGHT_RIGHT", 400.0, "中山高架道路", RouteFinder { _, _ -> all }, all)
        // 目前路名「中山路」不應被當成「中山高架道路」
        assertNotNull(r)
        assertNotNull(r!!.locate(n(800.0), e(60.0)))
    }

    @Test fun followingCameras() {
        val t = SpeedCameras.Tracker()
        t.update(listOf(cam(0, 300), cam(3, 340), cam(0, 600), cam(0, 800), cam(0, 950)), lat, lon, 0f, 50)
        assertEquals(listOf(59, 79), t.following.map { it.meters / 10 })
    }

    @Test fun parallelRoadIsNotAhead() {
        val all = listOf(road("中山路", 0 to -200, 0 to 1500))
        val m = RoadMatcher()
        fun seen(vararg cams: SpeedCamera): Int? {
            m.update({ _, _ -> Tile(all) }, lat, lon, 0f, 50, 5f)
            return SpeedCameras.Tracker().update(cams.toList(), lat, lon, 0f, 50, street = RouteFinder { _, _ -> all }.ahead(m.position!!, lat, lon))?.meters
        }
        assertNull("90 m to the side", seen(cam(90, 450)))
        assertEquals(45, seen(cam(20, 450))!! / 10)
    }

    /** 「前方」清單：路名換了仍沿直行的路列出，由近到遠，不含岔路與對向 */
    @Test fun listsCamerasAlongTheRoad() {
        val all = listOf(road("博愛一路", 0 to -200, 0 to 800), road("博愛二路", 0 to 800, 0 to 3000), road("同盟路", -900 to 800, 0 to 800, 900 to 800))
        val m = RoadMatcher()
        m.update({ _, _ -> Tile(all) }, lat, lon, 0f, 50, 5f)
        val finder = RouteFinder { _, _ -> all }
        fun cam(x: Int, y: Int, heading: Int?, kind: CamKind = CamKind.FIXED) = SpeedCamera(n(y.toDouble()), e(x.toDouble()), 50, "x", heading, kind)
        val cams = listOf(cam(5, 2400, 0), cam(500, 805, null), cam(5, 1500, 180), cam(-5, 600, null), cam(5, 640, 0), cam(5, -100, null), cam(5, 1500, 0, CamKind.TECH))
        fun seen(through: Boolean) = SpeedCameras.along(cams, finder.ahead(m.position!!, lat, lon, 10_000.0, through)!!).map { (it.meters + 5) / 10 }
        assertEquals(listOf(60, 150, 240), seen(true))
        assertEquals(listOf(60), seen(false))
    }

    /** 沿真實道路行駛，比較顯示的距離與實際還要走的路 */
    @Test fun distanceFollowsRealRoads() {
        val reader = RoadPack.Reader(File("../iosApp/Assets/roads.bin").path)
        val random = java.util.Random(7)
        val roads = listOf(22.63 to 120.30, 22.65 to 120.32, 22.67 to 120.49, 22.55 to 120.55, 22.88 to 120.48, 25.10 to 121.55, 24.15 to 120.75, 22.75 to 120.65)
            .flatMap { (a, o) -> (-2..2).flatMap { y -> (-2..2).flatMap { x -> reader.near(a + y / 100.0, o + x / 100.0) } } }.distinct().filter { it.name.length > 1 && it.lats.size > 3 }
        val straight = ArrayList<Double>()
        val along = ArrayList<Double>()
        var lost = 0
        var gained = 0
        for (road in roads) {
            val at = DoubleArray(road.lats.size)
            for (i in 1 until at.size) at[i] = at[i - 1] + SpeedCameras.meters(road.lats[i - 1], road.lons[i - 1], road.lats[i], road.lons[i])
            if (at.last() < 350) continue
            fun point(d: Double): Triple<Double, Double, Float> {
                val i = (1 until at.size).first { at[it] >= d }
                val f = (d - at[i - 1]) / (at[i] - at[i - 1])
                return Triple(road.lats[i - 1] + f * (road.lats[i] - road.lats[i - 1]), road.lons[i - 1] + f * (road.lons[i] - road.lons[i - 1]), SpeedCameras.azimuth(road.lats[i - 1], road.lons[i - 1], road.lats[i], road.lons[i]))
            }
            val end = minOf(at.last() - 5, 480.0)
            val (cy, cx, _) = point(end)
            val camera = SpeedCamera(cy, cx, 50, "x", null, CamKind.FIXED)
            for (left in listOf(300.0, 150.0)) if (end - left > 5) {
                val (y0, x0, h) = point(end - left)
                val y = y0 + random.nextGaussian() * 4 / 111_320
                val x = x0 + random.nextGaussian() * 4 / 102_000
                val m = RoadMatcher()
                m.update({ a, o -> Tile(reader.near(a, o)) }, y, x, h, 50, 5f)
                val street = m.position?.let { RouteFinder(reader::near).ahead(it, y, x) }
                val old = SpeedCameras.Tracker().update(listOf(camera), y, x, h, 50)
                val now = SpeedCameras.Tracker().update(listOf(camera), y, x, h, 50, street = street)
                if (old != null && now == null) lost++
                if (old == null && now != null) gained++
                if (old != null && now != null) { straight += abs(old.meters - left); along += abs(now.meters - left) }
            }
        }
        fun List<Double>.worst() = sorted()[(size * .95).toInt()]
        println("DISTANCE n ${along.size} mean %.1f -> %.1f, 95%% %.0f -> %.0f, gained $gained lost $lost".format(straight.average(), along.average(), straight.worst(), along.worst()))
        assertTrue(along.average() < straight.average() && along.worst() < straight.worst())
        assertTrue("lost $lost gained $gained", lost * 4 < gained)
    }

    @Test fun realJunctionInKaohsiung() {
        val reader = RoadPack.Reader(File("../iosApp/Assets/roads.bin").path)
        val a = reader.near(22.6470, 120.3170).filter { it.name.isNotEmpty() }
        println("names ${a.map { it.name }.distinct().take(20)}")
        assertTrue(a.isNotEmpty())
    }
}
