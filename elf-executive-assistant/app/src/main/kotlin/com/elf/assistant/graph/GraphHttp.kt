package com.elf.assistant.graph

import com.elf.assistant.auth.AuthRequiredException
import com.elf.assistant.auth.TokenSource
import com.elf.assistant.data.AppJson
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ThrottledException(val retryAfterSeconds: Long) : Exception("Limitation Microsoft : nouvel essai dans $retryAfterSeconds s")
class ResyncRequiredException : Exception("Jeton différentiel expiré")
class GraphException(val status: Int, val code: String) : Exception("Microsoft Graph $status ($code)")

/** Transport commun Graph/Copilot. Aucun corps, jeton ni URL n'est journalisé. */
class GraphHttp(private val tokens: TokenSource, private val root: HttpUrl = "https://graph.microsoft.com/".toHttpUrl()) {
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).followRedirects(false).build()
    private val slow = http.newBuilder().readTimeout(110, TimeUnit.SECONDS).build()

    fun url(path: String): HttpUrl.Builder = root.newBuilder().addPathSegments(path)

    suspend fun get(url: String, scopes: List<String>, prefer: List<String> = emptyList()): JsonObject =
        call(url.toHttpUrl(), scopes, prefer, null, http)

    suspend fun post(url: HttpUrl, scopes: List<String>, body: JsonObject): JsonObject = call(url, scopes, emptyList(), body, slow)

    private suspend fun call(url: HttpUrl, scopes: List<String>, prefer: List<String>, body: JsonObject?, client: OkHttpClient): JsonObject {
        // Un lien de pagination ne peut pas détourner le jeton vers un autre hôte.
        if (url.host != root.host || url.scheme != root.scheme || url.port != root.port) throw GraphException(0, "hôte inattendu")
        repeat(2) { attempt ->
            val req = Request.Builder().url(url).header("Authorization", "Bearer " + tokens.token(scopes, forceRefresh = attempt > 0))
                .apply { prefer.forEach { addHeader("Prefer", it) }; if (body != null) post(body.toString().toRequestBody("application/json".toMediaType())) }.build()
            client.newCall(req).await().use { r ->
                val text = r.body.string()
                if (r.isSuccessful) return AppJson.parseToJsonElement(text.ifBlank { "{}" }).jsonObject
                val code = runCatching { AppJson.parseToJsonElement(text).jsonObject["error"]!!.jsonObject["code"]!!.jsonPrimitive.contentOrNull }.getOrNull().orEmpty()
                when {
                    r.code == 401 && attempt == 0 -> Unit // jeton révoqué ou expiré : un seul renouvellement forcé
                    r.code == 401 -> throw AuthRequiredException("Session Microsoft expirée")
                    r.code == 410 || code.contains("syncState", true) -> throw ResyncRequiredException()
                    r.code == 429 || r.code == 503 || r.code == 504 -> throw ThrottledException(r.header("Retry-After")?.toLongOrNull()?.coerceIn(1, 3600) ?: 60)
                    else -> throw GraphException(r.code, code)
                }
            }
        }
        throw AuthRequiredException("Session Microsoft expirée")
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { k ->
        k.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (k.isActive) k.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) = k.resume(response) { _, r, _ -> r.close() }
        })
    }
}
