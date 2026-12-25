package kanlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 模擬沿正北方等速行駛，逐秒餵入追蹤與播報邏輯。 */
class AlertPlannerTest {
    private val lat = 22.63
    private val lon = 120.30
    private fun cam(north: Double, limit: Int = 50, kind: CamKind = CamKind.FIXED, address: String = "x$north", heading: Int? = 0) =
        SpeedCamera(lat + north / 111_320, lon, limit, address, heading, kind)

    private val QUIET = AlertOptions(beep = 0, saySpeed = false)

    private class Drive(val said: List<String>, val infos: List<CamInfo?>) {
        val text get() = said.joinToString(" / ")
    }

    private fun drive(cams: List<SpeedCamera>, meters: Int, kmh: Int, mode: RideMode = RideMode.CAR, options: AlertOptions = QUIET,
                      road: MobileRoad? = null, planner: AlertPlanner = AlertPlanner(), start: Long = 0): Drive {
        val tracker = SpeedCameras.Tracker()
        val said = ArrayList<String>(); val infos = ArrayList<CamInfo?>()
        var t = 0
        while (t * kmh / 3.6 <= meters) {
            val y = lat + t * kmh / 3.6 / 111_320
            val m = tracker.update(cams, y, lon, 0f, kmh) { it.appliesTo(mode) }
            val r = planner.update(m, tracker.passed, road, y, lon, kmh, mode, options, start + t * 1000L, tracker.beside, tracker.together)
            said += r.cues.map { it.clips.joinToString("+") }; infos += r.info; t++
        }
        return Drive(said, infos)
    }

    @Test fun carHearsEverySelectedDistance() {
        assertEquals("sfx_detect+dist_500+fixed_50 / sfx_detect+dist_300 / sfx_near+dist_100 / sfx_pass+passed", drive(listOf(cam(700.0)), 800, 45).text)
        assertEquals("sfx_detect+dist_1000+fixed_90 / sfx_detect+dist_500 / sfx_detect+dist_300 / sfx_near+dist_100 / sfx_pass+passed",
            drive(listOf(cam(1500.0, 90)), 1600, 85).text)
        val all = drive(listOf(cam(1500.0, 90)), 1600, 85, options = QUIET.copy(stages = AlertOptions.STAGES.toSet()))
        assertEquals(listOf(1000, 800, 500, 300, 200, 100), all.said.mapNotNull { Regex("dist_(\\d+)").find(it)?.groupValues?.get(1)?.toInt() })
        assertEquals("sfx_detect+dist_200+fixed_50 / sfx_pass+passed", drive(listOf(cam(700.0)), 800, 45, options = QUIET.copy(stages = setOf(200))).text)
    }

    /** 提示音加上唸出公尺數約需 1.1 秒，到那時的實際距離要與唸的相符。 */
    @Test fun spokenDistanceIsTrueWhenHeard() {
        for (kmh in listOf(30, 50, 70, 90, 110)) {
            val said = ArrayList<Pair<Int, Double>>(); val tracker = SpeedCameras.Tracker(); val planner = AlertPlanner(); val cams = listOf(cam(1500.0, 110))
            for (t in 0..(1500 / (kmh / 3.6)).toInt()) {
                val y = lat + t * kmh / 3.6 / 111_320; val m = tracker.update(cams, y, lon, 0f, kmh) { true }
                val cues = planner.update(m, tracker.passed, null, y, lon, kmh, RideMode.CAR, QUIET, t * 1000L).cues
                for (c in cues) for (clip in c.clips) if (clip.startsWith("dist_")) said += clip.removePrefix("dist_").toInt() to m!!.meters - kmh / 3.6 * SPEECH_LEAD_SECONDS
            }
            assertTrue("$kmh $said", said.size >= 3)
            for ((spoken, real) in said) assertTrue("$kmh km/h said $spoken at $real", kotlin.math.abs(spoken - real) <= 50)
        }
    }

