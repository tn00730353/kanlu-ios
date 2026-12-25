package kanlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.math.cos

/** 用內建圖資模擬一段路，確認定位、圖資、播報接在一起是通的 */
class EngineTest {
    private val said = ArrayList<List<String>>()
    private val speech = object : Speech {
        override fun play(cue: Cue, test: Boolean) { said += cue.clips }
        override fun stop() = Unit
    }
    private var now = 1_000_000L

    @Before fun clean() {
        Store.clear(emptySet())
        Files.folder = kotlin.io.path.createTempDirectory("kanlu").toFile()
        Files.assets = "../iosApp/Assets"
    }

    /** 沿 [heading] 開向 [cam]，從 [from] 公尺外開始 */
    private fun drive(e: Engine, cam: SpeedCamera, heading: Double, from: Int, kmh: Int) {
        val step = kmh / 3.6
        var left = from.toDouble()
        while (left > -120) {
            val r = heading * Math.PI / 180
            e.onFix(Fix(cam.lat - left * cos(r) / 111_320, cam.lon - left * Math.sin(r) / (111_320 * cos(cam.lat * Math.PI / 180)), 5.0, step, heading, 0.0))
            left -= step
            now += 1000
        }
    }

    @Test fun drivesPastEveryKaohsiungCamera() {
        val data = MapData().apply { refresh() }
        assertTrue("${data.cameras.size}", data.cameras.size > 3700)
        assertTrue(data.roadCount > 300_000)
        val cams = data.cameras.filter { it.kind == CamKind.FIXED && it.limit > 0 && it.heading != null && "高雄" in it.address && it.appliesTo(RideMode.CAR) }.take(60)
        assertTrue("${cams.size}", cams.size > 20)
        var heard = 0
        var passed = 0
        for (c in cams) {
            said.clear()
            val e = Engine(data, speech) { now }
            e.start()
            drive(e, c, c.heading!!.toDouble(), 520, 60)
            if (said.any { it.any { s -> s.startsWith("fixed") || s.startsWith("redspeed") || s.startsWith("section") } }) heard++
            if (said.any { "passed" in it }) passed++
            now += 600_000
        }
        println("HEARD $heard/${cams.size} PASSED $passed")
        assertTrue("$heard/${cams.size}", heard == cams.size)
        val missing = said.flatten().distinct().mapNotNull { Sounds.file(it, Options.speaker, Options::tone) }.filter { !File("../iosApp/Assets/$it").isFile }
        assertEquals(emptyList<String>(), missing)
    }

    @Test fun neverGuesses() {
        val data = MapData().apply { refresh() }
        val e = Engine(data, speech) { now }
        e.start()
        // 海上：沒有路、沒有測速點
        repeat(20) { e.onFix(Fix(22.40, 120.10 + it * .0002, 5.0, 15.0, 90.0, 0.0)); now += 1000 }
        assertEquals(0, e.shownLimit)
        assertEquals(null, e.info)
        // 讀不到車速就不顯示
        e.onFix(Fix(22.40, 120.12, 5.0, null, 90.0, 0.0))
        assertEquals(null, e.speed)
        now += 11_000
        e.tick()
        assertEquals("GPS 定位中", e.status)
        assertTrue(said.any { "gps_lost" in it })
        now += Engine.STILL_MS
        assertTrue(e.tick())
    }

    /** 內建換成舊的一份，確認線上更新後會換新，重開後仍是新的 */
    @Test fun updatesFromOlderBundle() {
        val old = kotlin.io.path.createTempDirectory("old").toFile()
        File("../iosApp/Assets").listFiles()!!.filter { it.isFile }.forEach { it.copyTo(File(old, it.name)) }
        for ((f, k) in listOf("addons.json" to "generatedAt", "cameras_meta.json" to "generatedAt")) File(old, f).apply { writeText(readText().replaceFirst(Regex("\"$k\"\\s*:\\s*\\d+"), "\"$k\": 1700000000000")) }
        File(old, "limits.bin").writeBytes(File(old, "marks.bin").readBytes())
        Files.assets = old.path
        val d = MapData().apply { refresh(true) }
        println("UPDATE ${d.result} ${d.cameras.size}")
        assertTrue(d.result, d.result.startsWith("已更新"))
        assertTrue(d.addonsDate > 1_790_000_000_000 && d.camerasDate > 1_790_000_000_000)
        val again = MapData().apply { refresh(true) }
        assertEquals("已是最新", again.result)
        assertEquals(d.addonsDate, again.addonsDate)
        assertEquals(d.cameras.size, again.cameras.size)
        // 下載的檔案壞掉時退回內建的
        Files.folder.listFiles()!!.forEach { it.writeBytes(ByteArray(10)) }
        Store.clear(emptySet())
        assertTrue(MapData().apply { refresh() }.cameras.size > 3000)
    }

    @Test fun settingsPerMode() {
        assertEquals(setOf(1000, 500, 300, 100), Options.alerts.stages)
        Options.moto = true
        assertEquals(Detail.BRIEF, Options.alerts.detail)
        Options.toggleStage(300)
        assertEquals(setOf(500, 100), Options.alerts.stages)
        Options.toggleStage(500); Options.toggleStage(100)
        assertEquals("至少留一個", 1, Options.alerts.stages.size)
        Options.moto = false
        assertEquals(4, Options.alerts.stages.size)
    }
}
