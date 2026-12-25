package kanlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.cos

class SpeedCamerasTest {
    private val lat = 22.63
    private val lon = 120.30
    private fun cam(north: Double, east: Double = 0.0, heading: Int? = null, limit: Int = 50) = SpeedCamera(
        lat + north / 111_320, lon + east / (111_320 * cos(Math.toRadians(lat))), limit, "n$north e$east", heading, CamKind.FIXED)

    private fun SpeedCameras.Tracker.at(cams: List<SpeedCamera>, north: Double, bearing: Float? = 0f, speed: Int? = 50) =
        update(cams, lat + north / 111_320, lon, bearing, speed)

    @Test fun directions() {
        assertEquals(180, SpeedCameras.headingOf("北向南")); assertEquals(0, SpeedCameras.headingOf("南往北"))
        assertEquals(45, SpeedCameras.headingOf("西南向東北")); assertEquals(180, SpeedCameras.headingOf("往南"))
        assertEquals(90, SpeedCameras.headingOf("東向")); assertEquals(180, SpeedCameras.headingOf("南下車道"))
        assertEquals(0, SpeedCameras.headingOf("往北方向"))
        for (t in listOf("雙向", "南北雙向", "", "南北向", "北往東", "南向北、北向南", "東西向南", "往南寮", "往大溪方向", "東西南北"))
            assertNull(t, SpeedCameras.headingOf(t))
    }

    @Test fun approachPassAndClear() {
        val t = SpeedCameras.Tracker(); val cams = listOf(cam(600.0))
        assertNull(t.at(cams, 0.0)); assertEquals(400.0, t.at(cams, 200.0)!!.meters.toDouble(), 2.0)
        assertEquals(20.0, t.at(cams, 580.0)!!.meters.toDouble(), 2.0); assertNull(t.at(cams, 610.0))
        assertEquals("fast roads warn earlier", 900.0, SpeedCameras.Tracker().at(listOf(cam(900.0)), 0.0, speed = 90)!!.meters.toDouble(), 2.0)
    }

    @Test fun oppositeLaneParallelRoadAndBehindAreIgnored() {
        assertNull(SpeedCameras.Tracker().at(listOf(cam(200.0, heading = 180)), 0.0))
        assertNotNull(SpeedCameras.Tracker().at(listOf(cam(200.0, heading = 0)), 0.0))
        assertNotNull(SpeedCameras.Tracker().at(listOf(cam(200.0)), 0.0))
        assertNull(SpeedCameras.Tracker().at(listOf(cam(200.0, east = 100.0)), 0.0))
        assertNull(SpeedCameras.Tracker().at(listOf(cam(-50.0)), 0.0))
    }

    @Test fun waitingAtLightKeepsWarningButNeverStartsOne() {
        val cams = listOf(cam(300.0)); val t = SpeedCameras.Tracker()
        assertNull(t.at(cams, 100.0, bearing = null, speed = 0))
        assertNotNull(t.at(cams, 100.0)); assertNotNull(t.at(cams, 101.0, bearing = null, speed = 0))
        assertNotNull(t.at(cams, 101.0, bearing = 170f, speed = 2))
        assertNull(t.at(cams, 20.0, bearing = null, speed = null))
    }

    @Test fun nearestAheadWins() =
        assertEquals("n150.0 e0.0", SpeedCameras.Tracker().at(listOf(cam(400.0), cam(150.0)), 0.0)!!.camera.address)

    @Test fun bundledDataCoversKaohsiung() {
        val all = File("../iosApp/Assets/cameras.bin").readBytes().let(SpeedCameras::parse)
        assertTrue("${all.size}", all.size > 2000)
        assertTrue(all.all { it.lat in 21.8..25.4 && it.lon in 120.0..122.1 })
        val kaohsiung = all.filter { "高雄" in it.address }
        assertTrue("${kaohsiung.size}", kaohsiung.size > 100)
        // 高雄市警局資料：中山二路 432 號前，南向北、速限 50。往北開應提醒，往南開不應提醒這一處
        val cam = all.single { "中山二路432號" in it.address }
        fun drive(bearing: Float, from: Double) = SpeedCameras.Tracker()
            .update(all, cam.lat + from / 111_320, cam.lon, bearing, 45)
        val hit = drive(0f, -100.0)!!
        assertEquals(cam.address, hit.camera.address); assertEquals(50, hit.camera.limit)
        assertTrue(drive(180f, 100.0)?.camera !== cam)
    }

    private fun make(address: String, kind: CamKind = CamKind.FIXED, limit: Int = 60, heading: Int? = null, source: String = "") =
        SpeedCamera(lat, lon, limit, address, heading, kind, source)