    /** 定位晚到時，車子已經往前開了一段，要提早講 */
    @Test fun lateFixesAreCompensated() {
        for (lag in listOf(0.0, .5, 1.0)) for (kmh in listOf(50, 90)) for (tech in listOf(false, true)) {
            val at = 1500.0
            val cams = listOf(if (tech) cam(at, 0, CamKind.TECH, "路口（闖紅燈）") else cam(at, 110))
            val tracker = SpeedCameras.Tracker(); val planner = AlertPlanner()
            val v = kmh / 3.6
            var first = 0.0
            for (t in 0..(1400 / v).toInt()) {
                val y = lat + t * v / 111_320
                val cues = planner.update(tracker.update(cams, y, lon, 0f, kmh, null, lag) { true }, tracker.passed, null, y, lon, kmh, RideMode.CAR, QUIET, t * 1000L, lag = lag).cues
                // 真正的距離：定位時的距離再扣掉已經開過的路
                if (cues.isNotEmpty() && first == 0.0) first = at - t * v - v * (lag + SPEECH_LEAD_SECONDS)
            }
            val wanted = if (tech) 180.0 else if (kmh >= 75) 1015.0 else 515.0
            assertTrue("$lag $kmh $tech $first", first in wanted - v - 1..wanted + 1)
        }
    }

    @Test fun detailLevels() {
        assertEquals("sfx_detect+dist_500+moto_50 / sfx_detect+dist_300 / sfx_near+dist_100 / sfx_pass+passed",
            drive(listOf(cam(700.0)), 800, 45, RideMode.MOTO, AlertOptions.defaults(RideMode.MOTO).copy(beep = 0)).text)
        assertTrue(drive(listOf(cam(700.0)), 800, 45, options = QUIET.copy(detail = Detail.FULL)).text.contains("sfx_near+dist_100+fixed_50"))
        assertTrue("unknown limit", drive(listOf(cam(700.0, 0)), 800, 45).text.contains("sfx_detect+dist_300 /"))
        fun passing(n: Int, kind: SpeedCamera = cam(700.0)) = drive(listOf(kind), 800, 45, options = QUIET.copy(pass = n)).said.last()
        assertFalse(passing(0).contains("pass"))
        assertEquals("sfx_pass", passing(1)); assertEquals("passed", passing(2)); assertEquals("sfx_pass+passed", passing(3))
    }

    @Test fun countdownBeeps() {
        val always = drive(listOf(cam(700.0)), 800, 45, options = QUIET.copy(beep = 2)).said
        assertTrue(always.toString(), always.count { it == "sfx_beep" } in 5..8 && always.count { it == "sfx_beep2" } in 4..7)
        assertFalse("not speeding", drive(listOf(cam(700.0)), 800, 45, options = QUIET.copy(beep = 1)).text.contains("beep"))
        assertTrue(drive(listOf(cam(700.0)), 800, 60, options = QUIET.copy(beep = 1)).text.contains("beep"))
    }

    @Test fun customCapAndCurrentSpeed() {
        val d = drive(emptyList(), 1000, 95, options = AlertOptions(cap = 90))
        assertTrue(d.text, "sfx_over+cap+cur+speed_95" in d.said); assertTrue(d.said.size in 2..3)
        assertTrue(drive(emptyList(), 1000, 85, options = AlertOptions(cap = 90)).said.isEmpty())
        assertTrue(drive(listOf(cam(600.0)), 700, 58, options = AlertOptions()).text.contains("over_50+cur+speed_58"))
        assertEquals(1, drive(listOf(cam(600.0)), 700, 58, options = QUIET.copy(overRepeat = 0)).said.count { "over_50" in it })
    }

