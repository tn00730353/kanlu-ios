package kanlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RoadsTest {
    private val lat = 22.63
    private val lon = 120.30
    private fun north(m: Double) = lat + m / 111_320
    private fun east(m: Double) = lon + m / 111_320 / Math.cos(Math.toRadians(lat))

    /** 由南往北、偏東 [x] 公尺的道路 */
    private fun road(x: Double, from: Double, to: Double, vararg tags: Pair<String, String>) = RoadPack.decode(
        RoadPack.encode(mapOf("highway" to "primary") + tags, doubleArrayOf(north(from), north(to)), doubleArrayOf(east(x), east(x)))!!)

    private fun drive(roads: List<Road>, from: Int, to: Int, x: Double = 0.0, bearing: Float = 0f, matcher: RoadMatcher = RoadMatcher()): List<RoadState?> =
        (from..to step 10).map { matcher.update({ _, _ -> Tile(roads) }, north(it.toDouble()), east(x), bearing, 50, 5f) }

    @Test fun lanesAndRules() {
        val r = road(0.0, 0.0, 500.0, "name" to "中山路", "oneway" to "yes", "lanes" to "3", "turn:lanes" to "left|through|through;right", "motorcycle:lanes" to "no|no|yes")
        val s = drive(listOf(r), 100, 200).last()!!
        assertEquals("中山路", s.name)
        assertEquals(listOf("left", "through", "through;right"), s.lanes.map { it.turn })
        assertEquals(listOf(true, true, false), s.lanes.map { it.motoBanned })
        assertEquals("3 車道", s.note)
        assertTrue("${s.toEnd}", s.toEnd in 297..303)
    }

    @Test fun missingDataIsNotGuessed() {
        val s = drive(listOf(road(0.0, 0.0, 500.0, "name" to "無名路")), 100, 120).last()!!
        assertEquals(RoadMatcher.NO_LANES, s.note)
        assertTrue(s.lanes.isEmpty() && s.ruleText == "")
        // 指向線與車道數對不上時，整段不顯示
        val odd = road(0.0, 0.0, 500.0, "oneway" to "yes", "lanes" to "2", "turn:lanes" to "left|through|right", "motorcycle:lanes" to "no|yes")
        assertTrue(odd.lanesFor(false).isEmpty())
        assertNull(RoadPack.encode(mapOf("highway" to "footway"), doubleArrayOf(1.0, 2.0), doubleArrayOf(1.0, 2.0)))
    }

    /** 停著或分不出在哪一條時，只要路名確定就顯示；車道、速限不寫 */
    @Test fun nameWithoutDirection() {
        val main = road(0.0, 0.0, 500.0, "name" to "中山路", "oneway" to "yes", "lanes" to "2", "turn:lanes" to "left|through", "maxspeed" to "50")
        fun parked(roads: List<Road>, x: Double, accuracy: Float = 5f) = RoadMatcher().update({ _, _ -> Tile(roads) }, north(100.0), east(x), null, 0, accuracy)
        val s = parked(listOf(main), 6.0)!!
        assertEquals("中山路", s.title); assertTrue(s.unsure && s.lanes.isEmpty() && s.limit == 0)
        assertNull(parked(listOf(main), 30.0)); assertNull(parked(listOf(main), 6.0, 40f))
        // 另一條路差不多近
        assertNull(parked(listOf(main, road(14.0, 0.0, 500.0, "name" to "中山路2巷")), 6.0))
        assertEquals("中山路", parked(listOf(main, road(30.0, 0.0, 500.0, "name" to "中山路2巷")), 6.0)!!.title)
        val steady = SteadyRoad(); assertEquals("中山路", steady.update(s, false, 0.0)!!.title)
        // 起步後換成完整的資料，再停下來不會退回只有路名
        val full = drive(listOf(main), 100, 130); full.forEach { steady.update(it, true, 10.0, 0f) }
        assertEquals(2, steady.shown!!.lanes.size); assertEquals(2, steady.update(s, false, 0.0)!!.lanes.size)
        // 旁邊平行的是無名小路：路名確定，車道不確定
        val both = drive(listOf(main, road(5.0, 0.0, 500.0)), 100, 120, x = 2.5).last()!!
        assertEquals("中山路", both.title); assertTrue(both.unsure && both.lanes.isEmpty())
        assertEquals("", drive(listOf(main, road(5.0, 0.0, 500.0, "name" to "民生路")), 100, 120, x = 2.5).last()!!.title)
    }

    @Test fun twoWayRoads() {
        val total = road(0.0, 0.0, 500.0, "name" to "A", "highway" to "trunk", "lanes" to "4")
        // 只有雙向合計，不知道本向幾個車道
        assertEquals(RoadMatcher.NO_LANES, drive(listOf(total), 100, 120).last()!!.note)
        val pair = road(0.0, 0.0, 500.0, "name" to "A", "highway" to "trunk", "lanes" to "2")
        assertEquals("1 車道", drive(listOf(pair), 100, 120).last()!!.note)
        val half = road(0.0, 0.0, 500.0, "name" to "A", "lanes" to "3", "lanes:forward" to "2")
        assertEquals("1 車道", drive(listOf(half), 100, 120, bearing = 180f).last()!!.note)
        val split = road(0.0, 0.0, 500.0, "name" to "A", "lanes" to "3", "lanes:forward" to "2", "lanes:backward" to "1")
        assertEquals("2 車道", drive(listOf(split), 100, 120).last()!!.note)
        assertEquals("1 車道", drive(listOf(split), 100, 120, bearing = 180f).last()!!.note)
        val wrongWay = road(0.0, 0.0, 500.0, "name" to "A", "oneway" to "yes")
        assertNull(drive(listOf(wrongWay), 100, 120, bearing = 180f).last())
        val reversed = road(0.0, 0.0, 500.0, "name" to "A", "highway" to "trunk", "oneway" to "-1", "lanes" to "2")
        assertEquals("2 車道", drive(listOf(reversed), 100, 120, bearing = 180f).last()!!.note)
    }

    @Test fun motorcycleRules() {
        fun rule(vararg t: Pair<String, String>) = road(0.0, 0.0, 9.0, *t).rule
        assertEquals(MotoRule.BANNED, rule("motorcycle" to "no"))
        assertEquals(MotoRule.SMALL_BANNED, rule("motorcycle" to "no", "motorcycle:conditional" to "yes @ (displacement >= 250 cc)"))
        assertEquals(MotoRule.SMALL_BANNED, rule("motorroad" to "yes"))
        assertEquals(MotoRule.ALLOWED, rule("motorcycle" to "yes"))
        assertEquals(MotoRule.BANNED, rule("highway" to "motorway"))
        assertEquals(MotoRule.UNKNOWN, rule())
        val s = drive(listOf(road(0.0, 0.0, 500.0, "name" to "中山高架道路", "bridge" to "yes", "layer" to "2")), 100, 120).last()!!
        assertEquals("高架", s.level)
        assertEquals("機車規定未註明", s.ruleText)
    }

    @Test fun elevatedOverGround() {
        val ground = road(0.0, -500.0, 1000.0, "name" to "建國北路", "lanes" to "4")
        val before = road(12.0, -500.0, 0.0, "name" to "建國高架道路", "oneway" to "yes", "lanes" to "1", "bridge" to "yes")
        val above = road(2.0, 0.0, 1000.0, "name" to "建國高架道路", "oneway" to "yes", "lanes" to "2", "bridge" to "yes", "motorcycle" to "no")
        // 一開始就在重疊路段：分不出來就不下結論
        val unclear = drive(listOf(ground, above), 300, 400).last()!!
        assertEquals("高架與平面重疊，無法判斷", unclear.note)
        assertEquals("", unclear.title)
        // 平面道路開過來，中途多出重疊的高架：仍是平面
        val matcher = RoadMatcher()
        drive(listOf(ground), -300, -100, matcher = matcher)
        assertEquals("建國北路", drive(listOf(ground, above), -90, 500, matcher = matcher).last()!!.name)
        // 由引道上高架：沿著相接的路段走
        val ramp = RoadPack.decode(RoadPack.encode(mapOf("highway" to "primary_link", "name" to "建國高架道路", "oneway" to "yes", "bridge" to "yes"),
            doubleArrayOf(north(-500.0), north(0.0)), doubleArrayOf(east(22.0), east(2.0)))!!)
        val up = RoadMatcher()
        val roads = listOf(ground, ramp, above)
        for (i in -500..300 step 10) up.update({ _, _ -> Tile(roads) }, north(i.toDouble()), east(if (i < 0) 2 - i * .04 else 2.0), if (i < 0) 357.7f else 0f, 50, 5f)
        val s = drive(roads, 310, 500, 2.0, matcher = up).last()!!
        assertEquals("建國高架道路", s.name)
        assertEquals("禁行機車", s.ruleText)
        assertEquals(12.0, SpeedCameras.meters(before.lats[0], before.lons[0], lat - 500 / 111_320.0, lon), .8)
    }

    @Test fun parallelSideRoadHidesLanes() {
        val main = road(0.0, 0.0, 900.0, "name" to "民族路", "oneway" to "yes", "lanes" to "3")
        val side = road(5.0, 0.0, 900.0, "name" to "民族路", "oneway" to "yes", "lanes" to "1")
        val s = drive(listOf(main, side), 100, 100, 2.5).last()!!
        assertEquals("民族路", s.name)
        assertEquals(RoadMatcher.NO_LANES, s.note)
    }

    @Test fun arrowsComeFromTheNextPiece() {
        val a = road(0.0, 0.0, 300.0, "name" to "自由路", "oneway" to "yes", "lanes" to "2", "change:lanes" to "yes|yes")
        val b = road(0.0, 300.0, 360.0, "name" to "自由路", "oneway" to "yes", "lanes" to "3", "turn:lanes" to "left|through|right")
        assertTrue(drive(listOf(a, b), 100, 200).last()!!.lanes.none { it.turn.isNotEmpty() })
        val near = drive(listOf(a, b), 200, 250).last()!!
        assertEquals(listOf("left", "through", "right"), near.lanes.map { it.turn })
        assertTrue("${near.toEnd}", near.toEnd in 107..113)
    }

    @Test fun packedFileRoundTrip() {
        val file = File.createTempFile("roads", ".bin")
        val lats = doubleArrayOf(north(0.0), north(2500.0))
        val lons = doubleArrayOf(east(0.0), east(0.0))
        val line = RoadPack.encode(mapOf("highway" to "tertiary", "name" to "測試路", "ref:zh" to "台1線"), lats, lons)!!
        val writer = PackWriter(file)
        RoadPack.tiles(lats, lons).forEach { writer.add(it, listOf(line)) }
        writer.finish(123L, 1)
        val reader = RoadPack.Reader(file.path)
        assertEquals(123L, reader.date)
        assertEquals("測試路  台1線", drive(reader.near(north(1500.0), lon), 1500, 1500).last()!!.title)
        assertTrue(reader.near(23.5, 121.0).isEmpty())
        file.delete()
    }

    @Test fun speedLimitsFollowDirection() {
        val lats = doubleArrayOf(north(0.0), north(900.0)); val lons = doubleArrayOf(east(0.0), east(0.0))
        fun of(vararg tags: Pair<String, String>) = RoadPack.decode(RoadPack.encode(mapOf("highway" to "primary", *tags), lats, lons)!!).let { it.limit(false) to it.limit(true) }
        assertEquals(50 to 50, of("maxspeed" to "50")); assertEquals(60 to 40, of("maxspeed:forward" to "60", "maxspeed:backward" to "40"))
        assertEquals(0 to 0, of()); assertEquals(0 to 0, of("maxspeed" to "walk"))
    }

    @Test fun bundledRoadsCoverTaiwan() {
        val reader = RoadPack.Reader(File("../iosApp/Assets/roads.bin").path)
        // 為道路（OSM way）數，不是切段後的數量；線上更新以此判斷是否異常減少
        assertTrue("${reader.count}", reader.count in 300_000..400_000)
        val state = RoadMatcher().update(reader::tile, 22.6391, 120.3022, 0f, 40, 5f)
        println("sample $state ${state?.title}")
        assertTrue(reader.near(25.0478, 121.5170).any { it.name.startsWith("忠孝西路") })
    }

    /** 在真實路網上模擬行駛：GPS 帶慢速漂移的誤差，統計判斷結果。 */
    @Test fun simulatedDrivesOnRealRoads() = simulate(1.0, .03, .8)

    /** 高樓間的大幅飄移 */
    @Test fun simulatedDrivesBetweenTallBuildings() = simulate(2.5, .08, .5)

    private fun simulate(noise: Double, wrong: Double, right: Double) {
        val reader = RoadPack.Reader(File("../iosApp/Assets/roads.bin").path)
        val random = java.util.Random(7)
        val total = IntArray(4)
        // 每公里換了幾次畫面：單次判斷與穩定後
        val flips = IntArray(2)
        var driven = 0.0
        val elevated = IntArray(4)
        val spots = listOf(22.63 to 120.30, 25.04 to 121.53, 24.15 to 120.66, 22.99 to 120.21, 25.02 to 121.46, 24.99 to 121.30, 23.48 to 120.45, 22.67 to 120.49)
        for ((la, lo) in spots) repeat(12) {
            val roads = reader.near(la + random.nextInt(5) * .01, lo + random.nextInt(5) * .01)
                .filter { it.type[0] in "MTPSR" && it.name.isNotEmpty() && 'k' !in it.type }
            if (roads.isEmpty()) return@repeat
            repeat(6) {
                val road = roads[random.nextInt(roads.size)]
                val matcher = RoadMatcher()
                val steady = SteadyRoad()
                var before = listOf<String?>(null, null)
                var ex = random.nextGaussian() * 4
                var ny = random.nextGaussian() * 4
                for (i in 0 until road.lats.size - 1) {
                    val length = SpeedCameras.meters(road.lats[i], road.lons[i], road.lats[i + 1], road.lons[i + 1])
                    val bearing = SpeedCameras.azimuth(road.lats[i], road.lons[i], road.lats[i + 1], road.lons[i + 1])
                    var d = 0.0
                    while (d < length) {
                        ex = ex * .95 + random.nextGaussian() * 1.2
                        ny = ny * .95 + random.nextGaussian() * 1.2
                        val y = road.lats[i] + (road.lats[i + 1] - road.lats[i]) * d / length + ny * noise / 111_320
                        val x = road.lons[i] + (road.lons[i + 1] - road.lons[i]) * d / length + ex * noise / 102_000
                        val s = matcher.update(reader::tile, y, x, (bearing + random.nextGaussian().toFloat() * 4 + 360) % 360, 45, (6 * noise).toFloat())
                        val calm = steady.update(s, true, 12.5, bearing)
                        listOf(s?.title, calm?.title).let { t ->
                            for (k in 0..1) if (before[k] != null && t[k].orEmpty() != before[k]) flips[k]++
                            before = List(2) { k -> t[k] ?: before[k]?.let { "" } }
                        }
                        driven += 12.5
                        val slot = if (s == null) 0 else if (s.name == road.name) 1 else if (s.title.isEmpty()) 2 else 3
                        total[slot]++
                        if (road.level == "高架") elevated[slot]++
                        d += 12.5
                    }
                }
            }
        }
        println("noise $noise simulated none/right/unclear/wrong ${total.toList()} elevated ${elevated.toList()}")
        println("noise $noise flips per km raw %.2f steady %.2f".format(flips[0] / driven * 1000, flips[1] / driven * 1000))
        assertTrue("steady ${flips[1]} raw ${flips[0]}", flips[1] < flips[0] * .5)
        val sum = total.sum()
        assertTrue("wrong ${total[3]} of $sum", total[3] < sum * wrong)
        assertTrue("right ${total[1]} of $sum", total[1] > sum * right)
    }

    @Test fun roadMarkings() {
        fun state(vararg t: Pair<String, String>, bearing: Float = 0f) = drive(listOf(road(0.0, 0.0, 500.0, "name" to "A", *t)), 100, 120, bearing = bearing).last()!!
        // 沒寫就是不知道，不預設雙黃線
        assertEquals(LineMark.UNKNOWN, state("lanes" to "4").center)
        assertEquals(LineMark.SOLID, state("lanes" to "2", "divider" to "double_solid_yellow").center)
        assertEquals(LineMark.SOLID, state("lanes" to "2", "overtaking" to "no").center)
        assertEquals(listOf(LineMark.DASHED, LineMark.SOLID_LEFT, LineMark.SOLID),
            state("oneway" to "yes", "lanes" to "4", "change:lanes" to "yes|not_right|not_right|no").dividers)
        assertEquals(listOf(LineMark.UNKNOWN), state("oneway" to "yes", "lanes" to "2", "turn:lanes" to "through|through").dividers)
        assertEquals(Curb.RED, state("parking:right:restriction" to "no_stopping").curb)
        assertEquals(Curb.UNKNOWN, state("parking:right:restriction" to "no_stopping", bearing = 180f).curb)
        assertEquals(Curb.YELLOW, state("parking:both:restriction" to "no_parking", bearing = 180f).curb)
        assertEquals("only says no parking", Curb.UNKNOWN, state("parking:both" to "no").curb)
    }

    @Test fun zebraCrossings() {
        fun zebra(vararg t: Pair<String, String>) = RoadPack.isZebra(mapOf("highway" to "crossing") + t)
        assertTrue(zebra("crossing:markings" to "zebra") && zebra("crossing_ref" to "zebra"))
        assertTrue("only says marked", !zebra("crossing" to "marked") && !zebra("crossing:markings" to "yes"))
        assertTrue(!zebra() && !zebra("crossing" to "traffic_signals") && !zebra("crossing" to "marked", "crossing:markings" to "no"))
        val a = road(0.0, 0.0, 300.0, "name" to "A")
        val b = road(0.0, 300.0, 400.0, "name" to "A")
        val tile = Tile(listOf(a, b), listOf(doubleArrayOf(north(330.0), lon), doubleArrayOf(north(310.0), east(9.0))))
        val s = RoadMatcher().update({ _, _ -> tile }, north(290.0), lon, 0f, 40, 5f)!!
        assertTrue("${s.zebra}", s.zebra in 38..42)
        assertEquals("behind", -1, RoadMatcher().update({ _, _ -> tile }, north(290.0), lon, 180f, 40, 5f)!!.zebra)
    }

    @Test fun bareLaneCountIsNotTrusted() {
        assertEquals(RoadMatcher.NO_LANES, drive(listOf(road(0.0, 0.0, 500.0, "name" to "站西路", "oneway" to "yes", "lanes" to "3")), 100, 200).last()!!.note)
        assertEquals(RoadMatcher.NO_LANES, drive(listOf(road(0.0, 0.0, 500.0, "name" to "A", "lanes" to "4")), 100, 200).last()!!.note)
        assertEquals("2 車道", drive(listOf(road(0.0, 0.0, 500.0, "name" to "A", "lanes" to "4", "lanes:forward" to "2", "lanes:backward" to "2")), 100, 200).last()!!.note)
    }

    @Test fun lanesAreCheckedAgainstDetectors() {
        fun note(lanes: Int, vararg t: Pair<String, String>, heading: Float = 0f, east: Double = 0.0, name: String = "A"): String {
            val tile = Tile(listOf(road(0.0, 0.0, 500.0, "name" to "A", *t))) + Tile(emptyList(), checks = listOf(LaneCheck(north(120.0), east(east), heading, lanes, name)))
            return RoadMatcher().update({ _, _ -> tile }, north(100.0), lon, 0f, 40, 5f)!!.note
        }
        val bare = arrayOf("oneway" to "yes", "lanes" to "3")
        val split = arrayOf("lanes" to "4", "lanes:forward" to "2", "lanes:backward" to "2")
        assertEquals("agreed total is shown", "3 車道", note(3, *bare))
        assertEquals("2 車道", note(2, "lanes" to "4"))
        assertEquals("2 車道", note(2, *split))
        for (n in listOf(0, 4)) assertEquals("disputed $n", RoadMatcher.NO_LANES, note(n, *split))
        assertEquals("other number", RoadMatcher.NO_LANES, note(2, *bare))
        assertEquals("opposite direction", RoadMatcher.NO_LANES, note(3, *bare, heading = 180f))
        assertEquals("other road", RoadMatcher.NO_LANES, note(3, *bare, name = "B"))
        assertEquals("parallel road", RoadMatcher.NO_LANES, note(3, *bare, east = 15.0))
    }

    @Test fun lanesSeenOnPhotosAreMarked() {
        val file = File.createTempFile("roads", ".bin")
        val writer = PackWriter(file)
        writer.add(RoadPack.key(lat, lon), listOf("S\t#參考 A\t${north(120.0)}\t$lon\t0\t2025\tn..\tsd"))
        writer.finish(1, 0)
        val views = RoadPack.Reader(file.path).tile(lat, lon)
        assertTrue("older apps skip it", views.limits.isEmpty())
        fun state(heading: Float, at: Double, vararg t: Pair<String, String>) =
            RoadMatcher().update({ _, _ -> Tile(listOf(road(0.0, 0.0, 500.0, "name" to "A", *t))) + views }, north(at), lon, heading, 40, 5f)!!
        val seen = state(0f, 100.0)
        assertEquals("3 車道", seen.note)
        assertEquals(2025, seen.viewed)
        assertEquals(listOf(true, false, false), seen.lanes.map { it.motoBanned })
        assertEquals(listOf(LineMark.LINE, LineMark.DASHED), seen.dividers)
        // 只供參考，不拿來判斷兩段式左轉
        assertEquals(HookTurn.NONE, HookTurnWatcher.judge(seen, HookTurnWatcher.Companion.Crossing(wideRule = true)))
        assertEquals("opposite direction", RoadMatcher.NO_LANES, state(180f, 100.0).note)
        assertEquals("too far", RoadMatcher.NO_LANES, state(0f, 300.0).note)
        val published = state(0f, 100.0, "lanes" to "4", "lanes:forward" to "2", "lanes:backward" to "2")
        assertEquals("published data comes first", "2 車道" to 0, published.note to published.viewed)
    }

    @Test fun slowLanesAreNamed() {
        val file = File.createTempFile("roads", ".bin")
        PackWriter(file).run { add(RoadPack.key(lat, lon), listOf("S\t#參考 A\t${north(120.0)}\t$lon\t0\t2024\tn.l\tds")); finish(1, 0) }
        val tile = Tile(listOf(road(0.0, 0.0, 500.0, "name" to "A"))) + RoadPack.Reader(file.path).tile(lat, lon)
        val seen = RoadMatcher().update({ _, _ -> tile }, north(100.0), lon, 0f, 40, 5f)!!
        assertEquals("2 車道＋慢車道", seen.note)
        assertEquals(listOf(false, false, true), seen.lanes.map { it.slow })
        assertEquals("3 車道＋機車道", RoadMatcher.count(listOf(Lane(), Lane(), Lane(), Lane(motoOnly = true))))
        assertEquals("1 車道", RoadMatcher.count(listOf(Lane(motoOnly = true))))
        assertFalse(seen.apron)
    }

    @Test fun pavementOutsideTheEdgeLine() {
        val file = File.createTempFile("roads", ".bin")
        PackWriter(file).run { add(RoadPack.key(lat, lon), listOf("S\t#參考 A\t${north(120.0)}\t$lon\t0\t2024\t..\td\te")); finish(1, 0) }
        val tile = Tile(listOf(road(0.0, 0.0, 500.0, "name" to "A"))) + RoadPack.Reader(file.path).tile(lat, lon)
        val seen = RoadMatcher().update({ _, _ -> tile }, north(100.0), lon, 0f, 40, 5f)!!
        assertEquals("2 車道", seen.note)
        assertTrue(seen.apron)
    }

    @Test fun sidewalksAreOnTheRightSide() {
        fun walk(vararg t: Pair<String, String>) = road(0.0, 0.0, 9.0, *t).let { it.walk(false) to it.walk(true) }
        assertEquals(false to false, walk())
        assertEquals(true to true, walk("sidewalk" to "both"))
        assertEquals(true to false, walk("sidewalk" to "right", "maxspeed" to "50"))
        assertEquals(false to true, walk("sidewalk:left" to "separate"))
        assertEquals("drawn against traffic", false to true, walk("sidewalk" to "right", "oneway" to "-1"))
        assertEquals(false to false, walk("sidewalk" to "no", "sidewalk:both" to "no"))
        assertEquals(50, road(0.0, 0.0, 9.0, "sidewalk" to "right", "maxspeed" to "50").limit(false))
        assertEquals("the limit column stays readable", 0, road(0.0, 0.0, 9.0, "sidewalk" to "right").limit(false))
        val state = RoadMatcher().update({ _, _ -> Tile(listOf(road(0.0, 0.0, 500.0, "name" to "A", "sidewalk" to "right"))) }, north(100.0), lon, 180f, 40, 5f)!!
        assertFalse("other side", state.walk)
    }

    @Test fun busAndScooterLanes() {
        val bus = road(0.0, 0.0, 9.0, "oneway" to "yes", "lanes" to "3", "bus:lanes" to "designated||", "access:lanes" to "no||")
        assertEquals(listOf(true, false, false), bus.lanesFor(false).map { it.busOnly })
        val scooter = road(0.0, 0.0, 9.0, "oneway" to "yes", "lanes" to "2", "moped:lanes" to "|designated", "motorcycle:lanes" to "no|")
        assertEquals(listOf(false, true), scooter.lanesFor(false).map { it.motoOnly })
        assertEquals(listOf(true, false), scooter.lanesFor(false).map { it.motoBanned })
        assertTrue(road(0.0, 0.0, 9.0, "oneway" to "yes", "lanes" to "2", "bus:lanes" to "designated||").lanesFor(false).isEmpty())
        assertTrue(road(0.0, 0.0, 9.0, "oneway" to "yes", "lanes" to "2", "vehicle:lanes" to "|no").lanesFor(false).isEmpty())
    }

    @Test fun namedAlleysAreRoads() {
        val a = doubleArrayOf(1.0, 2.0)
        assertEquals("左營大路442巷", RoadPack.decode(RoadPack.encode(mapOf("highway" to "service", "name" to "左營大路442巷"), a, a)!!).name)
        assertNull(RoadPack.encode(mapOf("highway" to "service"), a, a))
    }

    @Test fun bundledLaneChecks() {
        val roads = RoadPack.Reader(File("../iosApp/Assets/roads.bin").path)
        val marks = RoadPack.Reader(File("../iosApp/Assets/marks.bin").path)
        // 本島、澎湖、金門、馬祖、東引都有道路
        for ((la, lo) in listOf(22.63 to 120.30, 23.566 to 119.566, 24.434 to 118.318, 26.158 to 119.951, 26.368 to 120.490))
            assertTrue("$la $lo", (-1..1).any { y -> (-1..1).any { x -> roads.near(la + y * .01, lo + x * .01).any { it.name.isNotEmpty() } } })
        var agreed = 0
        var disputed = 0
        var shown = 0
        var hidden = 0
        for (i in 0..30) for (c in marks.tile(25.0 + i * .01, 121.0 + i * .02).checks + marks.tile(25.03 + i % 6 * .01, 121.51 + i / 6 * .01).checks) {
            val s = RoadMatcher().update({ a, o -> roads.tile(a, o) + marks.tile(a, o) }, c.lat, c.lon, c.heading, 60, 5f) ?: continue
            if (c.lanes == 0) { disputed++; if (s.lanes.isEmpty()) hidden++ } else { agreed++; if (s.lanes.size == c.lanes) shown++ }
        }
        println("lane checks: agreed $agreed shown $shown, disputed $disputed hidden $hidden")
        assertTrue(agreed > 50 && shown > agreed * .7)
        assertTrue(disputed > 20 && hidden > disputed * .9)
    }

    @Test fun newRoadShowsSoonerAfterTurning() {
        fun state(name: String, toEnd: Int = 300) = RoadState(name, "", "", emptyList(), false, MotoRule.UNKNOWN, false, toEnd, RoadMatcher.NO_LANES)
        fun fixes(toEnd: Int, bearing: Float): Int {
            val s = SteadyRoad()
            repeat(3) { s.update(state("博愛一路", toEnd), true, 12.0, 0f) }
            return (1..5).first { s.update(state("建國三路"), true, 12.0, bearing); s.shown!!.name == "建國三路" }
        }
        assertEquals("parallel road needs three", 3, fixes(300, 10f))
        assertEquals("turned", 2, fixes(300, 90f))
        assertEquals("road has ended", 2, fixes(15, 10f))
    }

    @Test fun displayDoesNotFlicker() {
        fun state(name: String, zebra: Int = -1) = RoadState(name, "", "", emptyList(), false, MotoRule.UNKNOWN, false, 100, RoadMatcher.NO_LANES, zebra = zebra)
        val s = SteadyRoad()
        repeat(2) { s.update(state("博愛一路"), true, 12.0) }
        assertEquals("博愛一路", s.shown!!.title)
        // 短暫對不上、或跳到旁邊的路一兩次，都不換畫面
        repeat(4) { s.update(null, true, 12.0) }
        repeat(2) { s.update(state("車站路"), true, 12.0) }
        s.update(state("博愛一路"), true, 12.0)
        assertEquals("博愛一路", s.shown!!.title)
        repeat(3) { s.update(state("車站路"), true, 12.0) }
        assertEquals("車站路", s.shown!!.title)
        // 停車時畫面不變
        repeat(20) { s.update(null, false, 0.0) }
        assertEquals("車站路", s.shown!!.title)
        // 斑馬線出現一次不算，連續兩次才畫；之後斷訊時照距離推移，過了就消失
        s.update(state("車站路", 50), true, 12.0)
        assertEquals(-1, s.shown!!.zebra)
        s.update(state("車站路", 38), true, 12.0)
        assertEquals(38, s.shown!!.zebra)
        repeat(2) { s.update(null, true, 15.0) }
        assertEquals(8, s.shown!!.zebra)
        s.update(null, true, 15.0)
        assertEquals(-1, s.shown!!.zebra)
        repeat(12) { s.update(null, true, 12.0) }
        assertNull(s.shown)
    }

    @Test fun officialMarkingsInTaipei() {
        val roads = RoadPack.Reader(File("../iosApp/Assets/roads.bin").path)
        val marks = RoadPack.Reader(File("../iosApp/Assets/marks.bin").path)
        var red = 0
        var yellow = 0
        var zebra = 0
        var n = 0
        for (i in 0..6) for (r in roads.near(25.03 + i * .01, 121.54).filter { it.type[0] in "PSR" && it.name.isNotEmpty() }) {
            val k = r.lats.size / 2 - 1
            val b = SpeedCameras.azimuth(r.lats[k], r.lons[k], r.lats[k + 1], r.lons[k + 1])
            val s = RoadMatcher().update({ a, o -> roads.tile(a, o) + marks.tile(a, o) }, (r.lats[k] + r.lats[k + 1]) / 2, (r.lons[k] + r.lons[k + 1]) / 2, b, 40, 5f) ?: continue
            n++
            if (s.curb == Curb.RED) red++
            if (s.curb == Curb.YELLOW) yellow++
            if (s.zebra >= 0) zebra++
        }
        println("taipei of $n: red $red yellow $yellow zebra $zebra")
        assertTrue(red > n / 5 && zebra > 0)
        assertEquals("code without a description", 0, yellow)
    }

    @Test fun routeSigns() {
        fun of(ref: String, type: String = "P") = RouteSign.of(ref, type).map { "${it.kind} ${it.area}${it.number}" }
        assertEquals(listOf("NATIONAL 3甲"), of("國道3甲號", "M"))
        assertEquals(listOf("NATIONAL 1"), of("1", "M"))
        assertEquals(listOf("PROVINCIAL 1"), of("台1線"))
        assertEquals(listOf("EXPRESSWAY 61", "PROVINCIAL 17"), of("台61線;台17線"))
        assertEquals(listOf("PROVINCIAL 74甲"), of("74甲"))
        assertEquals(listOf("COUNTY 173甲"), of("173甲", "S"))
        assertEquals(listOf("TOWNSHIP 桃53-1"), of("桃53-1", "R"))
        // 分不出種類、農路、匝道名稱都不畫
        for ((ref, type) in listOf("21" to "R", "農北店007" to "L", "泉源里" to "L", "國道5號 羅東北上入口" to "Pk", "" to "P", "17B" to "P")) assertTrue(ref, of(ref, type).isEmpty())
    }

    @Test fun oneLaneEachWayFromRecords() {
        fun seen(count: Int, vararg tags: Pair<String, String>): Int {
            val tile = Tile(listOf(road(0.0, 0.0, 500.0, *tags)), checks = listOf(LaneCheck(north(20.0), lon, 0f, count, "A")))
            return RoadMatcher().let { m -> (0..20 step 10).map { m.update({ _, _ -> tile }, north(it.toDouble()), lon, 0f, 50, 5f) }.last()!!.lanes.size }
        }
        assertEquals(1, seen(1, "name" to "A"))
        // 沒有寫車道數時，其他數目與單行道都不採用
        assertEquals(0, seen(2, "name" to "A"))
        assertEquals(0, seen(1, "name" to "A", "oneway" to "yes"))
        assertEquals(0, seen(1, "name" to "A", "lanes" to "4"))
    }

    /** 只收市府速限表列出的路，沒有推算值 */
    @Test fun onlyPublishedLimitsAreBundled() {
        val reader = RoadPack.Reader(File("../iosApp/Assets/limits.bin").path)
        assertTrue(reader.tile(22.6502, 120.3032).limits.isEmpty()); assertTrue(reader.tile(22.6397, 120.3195).limits.isEmpty())
        val here = reader.tile(25.1088, 121.5117).limits
        assertTrue("$here", here.any { it.name.startsWith("承德路") && it.limit == 60 })
        // 同一條路 180 公尺內才採用
        val tile = { la: Double, lo: Double -> Tile(listOf(road(0.0, 0.0, 500.0, "name" to "A"))) + Tile(emptyList(), limits = listOf(RoadLimit("A", north(100.0), lon, 40), RoadLimit("B", north(100.0), lon, 90))) }
        assertEquals(40, RoadMatcher().let { m -> (0..20 step 10).map { m.update(tile, north(it.toDouble()), lon, 0f, 50, 5f) }.last()!! }.listed)
        assertEquals(0, RoadMatcher().let { m -> (380..400 step 10).map { m.update(tile, north(it.toDouble()), lon, 0f, 50, 5f) }.last()!! }.listed)
    }

    @Test fun motorcycleBanFollowsTheClock() {
        val ban = MotoBan("A", north(100.0), lon, 0f, 623)
        fun seen(hour: Int, bearing: Float = 0f, vararg tags: Pair<String, String> = arrayOf("name" to "A")): RoadState {
            val tile = Tile(listOf(road(0.0, 0.0, 500.0, *tags)), bans = listOf(ban))
            return RoadMatcher { hour }.update({ _, _ -> tile }, north(100.0), lon, bearing, 40, 5f)!!
        }
        assertEquals(MotoRule.BANNED, seen(12).rule)
        assertEquals("6–23 時", seen(6).banHours)
        assertNotEquals(MotoRule.BANNED, seen(23).rule)
        assertNotEquals(MotoRule.BANNED, seen(5).rule)
        assertNotEquals("other direction", MotoRule.BANNED, seen(12, 180f).rule)
        assertNotEquals("another road", MotoRule.BANNED, seen(12, 0f, "name" to "B").rule)
        assertTrue(MotoBan("A", 0.0, 0.0, 0f, 0).on(3))
    }

    @Test fun taichungAndNewTaipeiTurnsInBundledFile() {
        val limits = RoadPack.Reader(File("../iosApp/Assets/limits.bin").path)
        val tile = { la: Double, lo: Double -> limits.tile(la, lo) }
        fun at(lat: Double, lon: Double, bearing: Float): HookTurnWatcher.Companion.Crossing {
            val r = Math.toRadians(bearing.toDouble())
            val la = lat - 200 * Math.cos(r) / 111_320
            val lo = lon - 200 * Math.sin(r) / 111_320 / Math.cos(Math.toRadians(lat))
            return HookTurnWatcher.crossing(tile, la, lo, bearing, 200.0, null)
        }
        assertTrue("大業路與文心路一段", at(24.15361, 120.64682, 90f).direct && at(24.15361, 120.64682, 180f).direct)
        assertTrue("河南路二段往東", at(24.17613, 120.65893, 99f).direct); assertFalse(at(24.17613, 120.65893, 299f).direct)
        assertTrue("新莊中正路左轉大觀街", at(25.03638, 121.45371, 77f).direct); assertFalse(at(25.03638, 121.45371, 3f).direct)
    }

    @Test fun taipeiTurnsAndBansInBundledFile() {
        val roads = RoadPack.Reader(File("../iosApp/Assets/roads.bin").path)
        val limits = RoadPack.Reader(File("../iosApp/Assets/limits.bin").path)
        val tile = { la: Double, lo: Double -> roads.tile(la, lo) + limits.tile(la, lo) }
        assertTrue(limits.tile(25.0368, 121.5681).wideRule)
        val ban = limits.tile(25.0464, 121.5170).bans.first { it.name == "忠孝西路一段" }
        fun rule(hour: Int) = RoadMatcher { hour }.update(tile, ban.lat, ban.lon, ban.heading, 40, 3f)?.rule
        assertEquals(MotoRule.BANNED, rule(12))
        assertNotEquals(MotoRule.BANNED, rule(2))
        fun at(lat: Double, lon: Double, bearing: Float): HookTurnWatcher.Companion.Crossing {
            val r = Math.toRadians(bearing.toDouble())
            val la = lat - 200 * Math.cos(r) / 111_320
            val lo = lon - 200 * Math.sin(r) / 111_320 / Math.cos(Math.toRadians(lat))
            return HookTurnWatcher.crossing(tile, la, lo, bearing, 200.0, null)
        }
        // 松壽路與松仁路只有由西往北可以直接左轉
        assertTrue(at(25.03583, 121.56835, 90f).direct)
        assertFalse(at(25.03583, 121.56835, 270f).direct)
        assertTrue(at(25.03118, 121.50058, 88f).twoStage)
        assertFalse(at(25.03118, 121.50058, 180f).twoStage)
    }
}
