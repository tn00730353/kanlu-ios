package kanlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.*

class LoudnessTest {
    private val rate = 32000.0
    private fun tone(hz: Double, peak: Double, n: Int = 32000) = FloatArray(n) { (peak * sin(2 * PI * hz * it / rate)).toFloat() }

    /** 扣掉同頻率的成分後剩下多少（0 到 1） */
    private fun dirt(x: FloatArray, hz: Double): Double {
        val r = 8000 until 24000
        val s = r.sumOf { x[it] * sin(2 * PI * hz * it / rate) } * 2 / 16000
        val c = r.sumOf { x[it] * cos(2 * PI * hz * it / rate) } * 2 / 16000
        val rest = r.sumOf { (x[it] - s * sin(2 * PI * hz * it / rate) - c * cos(2 * PI * hz * it / rate)).pow(2) }
        return sqrt(rest / r.sumOf { x[it].toDouble().pow(2) })
    }

    @Test fun neverClipsAndStaysClean() {
        for (hz in listOf(500.0, 1000.0, 3000.0)) for (peak in listOf(.3, .94, 1.07)) {
            val x = tone(hz, peak)
            Loudness.tame(x, rate, 1f, speech = true)
            assertTrue("$hz $peak ${x.maxOf { abs(it) }}", x.maxOf { abs(it) } <= .8901f)
            assertTrue("$hz $peak ${dirt(x, hz)}", dirt(x, hz) < .02)
        }
    }

    @Test fun suddenPeakIsCaught() {
        val x = tone(1000.0, .2)
        for (i in 9000..9040) x[i] = if (i % 2 == 0) 1.2f else -1.2f
        Loudness.tame(x, rate, 1f, speech = true)
        assertTrue(x.maxOf { abs(it) } <= .8901f)
    }

    @Test fun levelsAndEdges() {
        val loud = tone(1000.0, .9)
        val soft = loud.copyOf()
        Loudness.tame(loud, rate, 1f, speech = false)
        Loudness.tame(soft, rate, .3f, speech = false)
        assertEquals(.3f, soft[12345] / loud[12345], .001f)
        assertEquals(0f, loud.first(), 0f)
        assertEquals(0f, loud.last(), 0f)
        Loudness.tame(FloatArray(0), rate, 1f, true)
        Loudness.tame(FloatArray(5) { 1f }, rate, 1f, true)
    }
}