    @Test fun userPointsAndTrip() {
        val points = listOf(SpeedCamera(22.6, 120.3, 60, UserPoints.NAME, 90, CamKind.MOBILE), SpeedCamera(22.7, 120.4, 0, UserPoints.NAME, null, CamKind.TECH))
        val back = UserPoints.decode(UserPoints.encode(points))
        assertEquals(points.map { listOf(it.lat, it.lon, it.limit, it.heading, it.kind) }, back.map { listOf(it.lat, it.lon, it.limit, it.heading, it.kind) })
        assertTrue(UserPoints.decode("").isEmpty() && UserPoints.decode("broken\tline").isEmpty())
        val trip = Trip()
        for (i in 0..60) trip.add(lat + i * 10.0 / 111_320, lon, 36, i * 1000L)
        assertEquals(600.0, trip.meters, 1.0); assertEquals(36, trip.averageSpeed)
        val before = trip.meters; trip.add(lat, lon, 0, 61_000); assertEquals("GPS drift while parked", before, trip.meters, 0.0)
        assertEquals(90f, SpeedCameras.azimuth(lat, lon, lat, lon + .01), .1f); assertEquals(180f, SpeedCameras.azimuth(lat, lon, lat - .01, lon), .1f)
    }

    @Test fun overspeedRespectsToleranceAndRepeats() {
        val fast = drive(listOf(cam(600.0)), 700, 58)
        assertEquals(fast.text, 1, fast.said.count { it == "sfx_over+over_50" })
        assertTrue(fast.text, fast.said.count { it == "sfx_over" } in 2..4)
        assertTrue(fast.infos.any { it?.over == true })
        assertFalse(drive(listOf(cam(600.0)), 700, 58, options = QUIET.copy(tolerance = 10)).text.contains("over"))
        assertFalse("may be in the fast lane", drive(listOf(cam(600.0, address = "機車道限速40", limit = 50)), 700, 45, RideMode.MOTO).text.contains("over"))
        assertFalse("unknown limit is never judged", drive(listOf(cam(600.0, 0)), 700, 90).text.contains("over"))
    }

    @Test fun duplicateRecordsAreSpokenOnce() {
        val d = drive(listOf(cam(700.0), cam(740.0)), 900, 45)
        assertEquals(d.text, 1, d.said.count { "dist_500" in it }); assertEquals(d.text, 1, d.said.count { "passed" in it })
    }

    @Test fun techIsSaidOnceNearby() {
        val d = drive(listOf(cam(400.0, 0, CamKind.TECH, "路口(車不停讓行人)")), 500, 45)
        assertEquals("sfx_detect+tech_ped", d.text); assertTrue(d.infos.any { it?.distanceText == "請停讓行人" })
    }

    /** 沒超速不講「請減速」；一直超速時整句只講一次，其餘報時速 */
    @Test fun slowDownIsNotRepeated() {
        assertFalse(drive(listOf(cam(1500.0, 90)), 1600, 85).text.contains(Regex("limit_|slow|over")))
        val d = drive(listOf(cam(900.0)), 900, 58, options = QUIET.copy(saySpeed = true, overRepeat = 5))
        assertEquals(1, d.said.count { "over_50" in it })
        assertTrue(d.text, d.said.count { it == "sfx_over+cur+speed_58" } >= 2)
        assertTrue(d.said.count { "limit_50" in it } <= 1)
    }

    /** 一段接一段的區間測速，下一段要從自己的起點重新計算 */
    @Test fun sectionsBackToBack() {
        val a = cam(300.0, 40, CamKind.SECTION, "台9線32.2K至33.3K全長1100公尺"); val b = cam(1380.0, 40, CamKind.SECTION, "台9線33.3K至37.2K全長3900公尺")
        val d = drive(listOf(a, b), 5600, 38)
        assertEquals(2, d.said.count { "section_in" in it })
        assertEquals(1, d.said.count { "section_out" in it })
        assertTrue(d.infos.any { it?.type == AlertPlanner.SECTION_TYPE && "剩 3.5 公里" in it.distanceText })
    }

