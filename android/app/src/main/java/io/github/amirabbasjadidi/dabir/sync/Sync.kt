package io.github.amirabbasjadidi.dabir.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.data.OutboxEntity
import io.github.amirabbasjadidi.dabir.data.Prefs
import io.github.amirabbasjadidi.dabir.data.Repository
import io.github.amirabbasjadidi.dabir.data.json
import io.github.amirabbasjadidi.dabir.net.Api
import io.github.amirabbasjadidi.dabir.net.ApiException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.util.concurrent.TimeUnit

/** Sends the outbox and pulls the server's changes (docs/SYNC.md). One run at a time. */
class Syncer(private val api: Api, private val repo: Repository, private val prefs: Prefs) {
    enum class Status { IDLE, RUNNING, OFFLINE, REVOKED }

    private val mutex = Mutex()
    private val _status = MutableStateFlow(Status.IDLE)
    val status: StateFlow<Status> = _status

    /** True when everything was sent. Throws nothing: the status says what happened. */
    suspend fun run(): Boolean = mutex.withLock {
        if (!prefs.state.value.paired) return true
        _status.value = Status.RUNNING
        try {
            do {
                val changes = repo.outbox()
                val resp = api.post("/api/sync", buildJsonObject {
                    put("cursor", prefs.cursor)
                    put("changes", buildJsonArray { changes.forEach { add(it.toJson()) } })
                })
                // Acknowledge first, so the server's merged rows replace the local copies we just sent.
                repo.ack(resp["results"]!!.jsonArray.map { it.jsonObject["change_id"]!!.jsonPrimitive.content })
                repo.applyServer(Repository.parseObjects(resp["tasks"]!!.jsonArray), Repository.parseObjects(resp["categories"]!!.jsonArray))
                prefs.cursor = resp["cursor"]!!.jsonPrimitive.long
            } while (changes.size >= OUTBOX_BATCH)
            prefs.lastSync = System.currentTimeMillis()
            _status.value = Status.IDLE
            true
        } catch (e: ApiException) {
            _status.value = if (e.status == 401) Status.REVOKED else Status.OFFLINE
            false
        }
    }

    companion object {
        const val OUTBOX_BATCH = 500

        fun OutboxEntity.toJson() = buildJsonObject {
            put("change_id", changeId); put("entity", entity); put("id", entityId); put("op", op)
            put("fields", json.parseToJsonElement(fields))
            put("base_rev", baseRev?.let(::JsonPrimitive) ?: JsonNull)
            put("updated_at", updatedAt)
        }
    }
}

/** Background sync: once soon after a change (retried when the network is back) and every 30 minutes. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = DabirApp.get(applicationContext)
        if (app.syncer.run()) return Result.success()
        return if (app.syncer.status.value == Syncer.Status.REVOKED) Result.failure() else Result.retry()
    }

    companion object {
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun soon(context: Context) = WorkManager.getInstance(context).enqueueUniqueWork("sync", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(online).build())

        fun periodic(context: Context) = WorkManager.getInstance(context).enqueueUniquePeriodicWork("sync-periodic",
            ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<SyncWorker>(30, TimeUnit.MINUTES).setConstraints(online).build())

        fun stop(context: Context) = WorkManager.getInstance(context).run { cancelUniqueWork("sync"); cancelUniqueWork("sync-periodic") }
    }
}
