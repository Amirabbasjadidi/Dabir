package io.github.amirabbasjadidi.dabir.data

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * A backup file: every task (done and deleted too, so the report survives), the categories and the settings.
 * The AI key is never in it (it stays in this phone's Keystore). Conversations and the usage log are left out.
 */
object Backup {
    const val FORMAT = "dabir-backup"
    const val VERSION = 1
    /** Settings files that move with the backup ("secure" holds the key and is never copied). */
    val PREF_FILES = listOf("dabir", "ai")

    class Snapshot(val tasks: List<TaskEntity>, val categories: List<CategoryEntity>, val prefs: Map<String, JsonObject>)

    fun encode(s: Snapshot, appVersion: String, createdAt: String): String = buildJsonObject {
        put("format", FORMAT); put("version", VERSION); put("app_version", appVersion); put("created_at", createdAt)
        put("tasks", json.encodeToJsonElement(ListSerializer(TaskEntity.serializer()), s.tasks))
        put("categories", json.encodeToJsonElement(ListSerializer(CategoryEntity.serializer()), s.categories))
        put("prefs", JsonObject(s.prefs))
    }.toString()

    /** Throws [IllegalArgumentException] when the text is not a Dabir backup this version can read. */
    fun decode(text: String): Snapshot {
        val o = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: throw IllegalArgumentException("not JSON")
        require((o["format"] as? JsonPrimitive)?.contentOrNull == FORMAT) { "not a Dabir backup" }
        require(((o["version"] as? JsonPrimitive)?.intOrNull ?: 0) in 1..VERSION) { "made by a newer Dabir" }
        val tasks = json.decodeFromJsonElement(ListSerializer(TaskEntity.serializer()), o["tasks"] ?: JsonArray(emptyList()))
        val cats = json.decodeFromJsonElement(ListSerializer(CategoryEntity.serializer()), o["categories"] ?: JsonArray(emptyList()))
        val prefs = (o["prefs"] as? JsonObject).orEmpty().filterKeys { it in PREF_FILES }.mapValues { it.value.jsonObject }
        return Snapshot(tasks, cats, prefs)
    }

    /** A settings file as typed JSON: {"lang": {"s": "fa"}, "briefs": {"b": true}, ...}. */
    fun dump(sp: SharedPreferences): JsonObject = JsonObject(sp.all.mapNotNull { (k, v) ->
        when (v) {
            is String -> k to buildJsonObject { put("s", v) }
            is Boolean -> k to buildJsonObject { put("b", v) }
            is Int -> k to buildJsonObject { put("i", v) }
            is Long -> k to buildJsonObject { put("l", v) }
            is Float -> k to buildJsonObject { put("f", v) }
            is Set<*> -> k to buildJsonObject { put("set", JsonArray(v.map { JsonPrimitive(it.toString()) })) }
            else -> null
        }
    }.toMap())

    /** Replaces the settings file with [o] (as made by [dump]). */
    fun load(sp: SharedPreferences, o: JsonObject) = sp.edit(commit = true) {
        clear()
        for ((k, e) in o) {
            val t = e as? JsonObject ?: continue
            val p = t.values.firstOrNull() as? JsonPrimitive
            when (t.keys.firstOrNull()) {
                "s" -> p?.contentOrNull?.let { putString(k, it) }
                "b" -> p?.booleanOrNull?.let { putBoolean(k, it) }
                "i" -> p?.intOrNull?.let { putInt(k, it) }
                "l" -> p?.longOrNull?.let { putLong(k, it) }
                "f" -> p?.doubleOrNull?.let { putFloat(k, it.toFloat()) }
                "set" -> putStringSet(k, (t["set"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet())
            }
        }
    }
}