    /** 同一個路口有好幾項時一次講完，之後不再逐項講 */
    @Test fun sameJunctionIsSaidTogether() {
        val ped = cam(610.0, 0, CamKind.TECH, "路口(車不停讓行人)"); val park = cam(590.0, 0, CamKind.TECH, "路口(違規停車)")
        val d = drive(listOf(cam(600.0, 50, CamKind.RED_SPEED), ped, park, cam(605.0, 0, CamKind.RED)), 800, 45)
        assertTrue(d.text, d.said.first().startsWith("sfx_detect+dist_500+redspeed_50+") && "also_ped" in d.said.first() && "tech_park" in d.said.first())
        assertEquals(d.text, 1, d.said.count { "ped" in it }); assertEquals(d.text, 1, d.said.count { "park" in it })
        assertFalse(d.text, d.said.any { "+red+" in it || it.endsWith("+red") })
        assertEquals(d.text, listOf(500, 300, 100), d.said.mapNotNull { Regex("dist_(\\d+)").find(it)?.groupValues?.get(1)?.toInt() })
        assertTrue(d.infos.any { it != null && "同路口：" in it.hint })
        val mixed = drive(listOf(cam(700.0, 40), cam(705.0, 40, CamKind.MOBILE)), 900, 38)
        assertEquals(mixed.text, 3, mixed.said.count { "dist_" in it }); assertTrue("fixed_40+mobile" in mixed.said.first())
    }

    /** 沒有速限資料的只說有測速照相，不拿別處的速限來猜 */
    @Test fun unknownLimitStaysUnknown() {
        val d = drive(listOf(cam(600.0, 0, CamKind.MOBILE)), 700, 58)
        assertEquals("sfx_detect+dist_500+mobile", d.said.first()); assertFalse(d.text, "over" in d.text || "slow" in d.text)
        assertTrue(d.infos.all { (it?.limit ?: 0) == 0 && (it?.slow ?: 0) == 0 })
    }

    /** 分不出在哪個車道：兩個速限都講，超過快車道速限才算超速 */
    @Test fun bothLanesAreAnnounced() {
        val both = cam(600.0, 50, address = "博愛二路與新庄仔路口(機慢車道速限40)")
        val d = drive(listOf(both), 700, 46, RideMode.MOTO)
        assertEquals("sfx_detect+dist_500+moto_50+slow_40", d.said.first())
        assertTrue(d.text, "over" !in d.text && d.infos.all { it == null || it.limit == 50 && it.slow == 40 && !it.over })
        assertTrue("over_50" in drive(listOf(both), 700, 56, RideMode.MOTO).text)
        assertTrue("slow" !in drive(listOf(both), 700, 46).text)
        // 公告沒寫慢車道就不提：不是每條路都有
        val one = drive(listOf(cam(600.0, 50)), 700, 46, RideMode.MOTO)
        assertEquals("sfx_detect+dist_500+moto_50", one.said.first()); assertTrue(one.infos.all { (it?.slow ?: 0) == 0 })
        // 桿子設在慢車道：不能拿 40 當快車道速限
        val slow = cam(600.0, 40, address = "民族一路與裕誠路口（機車道）")
        val s = drive(listOf(slow), 700, 56, RideMode.MOTO)
        assertEquals("sfx_detect+dist_500+moto+slow_40", s.said.first())
        assertTrue(s.text, "over" !in s.text && s.infos.any { it?.limit == 0 && it.slow == 40 })
        assertEquals("快車道 60・慢車道 40", CamInfo.limitText(60, 40))
    }

    @Test fun roadLimitNeedsAgreement() {
        fun at(limit: Int, address: String) = cam(250.0, limit, address = address)
        fun of(mapped: Int, vararg cams: SpeedCamera) =
            SpeedCameras.roadLimit(cams.toList(), RoadState("博愛一路", "", "", emptyList(), true, MotoRule.UNKNOWN, false, 0, "", limit = mapped), lat, lon)
        assertEquals("too far from the pole", 0, SpeedCameras.roadLimit(listOf(cam(900.0, 50, address = "三民區博愛一路")), RoadState("博愛一路", "", "", emptyList(), true, MotoRule.UNKNOWN, false, 0, ""), lat, lon))
        assertEquals(50, of(0, at(50, "高雄市三民區博愛一路與察哈爾街口"))); assertEquals(60, of(60)); assertEquals(0, of(0))
        assertEquals("conflict", 0, of(60, at(50, "高雄市三民區博愛一路100號"))); assertEquals(0, of(0, at(50, "三民區博愛一路"), at(60, "博愛一路")))
        assertEquals("cross street only", 0, of(0, at(40, "高雄市三民區察哈爾街與博愛一路口")))
    }

