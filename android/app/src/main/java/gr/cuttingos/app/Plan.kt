package gr.cuttingos.app

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Τι ξέρει η σελίδα για μία μέρα. Αν η μέρα δεν είναι η σημερινή, δεν έχει γραφτεί τίποτα ακόμη. */
data class Known(val date: LocalDate, val sleep: Boolean, val food: Boolean, val steps: Boolean, val count: Int?, val goal: Int, val auto: Boolean)

data class Note(val title: String, val text: String)

/** Η επόμενη φορά που είναι αυτή η ώρα, πάντα μετά το [now]. */
fun nextAt(at: LocalTime, now: LocalDateTime): LocalDateTime =
    now.toLocalDate().atTime(at).let { if (it > now) it else it.plusDays(1) }

/** Τι θα γράφει η ειδοποίηση, ή null όταν δεν χρειάζεται. [steps] = τα σημερινά βήματα, null όταν δεν είναι σίγουρα. */
fun compose(id: String, k: Known, today: LocalDate, steps: Int?): Note? {
    val fresh = k.date == today
    return when (id) {
        "sleep" -> if (fresh && k.sleep) null else Note("Καλημέρα! Πόσο κοιμήθηκες;", "Γράψε τον ύπνο σου όσο τον θυμάσαι.")
        "walk" -> {
            val typed = if (fresh) k.count else null
            val best = maxOf(steps ?: 0, typed ?: 0)
            when {
                best >= k.goal -> null
                steps == null && typed == null -> Note("Πώς πάνε τα βήματα;", "Ο στόχος σου είναι ${num(k.goal)}. Προλαβαίνεις ακόμη έναν περίπατο.")
                steps == null -> Note("Πώς πάνε τα βήματα;", "Την τελευταία φορά ήταν ${num(best)}, με στόχο ${num(k.goal)}.")
                else -> Note("Σου λείπουν ${num(k.goal - best)} βήματα", "Έχεις ${num(best)} από ${num(k.goal)}. ${walk(k.goal - best)}")
            }
        }
        "eve" -> {
            val food = !(fresh && k.food)
            val st = !k.auto && !(fresh && k.steps)
            when {
                food && st -> Note("Συμπλήρωσε διατροφή και βήματα", "Λίγα δευτερόλεπτα και η μέρα έκλεισε.")
                food -> Note("Τι έφαγες σήμερα;", "Γράψε τα γεύματά σου με μία πρόταση.")
                st -> Note("Συμπλήρωσε τα βήματά σου", "Βάλε το τελικό νούμερο της ημέρας.")
                else -> null
            }
        }
        "test" -> Note("Οι ειδοποιήσεις δουλεύουν", "Έτσι θα έρχονται, και με κλειστή την εφαρμογή.")
        else -> null
    }
}

/** Περίπου 100 βήματα το λεπτό σε κανονικό περπάτημα */
private fun walk(left: Int): String {
    val m = ((left + 499) / 500) * 5
    return if (m <= 90) "Περίπου $m λεπτά περπάτημα." else "Ακόμη και ένας μικρός περίπατος μετράει."
}

private fun num(n: Int) = n.toString().reversed().chunked(3).joinToString(".").reversed()
