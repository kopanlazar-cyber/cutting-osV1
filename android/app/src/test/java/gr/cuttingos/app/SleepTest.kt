package gr.cuttingos.app

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class SleepTest {
    private val z = ZoneId.of("Europe/Athens")
    private val day = LocalDate.of(2026, 12, 27)
    private fun t(d: Int, h: Int, m: Int): Instant = LocalDate.of(2026, 12, d).atTime(h, m).atZone(z).toInstant()

    @Test fun awakeIsNotSleep() {
        val s = Session("a", t(27, 1, 0), t(27, 8, 0), listOf(
            Part(t(27, 1, 0), t(27, 3, 0), "deep"), Part(t(27, 3, 0), t(27, 3, 23), "awake"),
            Part(t(27, 3, 23), t(27, 4, 23), "rem"), Part(t(27, 4, 23), t(27, 8, 0), "sleep")))
        assertEquals(Night(397, 120, 60, "a"), nights(listOf(s), z)[day])
    }

    @Test fun belongsToWakingDay() {
        val r = nights(listOf(Session("a", t(26, 23, 0), t(27, 7, 0), emptyList())), z)
        assertEquals(setOf(day), r.keys); assertEquals(Night(480, null, null, "a"), r[day])
    }

    @Test fun twoAppsAreNotAdded() {
        val r = nights(listOf(Session("a", t(27, 0, 0), t(27, 7, 0), emptyList()), Session("b", t(27, 0, 0), t(27, 6, 0), emptyList())), z)
        assertEquals(420L, r[day]!!.minutes)
    }

    @Test fun overlapCountsOnceAndNapAdds() {
        val r = nights(listOf(Session("a", t(27, 0, 0), t(27, 6, 0), emptyList()), Session("a", t(27, 5, 0), t(27, 7, 0), emptyList()),
            Session("a", t(27, 15, 0), t(27, 15, 30), emptyList())), z)
        assertEquals(450L, r[day]!!.minutes)
    }
}
