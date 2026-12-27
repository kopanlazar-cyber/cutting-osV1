package gr.cuttingos.app

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Ένα κομμάτι ύπνου: stage "sleep", "deep", "rem" ή "awake". */
data class Part(val from: Instant, val to: Instant, val stage: String)
data class Session(val source: String, val from: Instant, val to: Instant, val parts: List<Part>)
data class Night(val minutes: Long, val deep: Long?, val rem: Long?, val source: String)

private fun union(spans: List<Pair<Instant, Instant>>): Long {
    var total = 0L
    var end: Instant? = null
    for ((a, b) in spans.filter { it.second > it.first }.sortedBy { it.first }) {
        val start = if (end != null && end > a) end else a
        if (b > start) { total += Duration.between(start, b).toMillis(); end = b }
    }
    return total
}

/**
 * Ύπνος ανά ημέρα, στην ημέρα που ξύπνησες. Αν γράφουν δύο εφαρμογές την ίδια νύχτα κρατάει
 * μόνο τη μία (όποια έχει τον περισσότερο ύπνο), ώστε να μη μετρηθεί διπλά. Ο χρόνος ξύπνιος δεν μετράει.
 */
fun nights(all: List<Session>, zone: ZoneId): Map<LocalDate, Night> =
    all.groupBy { it.to.atZone(zone).toLocalDate() }.mapValues { (_, day) ->
        day.groupBy { it.source }.map { (src, ss) ->
            val parts = ss.flatMap { it.parts }
            fun time(stage: String) = union(parts.filter { it.stage == stage }.map { it.from to it.to })
            // union(ύπνος ∪ ξύπνιος) − ξύπνιος: σωστό και όταν οι εγγραφές επικαλύπτονται
            val awake = parts.filter { it.stage == "awake" }.map { it.from to it.to }
            val asleep = union(ss.map { it.from to it.to } + awake) - union(awake)
            val staged = parts.any { it.stage == "deep" || it.stage == "rem" }
            Night(asleep / 60000, if (staged) time("deep") / 60000 else null, if (staged) time("rem") / 60000 else null, src)
        }.maxBy { it.minutes }
    }
