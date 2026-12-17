package io.github.amirabbasjadidi.dabir.net

import io.github.amirabbasjadidi.dabir.data.json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** [status] 0 = network error (server unreachable); [code] is the server's error code, e.g. "code_invalid". */
class ApiException(val status: Int, val code: String, message: String = code) : IOException(message)

/** The Dabir server API (docs/AGENT.md, docs/SYNC.md). All calls are suspend and run on the IO dispatcher. */
class Api(private val base: () -> String?, private val token: () -> String?, private val lang: () -> String = { "fa" }) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS) // an agent turn with fallback and several tool rounds
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun get(path: String) = request("GET", path).jsonObject
    suspend fun post(path: String, body: JsonElement) = request("POST", path, body).jsonObject
    suspend fun patch(path: String, body: JsonElement) = request("PATCH", path, body).jsonObject

    /** Any method; the answer as parsed JSON (an object or a list). */
    suspend fun request(method: String, path: String, body: JsonElement? = null): JsonElement =
        call(path, body?.toString()?.toRequestBody(jsonType), method)

    suspend fun upload(path: String, file: File, mime: String) = call(path, MultipartBody.Builder().setType(MultipartBody.FORM)
        .addFormDataPart("file", file.name, file.readBytes().toRequestBody(mime.toMediaType())).build(), "POST").jsonObject

    /** Streams a file to [dest] (a big download such as the voice), reporting (bytes so far, total or -1). */
    suspend fun download(path: String, dest: File, progress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        execute(path, null, "GET") { r ->
            val total = r.body.contentLength()
            r.body.byteStream().use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        progress(done, total)
                    }
                }
            }
        }
    }

    /** Raw bytes (speech audio); null when the server has nothing (404). */
    suspend fun bytes(path: String, body: JsonElement): ByteArray? = withContext(Dispatchers.IO) {
        try {
            execute(path, body.toString().toRequestBody(jsonType), "POST") { r -> r.body.bytes() }
        } catch (e: ApiException) {
            if (e.status == 404) null else throw e
        }
    }

    private suspend fun call(path: String, body: RequestBody?, method: String): JsonElement = withContext(Dispatchers.IO) {
        execute(path, body, method) { r -> json.parseToJsonElement(r.body.string().ifEmpty { "{}" }) }
    }

    private fun <T> execute(path: String, body: RequestBody?, method: String, read: (okhttp3.Response) -> T): T {
        val root = base() ?: throw ApiException(0, "not_paired")
        val req = Request.Builder().url(root.trimEnd('/') + path).method(method, body)
        token()?.let { req.header("Authorization", "Bearer $it") }
        req.header("Accept-Language", lang()) // error messages come back in the user's language
        val resp = try {
            http.newCall(req.build()).execute()
        } catch (e: IOException) {
            throw ApiException(0, "network", e.message ?: "network")
        }
        resp.use { r ->
            if (!r.isSuccessful) {
                val err = runCatching { json.parseToJsonElement(r.body.string()).jsonObject }.getOrNull()
                throw ApiException(r.code, err?.get("code")?.jsonPrimitive?.content ?: "http_${r.code}",
                    err?.get("message")?.jsonPrimitive?.content ?: "HTTP ${r.code}")
            }
            return read(r)
        }
    }
}
