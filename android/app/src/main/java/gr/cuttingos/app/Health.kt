package gr.cuttingos.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.fitness.FitnessLocal
import com.google.android.gms.fitness.LocalRecordingClient
import com.google.android.gms.fitness.data.LocalDataType
import com.google.android.gms.fitness.data.LocalField
import com.google.android.gms.fitness.request.LocalDataReadRequest
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Διαβάζει βήματα και ύπνο. Δεν γράφει και δεν στέλνει τίποτα. */
class Health(private val ctx: Context) {
    companion object {
        val STEPS = HealthPermission.getReadPermission(StepsRecord::class)
        val SLEEP = HealthPermission.getReadPermission(SleepSessionRecord::class)
        const val PHONE = "αισθητήρας κινητού"
        const val PROVIDER = "com.google.android.apps.healthdata"
    }

    fun status(): String = when (HealthConnectClient.getSdkStatus(ctx)) {
        HealthConnectClient.SDK_AVAILABLE -> "ok"
        // Κάτω από Android 14 είναι ξεχωριστή εφαρμογή, και θέλει τουλάχιστον Android 9
        else -> if (Build.VERSION.SDK_INT in 28..33) "install" else "none"
    }

    private val hc by lazy { HealthConnectClient.getOrCreate(ctx) }

    suspend fun read(days: Int): JSONObject {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val first = today.minusDays(days - 1L)
        val out = sortedMapOf<LocalDate, JSONObject>()
        fun at(d: LocalDate) = out.getOrPut(d) { JSONObject() }
        val src = sortedSetOf<String>()
        val status = status()
        var steps = false
        var sleep = false

        if (status == "ok") {
            val ok = runCatching { hc.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())
            steps = STEPS in ok
            sleep = SLEEP in ok
            // Αν αποτύχει το ένα, το άλλο περνάει κανονικά
            if (steps) runCatching {
                hc.aggregateGroupByPeriod(
                    AggregateGroupByPeriodRequest(
                        setOf(StepsRecord.COUNT_TOTAL),
                        TimeRangeFilter.between(first.atStartOfDay(), today.plusDays(1).atStartOfDay()),
                        Period.ofDays(1)
                    )
                ).forEach { b ->
                    val n = b.result[StepsRecord.COUNT_TOTAL] ?: 0L
                    if (n > 0) { at(b.startTime.toLocalDate()).put("steps", n); src += b.result.dataOrigins.map { it.packageName } }
                }
            }
            if (sleep) runCatching {
                val found = mutableListOf<Session>()
                var page: String? = null
                do {
                    val r = hc.readRecords(
                        ReadRecordsRequest(
                            SleepSessionRecord::class,
                            TimeRangeFilter.between(first.minusDays(1).atStartOfDay(zone).toInstant(), today.plusDays(1).atStartOfDay(zone).toInstant()),
                            pageToken = page
                        )
                    )
                    found += r.records.map(::session)
                    page = r.pageToken
                } while (!page.isNullOrEmpty())
                nights(found, zone).filterKeys { it >= first && it <= today }.forEach { (d, n) ->
                    at(d).put("sleepMin", n.minutes).apply { if (n.deep != null) put("deepMin", n.deep); if (n.rem != null) put("remMin", n.rem) }
                    src += n.source
                }
            }
        }

        // Βήματα από τον αισθητήρα του κινητού, για όποιον δεν έχει ρολόι
        val phone = phoneOK()
        if (phone) runCatching {
            phoneSteps(first, zone).forEach { (d, n) ->
                val o = at(d)
                if (n > o.optLong("steps")) { o.put("steps", n); src += "phone" }
            }
        }

        val dj = JSONObject()
        out.forEach { (d, o) -> dj.put(d.toString(), o) }
        return JSONObject().put("t", "data").put("hc", status).put("steps", steps).put("sleep", sleep).put("phone", phone)
            .put("days", dj).put("src", JSONArray(src.map(::label)))
    }

    private fun session(r: SleepSessionRecord) = Session(
        r.metadata.dataOrigin.packageName, r.startTime, r.endTime,
        r.stages.map {
            Part(it.startTime, it.endTime, when (it.stage) {
                SleepSessionRecord.STAGE_TYPE_DEEP -> "deep"
                SleepSessionRecord.STAGE_TYPE_REM -> "rem"
                SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED, SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> "awake"
                else -> "sleep"
            })
        }
    )

    private fun label(pkg: String): String = when (pkg) {
        "phone", "android" -> PHONE
        "nl.appyhapps.healthsync" -> "Health Sync"
        "com.huawei.health" -> "Huawei Health"
        else -> runCatching { ctx.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } }.getOrDefault(pkg)
    }

    private fun phoneOK(): Boolean {
        val granted = Build.VERSION.SDK_INT < 29 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
        return granted && GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(ctx, LocalRecordingClient.LOCAL_RECORDING_CLIENT_MIN_VERSION_CODE) == ConnectionResult.SUCCESS
    }

    private suspend fun phoneSteps(first: LocalDate, zone: ZoneId): Map<LocalDate, Long> {
        val c = FitnessLocal.getLocalRecordingClient(ctx)
        c.subscribe(LocalDataType.TYPE_STEP_COUNT_DELTA).await()   // μετράει από εδώ και πέρα, και με κλειστή εφαρμογή
        val req = LocalDataReadRequest.Builder().aggregate(LocalDataType.TYPE_STEP_COUNT_DELTA).bucketByTime(1, TimeUnit.HOURS)
            .setTimeRange(first.atStartOfDay(zone).toEpochSecond(), System.currentTimeMillis() / 1000, TimeUnit.SECONDS).build()
        val sum = mutableMapOf<LocalDate, Long>()
        for (b in c.readData(req).await().buckets) {
            val d = java.time.Instant.ofEpochSecond(b.getStartTime(TimeUnit.SECONDS)).atZone(zone).toLocalDate()
            for (p in b.dataSets.flatMap { it.dataPoints }) sum.merge(d, p.getValue(LocalField.FIELD_STEPS).asInt().toLong(), Long::plus)
        }
        return sum
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { k ->
    addOnSuccessListener { k.resume(it) }
    addOnFailureListener { k.resumeWithException(it) }
    addOnCanceledListener { k.cancel() }
}
