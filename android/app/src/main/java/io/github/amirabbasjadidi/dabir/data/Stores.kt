package io.github.amirabbasjadidi.dabir.data

import io.github.amirabbasjadidi.dabir.agent.ConversationStore
import io.github.amirabbasjadidi.dabir.ai.Usage
import io.github.amirabbasjadidi.dabir.ai.UsageSink
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject

/** Agent conversations in Room. */
class RoomConversations(private val dao: TaskDao) : ConversationStore {
    override suspend fun load(id: String, maxIdleMs: Long): List<JsonObject>? {
        val c = dao.conversation(id) ?: return null
        if (maxIdleMs > 0 && System.currentTimeMillis() - c.updatedAt > maxIdleMs) return null
        return json.decodeFromString(ListSerializer(JsonObject.serializer()), c.messages)
    }

    override suspend fun save(id: String, mode: String, messages: List<JsonObject>) {
        dao.saveConversation(ConversationEntity(id, mode, json.encodeToString(ListSerializer(JsonObject.serializer()), messages)))
        dao.pruneConversations(System.currentTimeMillis() - 90L * 86_400_000) // keep three months
    }
}

/** The local usage log (kept 90 days). */
class RoomTtsUsage(private val dao: TaskDao) : io.github.amirabbasjadidi.dabir.voice.TtsUsageSink {
    override suspend fun record(u: io.github.amirabbasjadidi.dabir.voice.TtsUsage) {
        dao.addTtsUsage(TtsUsageEntity(engine = u.engine, model = u.model, chars = u.chars, audioMs = u.audioMs, cached = u.cached, ok = u.ok))
        dao.pruneTtsUsage(System.currentTimeMillis() - 90L * 86_400_000)
    }
}

class RoomUsage(private val dao: TaskDao) : UsageSink {
    override suspend fun record(u: Usage) {
        dao.addUsage(UsageEntity(kind = u.kind, model = u.model, ok = u.ok, ms = u.ms, promptTokens = u.promptTokens,
            completionTokens = u.completionTokens, error = u.error))
        dao.pruneUsage(System.currentTimeMillis() - 90L * 86_400_000)
    }
}