    @Test fun carAndMotorcycleLanes() {
        val slow = make("臺灣大道二段近忠明路口(機/慢車道限速40公里)")
        assertEquals(60 to 40, slow.mainLimit to slow.slowLimit)
        val pole = make("臺灣大道四段近東大路一段(側門慢車道)", limit = 40)
        assertEquals(0 to 40, pole.mainLimit to pole.slowLimit)
        assertTrue(slow.appliesTo(RideMode.CAR) && slow.appliesTo(RideMode.MOTO))
        assertEquals(40, make("彰化縣彰化市台74甲線3.4公里(慢車道速限40公里/小時)").slowLimit)
        val tunnel = make("高雄市前鎮區過港隧道北孔〈前鎮往旗津方向〉機車道1100M處")
        assertTrue(!tunnel.appliesTo(RideMode.CAR) && tunnel.appliesTo(RideMode.MOTO))
        assertTrue(!make("國道1號南向", source = "nfb-speed").appliesTo(RideMode.MOTO))
        assertTrue(!make("高雄市鳳山區三商街高速公路口機慢車專用道往南415公尺處").appliesTo(RideMode.CAR))
        assertTrue(make("高雄市三民區民族一路國道下方").appliesTo(RideMode.MOTO))
    }

    @Test fun sectionLengths() {
        assertEquals(1000, make("造橋鄉台13甲線11公里至10公里", CamKind.SECTION, heading = 0).sectionMeters)
        assertEquals(2900, SpeedCamera.sectionLength("內門區市道182號28.9K至31.8K( 往西-台南市龍崎區方向)"))
        assertEquals(3000, SpeedCamera.sectionLength("內門區台3線389.5至392.5K(往北)"))
        assertEquals(1800, SpeedCamera.sectionLength("新北市中和區台64線快速公路東向21.4K主線至23.2K"))
        assertEquals(1200, SpeedCamera.sectionLength("桃園市龍潭區台三線50.5K新龍路口至51.7K健康路口"))
        for (t in listOf("臺北市大安區、文山區辛亥隧道", "臺中市豐原區豐原大道二段(豐南街66巷至240巷)", "台61線快速道路157.8K至151.6K(南向北)迄",
            "苗栗縣造橋鄉台13甲線8.3公里至9.5公里及9.8公里至11公里")) assertEquals(t, 0, SpeedCamera.sectionLength(t))
        assertEquals("no single direction, no average", 0, make("造橋鄉台13甲線11公里至10公里", CamKind.SECTION).sectionMeters)
    }

    @Test fun speedCameraBeatsTechAndPassIsReported() {
        val tech = make("路口各項違規(闖紅燈)", CamKind.TECH).let { SpeedCamera(lat + 100 / 111_320.0, lon, 0, it.address, null, it.kind) }
        assertEquals("tech_red", tech.sign.clip)
        val speed = cam(300.0); val t = SpeedCameras.Tracker()
        assertEquals(speed, t.at(listOf(tech, speed), 0.0)!!.camera)
        assertEquals(tech, SpeedCameras.Tracker().at(listOf(tech), 0.0)!!.camera)
        assertNull(SpeedCameras.Tracker().at(listOf(tech), -200.0))
        t.at(listOf(speed), 290.0); assertNull(t.passed); assertNull(t.at(listOf(speed), 305.0)); assertEquals(speed, t.passed)
        t.at(listOf(speed), 320.0); assertNull(t.passed)
    }

    @Test fun bundledMobileRoads() {
        val (roads, points) = File("../iosApp/Assets/mobile.bin").readBytes().let(SpeedCameras::parseMobile)
        assertTrue("${roads.size} ${points.size}", roads.size > 500 && points.size > 100)
        val minsheng = roads.first { it.name == "民族一路" && "三民" in it.district }
        val line = minsheng.lines.first { it.size >= 4 }
        val bearing = Math.toDegrees(kotlin.math.atan2((line[3] - line[1]) * cos(Math.toRadians(line[0])), line[2] - line[0])).toFloat()
        val mid = Pair((line[0] + line[2]) / 2, (line[1] + line[3]) / 2)
        assertEquals("民族一路", SpeedCameras.roadAt(roads, mid.first, mid.second, bearing)!!.name)
        assertNull("crossing traffic", SpeedCameras.roadAt(listOf(minsheng), mid.first, mid.second, bearing + 90))
        assertNull(SpeedCameras.roadAt(roads, 23.9, 121.0, 0f))
    }

