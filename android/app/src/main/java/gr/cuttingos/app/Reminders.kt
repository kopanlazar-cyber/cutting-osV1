package gr.cuttingos.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Ειδοποιήσεις με κλειστή εφαρμογή. Η σελίδα δίνει ώρες και τι έχει γραφτεί, το ρολόι του Android κάνει τα υπόλοιπα. */
object Reminders {
    val IDS = listOf("sleep", "walk", "eve", "test")
    private const val CHANNEL = "reminders"
    const val FIRE = "gr.cuttingos.app.FIRE"
    const val SNOOZE = "gr.cuttingos.app.SNOOZE"

    private fun prefs(c: Context) = c.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    private fun state(c: Context) = runCatching { JSONObject(prefs(c).getString("state", null) ?: "{}") }.getOrDefault(JSONObject())

    /** Κρατά ό,τι έστειλε η σελίδα, και σβήνει όποια ειδοποίηση δεν χρειάζεται πια. */
    fun update(c: Context, m: JSONObject) {
        val was = state(c).optJSONObject("at")?.toString()
        prefs(c).edit().putString("state", m.toString()).apply()
        if (m.optJSONObject("at")?.toString() != was) schedule(c)
        val today = LocalDate.now()
        val k = known(m)
        for (id in listOf("sleep", "walk", "eve")) {
            if (at(m, id) == null) { alarms(c).cancel(fire(c, id, true)) }
            if (at(m, id) == null || compose(id, k, today, null) == null) NotificationManagerCompat.from(c).cancel(IDS.indexOf(id))
        }
    }

    private fun at(m: JSONObject, id: String): LocalTime? = m.optJSONObject("at")?.optString(id)?.takeIf { it.isNotEmpty() }?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

    private fun known(m: JSONObject) = Known(
        runCatching { LocalDate.parse(m.optString("date")) }.getOrDefault(LocalDate.MIN),
        m.optBoolean("sleep"), m.optBoolean("food"), m.optBoolean("steps"),
        if (m.isNull("count")) null else m.optInt("count"), m.optInt("goal", 8000), m.optBoolean("auto")
    )

    fun schedule(c: Context) {
        val m = state(c)
        for (id in listOf("sleep", "walk", "eve")) {
            val t = at(m, id)
            if (t == null) alarms(c).cancel(fire(c, id, false)) else set(c, nextAt(t, LocalDateTime.now()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), fire(c, id, false))
        }
    }

    fun later(c: Context, id: String, ms: Long) = set(c, System.currentTimeMillis() + ms, fire(c, id, true))

    private fun alarms(c: Context) = c.getSystemService(AlarmManager::class.java)

    @SuppressLint("MissingPermission")
    private fun set(c: Context, ms: Long, p: PendingIntent) {
        val am = alarms(c)
        // Χωρίς άδεια ακρίβειας έρχεται πάλι, αλλά το Android μπορεί να την καθυστερήσει
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, p)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, p)
    }

    /** once = μία φορά (αναβολή ή δοκιμή), χωρίς να πειράζει την καθημερινή */
    private fun fire(c: Context, id: String, once: Boolean) = PendingIntent.getBroadcast(
        c, IDS.indexOf(id) + (if (once) 10 else 0), Intent(c, ReminderReceiver::class.java).setAction(FIRE).putExtra("id", id).putExtra("once", once),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun allowed(c: Context): Boolean {
        val ch = c.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)
        return NotificationManagerCompat.from(c).areNotificationsEnabled() && (ch == null || ch.importance != NotificationManager.IMPORTANCE_NONE)
    }

    suspend fun fired(c: Context, id: String, once: Boolean) {
        val m = state(c)
        if (id != "test") {
            val t = at(m, id) ?: return
            // Αν το κινητό ήταν κλειστό και ήρθε πολύ αργά, δεν έχει πια νόημα
            val late = java.time.Duration.between(t, LocalTime.now()).toMinutes()
            if (!once && late !in -1..180) return
            if (once && late < 0) return   // αναβολή που πέρασε τα μεσάνυχτα: η μέρα άλλαξε
        }
        val k = known(m)
        val steps = if (id == "walk") withTimeoutOrNull(7000) { stepsNow(c) } else null
        show(c, id, compose(id, k, LocalDate.now(), steps) ?: return)
    }

    /** Τα βήματα αυτής της στιγμής. Το Health Connect συνήθως δεν απαντά στο παρασκήνιο, και τότε δεν λέμε νούμερο. */
    private suspend fun stepsNow(c: Context): Int? = runCatching {
        val r = Health(c).read(1)
        val n = r.getJSONObject("days").optJSONObject(LocalDate.now().toString())?.optInt("steps", -1)?.takeIf { it >= 0 }
        val src = r.getJSONArray("src")
        val fromHC = (0 until src.length()).any { src.getString(it) != Health.PHONE }
        if (r.getBoolean("steps") && !fromHC) null else n
    }.getOrNull()

    @SuppressLint("MissingPermission")
    private fun show(c: Context, id: String, n: Note) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Υπενθυμίσεις", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Ύπνος, βήματα και διατροφή" }
        )
        val i = IDS.indexOf(id)
        val open = PendingIntent.getActivity(
            c, i, Intent(c, MainActivity::class.java).setAction("open.$id").putExtra("go", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_note).setColor(0xFF10B981.toInt())
            .setContentTitle(n.title).setContentText(n.text).setStyle(NotificationCompat.BigTextStyle().bigText(n.text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER).setContentIntent(open).setAutoCancel(true)
        if (id != "test") b.addAction(
            0, "Σε μία ώρα", PendingIntent.getBroadcast(
                c, 20 + i, Intent(c, ReminderReceiver::class.java).setAction(SNOOZE).putExtra("id", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        )
        NotificationManagerCompat.from(c).notify(i, b.build())
    }

    fun dismiss(c: Context, id: String) = NotificationManagerCompat.from(c).cancel(IDS.indexOf(id))
}

/** Ξυπνά στην ώρα κάθε υπενθύμισης, μετά από επανεκκίνηση, αλλαγή ώρας ή νέα έκδοση. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val app = c.applicationContext
        val id = i.getStringExtra("id")?.takeIf { it in Reminders.IDS }
        when (i.action) {
            Reminders.SNOOZE -> if (id != null) { Reminders.dismiss(app, id); Reminders.later(app, id, 3_600_000) }
            Reminders.FIRE -> if (id != null) {
                val once = i.getBooleanExtra("once", false)
                if (!once) Reminders.schedule(app)   // πρώτα η αυριανή, ώστε ένα λάθος να μη σπάσει την αλυσίδα
                val done = goAsync()
                CoroutineScope(Dispatchers.Default).launch { try { runCatching { Reminders.fired(app, id, once) } } finally { done.finish() } }
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> Reminders.schedule(app)
        }
    }
}
