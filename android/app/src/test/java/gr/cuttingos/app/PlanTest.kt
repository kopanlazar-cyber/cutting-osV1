package gr.cuttingos.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class PlanTest {
    private val d = LocalDate.of(2026, 12, 30)
    private fun k(date: LocalDate = d, sleep: Boolean = false, food: Boolean = false, steps: Boolean = false, count: Int? = null, auto: Boolean = false) = Known(date, sleep, food, steps, count, 8000, auto)

    @Test fun next() {
        assertEquals(LocalDateTime.of(2026, 12, 30, 20, 0), nextAt(LocalTime.of(20, 0), LocalDateTime.of(2026, 12, 30, 19, 59)))
        assertEquals(LocalDateTime.of(2026, 12, 31, 20, 0), nextAt(LocalTime.of(20, 0), LocalDateTime.of(2026, 12, 30, 20, 0)))
    }

    @Test fun sleep() {
        assertNull(compose("sleep", k(sleep = true), d, null))
        assertEquals("Καλημέρα! Πόσο κοιμήθηκες;", compose("sleep", k(d.minusDays(1), sleep = true), d, null)!!.title)
    }

    @Test fun walk() {
        assertEquals("Σου λείπουν 3.200 βήματα", compose("walk", k(count = 1000), d, 4800)!!.title)
        assertEquals("Έχεις 4.800 από 8.000. Περίπου 35 λεπτά περπάτημα.", compose("walk", k(), d, 4800)!!.text)
        assertNull(compose("walk", k(), d, 8000))
        assertNull(compose("walk", k(count = 9000), d, null))
        assertEquals("Πώς πάνε τα βήματα;", compose("walk", k(d.minusDays(1), count = 9000), d, null)!!.title)
    }

    @Test fun evening() {
        assertEquals("Συμπλήρωσε διατροφή και βήματα", compose("eve", k(d.minusDays(1), food = true, steps = true), d, null)!!.title)
        assertEquals("Τι έφαγες σήμερα;", compose("eve", k(auto = true), d, null)!!.title)
        assertEquals("Συμπλήρωσε τα βήματά σου", compose("eve", k(food = true), d, null)!!.title)
        assertNull(compose("eve", k(food = true, auto = true), d, null))
    }
}