    @Test fun signsFollowThePublishedDataset() {
        val all = File("../iosApp/Assets/cameras.bin").readBytes().let(SpeedCameras::parse).filter { it.kind == CamKind.TECH }
        val counts = all.groupingBy { it.sign }.eachCount()
        assertTrue("$counts", counts.getValue(Sign.TECH_PED) >= 30 && counts.getValue(Sign.TECH_LRT) >= 60 && counts.getValue(Sign.TECH_RAIL) >= 5 && counts.getValue(Sign.TECH_RED) >= 50)
        assertEquals("unknown stays general", Sign.TECH, Sign.of(CamKind.TECH, "桃園市桃園區三民路一段與自強路口", "ty-tech"))
        assertEquals(Sign.TUNNEL, Sign.of(CamKind.FIXED, "國道5號雪山隧道", "npa"))
    }

    @Test fun everySpokenClipExists() {
        val limits = listOf(20, 25, 30, 35, 40, 50, 60, 70, 80, 90, 100, 110)
        val need = limits.flatMap { l -> listOf("fixed", "redspeed", "red", "section", "mobile", "moto", "over", "mobile_road").flatMap { listOf(it, "${it}_$l") } + "limit_$l" } +
            (1..10).flatMap { listOf("dist_${it * 100}", "left_$it") } + (20..150).map { "speed_$it" } +
            AlertPlanner.SPOKEN_TOTALS.map { "total_$it" } + (1..10).map { "about_$it" } +
            listOf("tech", "tech_rail", "tech_sidewalk", "tech_red", "tech_ped", "tech_park", "tech_truck", "tech_turn", "tech_lrt", "also", "also_rail", "also_lrt", "also_ped", "also_turn", "slow", "avg", "cur", "cap", "avg_ok", "marked", "updated",
            "section_in", "section_out", "avg_over", "passed", "school", "tunnel", "gps_ok", "gps_lost", "car_mode", "moto_mode", "silence")
        val tones = Tone.entries.flatMap { it.sample }.distinct()
        val files = Sounds.SPEAKERS.indices.flatMap { s -> need.map { Sounds.file(it, s) { 0 } } } +
            (Sounds.STYLE_NAMES.indices - Sounds.NONE).flatMap { style -> tones.map { clip -> Sounds.file(clip, 0) { style } } }
        assertEquals(emptyList<String?>(), files.distinct().filter { it == null || !File("../iosApp/Assets/$it").isFile })
        assertTrue(tones.all { clip -> Sounds.file(clip, 0) { Sounds.NONE } == null })
        assertEquals("無", Sounds.STYLE_NAMES[Sounds.NONE])
        assertEquals(Sounds.STYLE_NAMES.indices - Sounds.NONE, Sounds.GROUPS.flatMap { it.second })
    }

    @Test fun announcedPointsWaitForTheirDay() {
        fun point(since: String, address: String = "甲路與乙路口（闖紅燈）") = SpeedCamera(lat, lon, 0, address, null, CamKind.TECH, "", since)
        assertTrue(point("").startedBy("2026-12-23"))
        assertTrue(!point("2027-01-01").startedBy("2026-12-31") && point("2027-01-01").startedBy("2027-01-01") && point("2027-01-01").startedBy("2027-03-01"))
        assertTrue("no date yet", !point("?").startedBy("2099-01-01"))
        val undated = point("?")
        assertEquals(listOf("2027-01-01", "?"), SpeedCameras.pending(listOf(undated, point("2027-01-01")), emptyList()).map { it.since })
        assertTrue("listed officially", SpeedCameras.pending(listOf(undated), listOf(point(""))).isEmpty())
        val all = java.io.File("../iosApp/Assets/extra.bin").readBytes().let(SpeedCameras::parse)
        assertTrue(all.all { it.since.isEmpty() || it.since == "?" || Regex("20\\d\\d-\\d\\d-\\d\\d").matches(it.since) })
        val later = all.filter { !it.startedBy("2026-12-23") }
        println("upcoming ${later.size} ${later.groupingBy { it.since }.eachCount()}")
        assertTrue(later.any { "站東路延伸段" in it.address } && later.none { it.sign == Sign.TECH && it.since != "?" })
    }

