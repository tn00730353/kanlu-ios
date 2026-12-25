package kanlu

import org.junit.Assert.*
import org.junit.Test

class HookTurnTest {
    private fun place(vararg lanes: Lane, unsure: Boolean = false) =
        RoadState("中山路", "", "", lanes.toList(), true, MotoRule.UNKNOWN, false, 300, "", unsure = unsure)

    @Test fun judge() {
        val none = HookTurnWatcher.Companion.Crossing()
        val open = Lane()
        val banned = Lane(motoBanned = true)
        assertEquals(HookTurn.REQUIRED, HookTurnWatcher.judge(place(banned, open), none))
        assertEquals("only the inner lane counts", HookTurn.NONE, HookTurnWatcher.judge(place(open, banned), none))
        assertEquals("no guess from the lane count", HookTurn.NONE, HookTurnWatcher.judge(place(open, open, open), none))
        assertEquals(HookTurn.MAYBE, HookTurnWatcher.judge(null, HookTurnWatcher.Companion.Crossing(box = true)))
        assertEquals(HookTurn.NONE, HookTurnWatcher.judge(place(open), none))
        assertEquals(HookTurn.NONE, HookTurnWatcher.judge(place(banned, open, unsure = true), none))
        val local = HookTurnWatcher.Companion.Crossing(wideRule = true)
        assertEquals("published rule", HookTurn.REQUIRED, HookTurnWatcher.judge(place(open, open, open), local))
        assertEquals(HookTurn.NONE, HookTurnWatcher.judge(place(open, open), local))
        assertEquals("scooter lane is not counted", HookTurn.NONE, HookTurnWatcher.judge(place(open, open, Lane(motoOnly = true)), local))
        assertEquals("turning bays are not counted", HookTurn.NONE, HookTurnWatcher.judge(place(Lane("left"), Lane("through"), Lane("through;right")), local))
        assertEquals("published exception", HookTurn.NONE, HookTurnWatcher.judge(place(open, open, open), HookTurnWatcher.Companion.Crossing(box = true, direct = true, wideRule = true)))
        assertEquals("named crossing on a two-lane road", HookTurn.REQUIRED, HookTurnWatcher.judge(place(open, open), HookTurnWatcher.Companion.Crossing(twoStage = true)))
    }

    @Test fun oncePerCrossing() {
        val w = HookTurnWatcher()
        val left = Maneuver("LEFT", 500.0, "中正路")
        assertFalse(w.update(left, 500.0, true) { HookTurn.REQUIRED })
        assertEquals(HookTurn.NONE, w.shown)
        assertTrue(w.update(left, 290.0, true) { HookTurn.REQUIRED })
        assertFalse(w.update(left, 200.0, true) { HookTurn.REQUIRED })
        assertFalse(w.update(left, 10.0, true) { HookTurn.NONE })
        assertEquals("kept while entering the crossing", HookTurn.REQUIRED, w.shown)
        assertFalse(w.update(left, -60.0, true) { HookTurn.REQUIRED })
        assertEquals(HookTurn.NONE, w.shown)
        assertTrue("next crossing", w.update(Maneuver("LEFT", 100.0, "民生路"), 100.0, true) { HookTurn.MAYBE })
        assertFalse("right turn", w.update(Maneuver("RIGHT", 100.0, "民生路"), 100.0, true) { HookTurn.REQUIRED })
        assertFalse("bear left", w.update(Maneuver("SLIGHT_LEFT", 100.0, "民生路"), 100.0, true) { HookTurn.REQUIRED })
        assertFalse("car mode", w.update(left, 100.0, false) { HookTurn.REQUIRED })
        assertEquals(HookTurn.NONE, w.shown)
    }

    @Test fun waitingBoxAhead() {
        val lat = 22.63
        val lon = 120.30
        val at = doubleArrayOf(lat + 200 / 111_320.0, lon)
        val tile = { _: Double, _: Double -> Tile(emptyList(), boxes = listOf(at)) }
        assertTrue(HookTurnWatcher.crossing(tile, lat, lon, 0f, 200.0, null).box)
        assertFalse("behind", HookTurnWatcher.crossing(tile, lat, lon, 180f, 200.0, null).box)
        assertFalse("another crossing", HookTurnWatcher.crossing(tile, lat, lon, 0f, 90.0, null).box)
        fun route(meters: Double) = RoutePath(doubleArrayOf(lat), doubleArrayOf(lon), meters, lat + meters / 111_320, lon)
        assertTrue(HookTurnWatcher.crossing(tile, lat, lon, null, 200.0, route(190.0)).box)
        assertFalse(HookTurnWatcher.crossing(tile, lat, lon, null, 200.0, route(100.0)).box)
        val named = { _: Double, _: Double -> Tile(emptyList(), direct = listOf(at + 20.0), twoStage = listOf(at + 180.0)) }
        HookTurnWatcher.crossing(named, lat, lon, 0f, 200.0, route(200.0)).let { assertTrue(it.direct); assertFalse("other side", it.twoStage) }
        HookTurnWatcher.crossing(named, lat, lon, 170f, 200.0, route(200.0)).let { assertFalse(it.direct); assertTrue(it.twoStage) }
        assertFalse("direction unknown", HookTurnWatcher.crossing(named, lat, lon, null, 200.0, route(200.0)).direct)
    }
}
