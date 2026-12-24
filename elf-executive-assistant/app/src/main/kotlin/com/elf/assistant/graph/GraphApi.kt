package com.elf.assistant.graph

import com.elf.assistant.auth.Account
import com.elf.assistant.auth.Scopes
import com.elf.assistant.core.model.*
import kotlinx.serialization.json.*
import java.time.*

data class DeltaPage(val mails: List<Mail>, val removed: List<String>, val deltaLink: String)

/** Lecture seule : cette classe n'émet que des requêtes GET. */
class GraphApi(private val http: GraphHttp) {
    private val immutable = "IdType=\"ImmutableId\""

    suspend fun me(): Account = http.get(http.url("v1.0/me").addQueryParameter("\$select", "displayName,mail,userPrincipalName").build().toString(), Scopes.MAIL)
        .let { Account(it.str("displayName").orEmpty(), it.str("mail") ?: it.str("userPrincipalName").orEmpty()) }

    suspend fun inboxChildren(): List<String> = http.get(http.url("v1.0/me/mailFolders/inbox/childFolders").addQueryParameter("\$select", "id").addQueryParameter("\$top", "25").build().toString(), Scopes.MAIL, listOf(immutable))
        .list("value").mapNotNull { it.str("id") }

    suspend fun folderId(wellKnown: String): String? = http.get(http.url("v1.0/me/mailFolders/$wellKnown").addQueryParameter("\$select", "id").build().toString(), Scopes.MAIL, listOf(immutable)).str("id")

    /** Suivi différentiel d'un dossier. Les options ne figurent que sur la requête initiale, conformément à la documentation. */
    suspend fun delta(folder: String, link: String?, since: Instant, me: String, existing: suspend (String) -> Mail?): DeltaPage {
        var next: String = link ?: http.url("v1.0/me/mailFolders").addPathSegment(folder).addPathSegments("messages/delta")
            .addQueryParameter("\$select", MAIL_FIELDS).addQueryParameter("\$filter", "receivedDateTime ge ${since.truncated()}").build().toString()
        val mails = mutableListOf<Mail>(); val removed = mutableListOf<String>()
        repeat(MAX_PAGES) {
            val page = http.get(next, Scopes.MAIL, listOf(immutable, "odata.maxpagesize=50"))
            for (o in page.list("value")) {
                val id = o.str("id") ?: continue
                if ("@removed" in o) removed += id
                else parseMail(o, folder, me, existing(id))?.let { mails += it }
            }
            page.str("@odata.deltaLink")?.let { return DeltaPage(mails, removed, it) }
            next = page.str("@odata.nextLink") ?: throw GraphException(200, "delta sans lien")
        }
        // Boîte très volumineuse : la reprise se fera à partir de la page suivante.
        return DeltaPage(mails, removed, next)
    }