    @Test fun extraAnnouncements() {
        fun load(name: String) = java.io.File("../iosApp/Assets/$name").readBytes().let(SpeedCameras::parse)
        val official = load("cameras.bin")
        val extra = load("extra.bin")
        val all = SpeedCameras.merge(official, extra)
        val added = all.filter { it in extra.toSet() }
        fun tally(list: List<SpeedCamera>) = list.groupingBy { if (it.kind == CamKind.TECH) "科技" else it.kind.label }.eachCount()
        println("TALLY 原 ${tally(official)} 現 ${tally(all)} 高雄原 ${tally(official.filter { it.address.contains("高雄") })}")
        println("official ${official.size} extra ${extra.size} added ${added.size} total ${all.size} | " + added.groupingBy { it.address.take(3) + it.sign.title }.eachCount())
        // 公告的每一筆，合併後都有同一處、方向相容、取締內容相同的點
        for (e in extra) assertTrue(e.address, all.any { o ->
            SpeedCameras.meters(o.lat, o.lon, e.lat, e.lon) < 60 && (o.heading == null || e.heading == null || SpeedCameras.angleBetween(o.heading!!.toFloat(), e.heading!!.toFloat()) <= 45) &&
                (o.sign == e.sign || e.kind != CamKind.TECH && o.kind in listOf(e.kind, CamKind.RED_SPEED, CamKind.SECTION))
        })
        // 高雄快慢車道速限不同的路口，兩個都要留著
        val hsiaoKang = all.filter { "沿海一路與康莊路口" in it.address && it.kind == CamKind.RED }
        assertEquals(listOf(60 to 40), hsiaoKang.map { it.mainLimit to it.slowLimit })
        assertTrue(all.all { it.limit in 0..120 })
        // 國道便道口取締違規左轉的，不能當成測速照相
        val turning = all.filter { "九如一路" in it.address && "中山高" in it.address }
        assertTrue("${turning.map { it.address }}", turning.size == 2 && turning.all { it.kind == CamKind.TECH })
        assertTrue(all.any { "南星路口(慢車道)" in it.address && it.limit == 40 } && all.any { "南星路口(快車道)" in it.address && it.limit == 50 })
        assertEquals(6, extra.count { it.kind == CamKind.SECTION && it.address.startsWith("高雄市") })
        assertTrue(extra.any { it.address.startsWith("澎湖縣") } && extra.any { it.address.startsWith("金門縣") })
        assertEquals(Sign.TECH_PARK, extra.first { "站西路" in it.address }.sign)
        // 由南往北騎進站西路時會提醒
        assertTrue("站西路" in SpeedCameras.Tracker().update(all, 22.6385, 120.30163, 2f, 40)!!.camera.address)
        assertTrue(extra.any { it.sign == Sign.TECH_BAN })
        assertEquals(1308, extra.first { "全長1307.7公尺" in it.address }.totalMeters)
        // 蘇花改隧道禁行普通重機：只在機車模式提醒
        val tunnels = all.filter { "禁行普通重機" in it.address }
        assertEquals(6, tunnels.size)
        assertTrue(tunnels.all { it.sign == Sign.TECH_BAN && it.appliesTo(RideMode.MOTO) && !it.appliesTo(RideMode.CAR) })
        // 違規項目寫「禁行機車道」的路口不是機車專用
        assertTrue(all.filter { "禁行機車道" in it.address }.let { it.isNotEmpty() && it.all { c -> c.appliesTo(RideMode.CAR) } })
        // 區間測速逐方向登錄，彙整的合併紀錄不再出現
        val guanyin = all.filter { it.kind == CamKind.SECTION && "觀音隧道" in it.address }
        assertEquals(listOf(3, 3), listOf(180, 0).map { h -> guanyin.count { it.heading == h && it.sectionMeters in 2300..2700 } })
        assertEquals(6, guanyin.size)
        assertEquals(setOf(5799, 5854), all.filter { it.kind == CamKind.SECTION && "臺9戊線" in it.address }.map { it.sectionMeters }.toSet())
        // 兼抓超速的多功能路口要當測速點
        assertTrue(all.any { "大學路與中山路路口" in it.address && it.kind == CamKind.RED_SPEED && it.limit == 60 })
        // 北宜公路逐段都有起點、方向與全長
        val beiyi = all.filter { it.kind == CamKind.SECTION && Regex("(坪林|石碇|新店)區台9線").containsMatchIn(it.address) && it.sectionMeters > 0 }
        assertTrue("${beiyi.map { it.address }}", beiyi.size >= 14 && beiyi.all { it.limit == 40 && it.heading != null })
        assertTrue(all.count { it.kind == CamKind.MOBILE } > 150)
        println("SECTION " + all.filter { it.kind == CamKind.SECTION }.joinToString("\n") { "${it.address} ${it.heading} ${it.sectionMeters} ${it.totalMeters}" })
        // 再合併一次不會重複
        assertTrue(SpeedCameras.merge(all, extra).size <= all.size)
    }
}