    /** 輕軌沿線一個路口接一個路口，不必每個都講 */
    @Test fun lrtCrossingsAreNotRepeated() {
        fun lrt(n: Double) = SpeedCamera(cam(n).lat, cam(n).lon, 0, "輕軌路口$n", 0, CamKind.TECH, "kh-lrt")
        val row = (1..8).map { lrt(it * 200.0) }
        val d = drive(row + cam(900.0, 0, CamKind.TECH, "路口(車不停讓行人)"), 1700, 45)
        assertEquals(1, d.said.count { "tech_lrt" in it })
        assertEquals(1, d.said.count { "tech_ped" in it })
        // 隔幾分鐘後再遇到，仍會提醒
        val far = drive(listOf(lrt(300.0), lrt(3500.0)), 3700, 45)
        assertEquals(2, far.said.count { "tech_lrt" in it })
    }

    /** 測速優先佔畫面，但途中先經過的科技執法也要播報，而且只報一次 */
    @Test fun techBeforeCameraIsStillSaid() {
        val d = drive(listOf(cam(450.0, 0, CamKind.TECH, "路口(車不停讓行人)"), cam(600.0)), 800, 45)
        assertEquals(d.text, 1, d.said.count { "tech_ped" in it })
        assertTrue(d.text, d.said.any { "dist_500+fixed_50" in it } && d.said.any { "dist_100" in it } && "sfx_pass+passed" in d.said)
        // 同一路口兩種取締一次講完
        val two = drive(listOf(cam(400.0, 0, CamKind.TECH, "路口(車不停讓行人)"), cam(410.0, 0, CamKind.TECH, "路口(違規停車)")), 500, 45)
        assertEquals("sfx_detect+tech_ped+tech_park", two.text)
    }

    @Test fun lateSectionReportIsSkipped() {
        val d = drive(listOf(cam(300.0, 60, CamKind.SECTION, "台3線10K至14K"), cam(1650.0, 60)), 4500, 55)
        // 剩 3 公里的位置被固定式佔住，過頭後不能再說剩 3 公里
        assertFalse(d.text, "left_3" in d.text); assertTrue(d.text, "left_2" in d.text)
    }

    @Test fun sectionAverage() {
        val section = cam(300.0, 60, CamKind.SECTION, "台3線10K至12K")
        val d = drive(listOf(section), 2500, 70)
        assertTrue(d.text, "sfx_pass+section_in+total_20" in d.said); assertTrue(d.text, "sfx_over+avg_over" in d.said)
        assertEquals("sfx_pass+section_out", d.said.last()); assertTrue(d.text, d.said.any { Regex("sfx_near\\+left_1\\+avg\\+speed_(69|7[01])").matches(it) })
        assertTrue(d.infos.any { it != null && Regex("之後均速壓在 [45]\\d 以下").matches(it.hint) })
        val inside = d.infos.filter { it?.type == AlertPlanner.SECTION_TYPE && it.avgSpeed > 0 }
        assertTrue(inside.size > 50); assertTrue(inside.all { it!!.avgSpeed in 68..72 }); assertNull(d.infos.last())
        assertFalse(drive(listOf(section), 2500, 55).text.contains("over"))
    }

    @Test fun mobileRoadSpokenOnceAndNotKeptOnScreen() {
        val road = MobileRoad("高雄市三民區", "民族一路", 0, null, emptyList()); val p = AlertPlanner()
        val d = drive(emptyList(), 1500, 50, road = road, planner = p)
        assertEquals("sfx_detect+mobile_road", d.text); assertNull(d.infos.last()); assertEquals(road, p.currentRoad)
        assertEquals("sfx_detect+mobile_road_50", drive(emptyList(), 500, 40, road = MobileRoad("a", "b", 50, null, emptyList())).text)
        assertTrue(drive(emptyList(), 500, 60, road = MobileRoad("a", "b", 50, null, emptyList())).text.contains("over_50"))
    }
}
