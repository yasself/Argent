package com.elf.assistant.copilot

import com.elf.assistant.auth.Scopes
import com.elf.assistant.graph.*
import kotlinx.serialization.json.*

/**
 * Point d'extension IA. Seule implémentation livrée : Microsoft 365 Copilot.
 * Toute IA tierce exigerait une implémentation dédiée ET une autorisation explicite ; aucune n'est incluse.
 */
interface AiEngine {
    suspend fun open(): String
    suspend fun ask(conversation: String, message: String, context: List<String>, timeZone: String): String
}

/** API Microsoft 365 Copilot Chat : PRÉVERSION, point d'accès /beta uniquement (audit : docs/AUDIT_TECHNIQUE.md). */
class CopilotChat(private val http: GraphHttp) : AiEngine {
    override suspend fun open(): String = http.post(http.url("beta/copilot/conversations").build(), Scopes.COPILOT, JsonObject(emptyMap())).str("id") ?: throw GraphException(200, "conversation sans identifiant")

    override suspend fun ask(conversation: String, message: String, context: List<String>, timeZone: String): String {
        val body = buildJsonObject {
            putJsonObject("message") { put("text", message) }
            putJsonObject("locationHint") { put("timeZone", timeZone) }
            if (context.isNotEmpty()) putJsonArray("additionalContext") { context.forEach { addJsonObject { put("text", it) } } }
            // Doit être répété à chaque tour : les données professionnelles ne partent pas vers la recherche Web.
            putJsonObject("contextualResources") { putJsonObject("webContext") { put("isWebEnabled", false) } }
        }
        val url = http.url("beta/copilot/conversations").addPathSegment(conversation).addPathSegment("chat").build()
        return http.post(url, Scopes.COPILOT, body).list("messages").lastOrNull()?.str("text")?.takeIf { it.isNotBlank() && it != message } ?: throw GraphException(200, "réponse vide")
    }
}