    suspend fun conversation(id: String, me: String): List<Mail> = http.get(
        http.url("v1.0/me/messages").addQueryParameter("\$filter", "conversationId eq '${id.replace("'", "''")}'").addQueryParameter("\$select", MAIL_FIELDS).addQueryParameter("\$top", "30").build().toString(),
        Scopes.MAIL, listOf(immutable),
    ).list("value").mapNotNull { parseMail(it, "thread", me, null) }

    /** Texte propre au message (sans historique cité), tronqué : la V1 ne conserve jamais l'intégralité de la boîte. */
    suspend fun body(id: String): String = http.get(http.url("v1.0/me/messages").addPathSegment(id).addQueryParameter("\$select", "uniqueBody").build().toString(), Scopes.MAIL, listOf(immutable, "outlook.body-content-type=\"text\""))
        .obj("uniqueBody")?.str("content").orEmpty().trim().take(BODY_LIMIT)

    /** Dossier actuel d'un message, ou null s'il n'existe plus. */
    suspend fun parentFolder(id: String): String? = try {
        http.get(http.url("v1.0/me/messages").addPathSegment(id).addQueryParameter("\$select", "parentFolderId").build().toString(), Scopes.MAIL, listOf(immutable)).str("parentFolderId")
    } catch (e: GraphException) { if (e.status == 404) null else throw e }

    suspend fun meetings(from: Instant, to: Instant): List<Meeting> {
        var next: String? = http.url("v1.0/me/calendarView").addQueryParameter("startDateTime", from.truncated()).addQueryParameter("endDateTime", to.truncated())
            .addQueryParameter("\$select", "id,subject,start,end,isAllDay,isCancelled,showAs,organizer,attendees,location,webLink,responseStatus").addQueryParameter("\$top", "100").build().toString()
        val out = mutableListOf<Meeting>()
        var pages = 0
        while (next != null && pages++ < 5) {
            val page = http.get(next, Scopes.CALENDAR, listOf(immutable))
            page.list("value").mapNotNullTo(out) { o ->
                if (o.obj("responseStatus")?.str("response") == "declined") return@mapNotNullTo null
                Meeting(
                    id = o.str("id") ?: return@mapNotNullTo null, subject = o.str("subject")?.ifBlank { null } ?: "(sans objet)",
                    start = o.obj("start")?.dateTime(ZoneOffset.UTC) ?: return@mapNotNullTo null, end = o.obj("end")?.dateTime(ZoneOffset.UTC) ?: return@mapNotNullTo null,
                    allDay = o.bool("isAllDay"), cancelled = o.bool("isCancelled"), busy = o.str("showAs") != "free", organizer = o.obj("organizer")?.person(),
                    attendees = o.list("attendees").mapNotNull { it.person() }, location = o.obj("location")?.str("displayName"), webLink = o.str("webLink"),
                )
            }
            next = page.str("@odata.nextLink")
        }
        return out
    }

    suspend fun todos(zone: ZoneId, endOfDay: LocalTime): List<TodoItem> {
        // La liste « Courriers avec indicateur » ferait doublon avec les conversations déjà suivies.
        val lists = http.get(http.url("v1.0/me/todo/lists").addQueryParameter("\$top", "50").build().toString(), Scopes.TODO).list("value").filter { it.str("wellknownListName") != "flaggedEmails" }
        return lists.take(15).flatMap { l ->
            val listId = l.str("id") ?: return@flatMap emptyList()
            http.get(http.url("v1.0/me/todo/lists").addPathSegment(listId).addPathSegment("tasks").addQueryParameter("\$filter", "status ne 'completed'").addQueryParameter("\$top", "100").build().toString(), Scopes.TODO).list("value").mapNotNull { o ->
                TodoItem(
                    id = o.str("id") ?: return@mapNotNull null, listId = listId, title = o.str("title")?.ifBlank { null } ?: return@mapNotNull null,
                    due = o.obj("dueDateTime")?.dateTime(zone)?.atZone(zone)?.let { if (it.toLocalTime() == LocalTime.MIDNIGHT) it.with(endOfDay) else it }?.toInstant(),
                    important = o.str("importance") == "high", waitingOnOthers = o.str("status") == "waitingOnOthers",
                    createdAt = o.str("createdDateTime")?.let(::instant) ?: Instant.now(),
                )
            }
        }
    }

    companion object {
        const val MAX_PAGES = 40
        const val BODY_LIMIT = 4000
        const val MAIL_FIELDS = "id,conversationId,subject,from,toRecipients,ccRecipients,receivedDateTime,isRead,isDraft,flag,importance,bodyPreview,webLink,hasAttachments"

        private fun Instant.truncated() = Instant.ofEpochSecond(epochSecond).toString()
        private fun instant(s: String) = runCatching { Instant.parse(s) }.getOrNull()

        /** Une page delta peut être partielle : les champs absents sont repris de la version locale. */
        fun parseMail(o: JsonObject, folder: String, me: String, old: Mail?): Mail? {
            if (o.bool("isDraft")) return null
            val from = o.obj("from")?.person() ?: old?.from ?: Person("", "")
            val preview = o.str("bodyPreview")
            return Mail(
                id = o.str("id") ?: return null, conversationId = o.str("conversationId") ?: old?.conversationId ?: return null,
                subject = o.str("subject") ?: old?.subject ?: "", from = from,
                to = if ("toRecipients" in o) o.list("toRecipients").mapNotNull { it.person() } else old?.to.orEmpty(), cc = if ("ccRecipients" in o) o.list("ccRecipients").mapNotNull { it.person() } else old?.cc.orEmpty(),
                at = o.str("receivedDateTime")?.let(::instant) ?: old?.at ?: return null, sentByMe = folder == "sentitems" || from.isSame(me),
                isRead = if ("isRead" in o) o.bool("isRead") else old?.isRead ?: false,
                flag = when (o.obj("flag")?.str("flagStatus")) { "flagged" -> FlagStatus.FLAGGED; "complete" -> FlagStatus.COMPLETE; null -> old?.flag ?: FlagStatus.NONE; else -> FlagStatus.NONE },
                flagDue = o.obj("flag")?.obj("dueDateTime")?.dateTime(ZoneOffset.UTC), senderImportance = o.str("importance") ?: old?.senderImportance ?: "normal",
                body = old?.takeIf { it.bodyComplete }?.body ?: preview ?: old?.body.orEmpty(), bodyComplete = old?.bodyComplete ?: false,
                webLink = o.str("webLink") ?: old?.webLink, hasAttachments = if ("hasAttachments" in o) o.bool("hasAttachments") else old?.hasAttachments ?: false, folder = folder,
            )
        }

        private fun JsonObject.dateTime(fallback: ZoneId): Instant? {
            val raw = str("dateTime") ?: return null
            val zone = str("timeZone")?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: fallback
            return runCatching { LocalDateTime.parse(raw.removeSuffix("Z")).atZone(zone).toInstant() }.getOrNull()
        }
        private fun JsonObject.person() = obj("emailAddress")?.let { Person(it.str("name").orEmpty(), it.str("address").orEmpty()) }
    }
}

internal fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull ?: false
internal fun JsonObject.obj(k: String) = this[k] as? JsonObject
internal fun JsonObject.list(k: String) = (this[k] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
