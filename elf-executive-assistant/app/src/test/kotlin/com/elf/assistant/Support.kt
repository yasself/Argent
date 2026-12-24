package com.elf.assistant

import android.content.Context
import androidx.room.Room
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import com.elf.assistant.auth.AuthRequiredException
import com.elf.assistant.auth.TokenSource
import com.elf.assistant.copilot.AiEngine
import com.elf.assistant.core.model.*
import com.elf.assistant.data.*
import com.elf.assistant.graph.*
import com.elf.assistant.sync.AssistantRepository
import kotlinx.coroutines.CoroutineScope
import mockwebserver3.*
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Android Keystore n'existe pas sur la JVM : le chiffrement réel n'est donc PAS couvert par ces tests. */
object PlainVault : Vault { override fun seal(plain: ByteArray) = plain; override fun open(sealed: ByteArray) = sealed }

fun memoryDb(c: Context) = Room.inMemoryDatabaseBuilder(c, ElfDatabase::class.java).build()

class TestApp : ElfApp() {
    override fun onCreate() {
        WorkManagerTestInitHelper.initializeTestWorkManager(this, Configuration.Builder().build())
        container = AppContainer(this, PlainVault, { memoryDb(this) })
        super.onCreate()
    }
}

class FakeTokens : TokenSource {
    var deny = false
    val refreshes = mutableListOf<Boolean>()
    override suspend fun token(scopes: List<String>, forceRefresh: Boolean): String { refreshes += forceRefresh; if (deny) throw AuthRequiredException("Connexion à Microsoft requise"); return "jeton" }
}

class FakeAi : AiEngine {
    var calls = 0; var reply: (String) -> String = { "{}" }; var contexts = mutableListOf<List<String>>()
    override suspend fun open() = "conv"
    override suspend fun ask(conversation: String, message: String, context: List<String>, timeZone: String): String { calls++; contexts += context; return reply(message) }
}

/** Serveur Graph simulé d'après les formes documentées ; ce n'est pas une connexion à Microsoft. */
class FakeGraph : Dispatcher() {
    val requests = mutableListOf<RecordedRequest>()
    val inbox = mutableListOf<String>(); val bodies = mutableMapOf<String, String>(); var removed = listOf<String>()
    var fail: ((String) -> MockResponse?)? = null
    lateinit var base: String
    var parent: String? = "ailleurs"

    fun mail(id: String, conv: String, subject: String, body: String, at: String, from: String = "li@s.example", to: String = "moi@x.example") {
        bodies[id] = body
        inbox += """{"id":"$id","conversationId":"$conv","subject":"$subject","from":{"emailAddress":{"name":"Li","address":"$from"}},"toRecipients":[{"emailAddress":{"name":"Moi","address":"$to"}}],"ccRecipients":[],"receivedDateTime":"$at","isRead":false,"isDraft":false,"flag":{"flagStatus":"notFlagged"},"importance":"high","bodyPreview":"${body.take(20)}","webLink":"https://outlook.office365.com/owa/?ItemID=$id","hasAttachments":false}"""
    }

    override fun dispatch(request: RecordedRequest): MockResponse = synchronized(requests) {
        requests += request
        val path = request.url.encodedPath
        fun ok(s: String) = MockResponse(200, body = s)
        fail?.invoke(request.url.toString())?.let { return it }
        when {
            path == "/v1.0/me" -> ok("""{"displayName":"Moi","mail":"moi@x.example"}""")
            path.endsWith("childFolders") -> ok("""{"value":[]}""")
            path.endsWith("inbox/messages/delta") && request.url.queryParameter("page") == "2" -> ok("""{"value":[${inbox.drop(1).joinToString()}],"@odata.deltaLink":"${base}v1.0/me/mailFolders/inbox/messages/delta?token=t1"}""")
            path.endsWith("inbox/messages/delta") && request.url.queryParameter("token") != null -> ok("""{"value":[${(inbox.takeLast(1).takeIf { removed.isEmpty() }.orEmpty() + removed.map { "{\"id\":\"$it\",\"@removed\":{\"reason\":\"deleted\"}}" }).joinToString()}],"@odata.deltaLink":"${base}v1.0/me/mailFolders/inbox/messages/delta?token=t2"}""")
            path.endsWith("inbox/messages/delta") -> ok("""{"value":[${inbox.take(1).joinToString()}],"@odata.nextLink":"${base}v1.0/me/mailFolders/inbox/messages/delta?page=2"}""")
            path.endsWith("sentitems/messages/delta") -> ok("""{"value":[],"@odata.deltaLink":"${base}v1.0/me/mailFolders/sentitems/messages/delta?token=s"}""")
            path.endsWith("mailFolders/deleteditems") -> ok("""{"id":"corbeille"}""")
            path.startsWith("/v1.0/me/messages/") && request.url.queryParameter("\$select") == "parentFolderId" -> parent?.let { ok("""{"parentFolderId":"$it"}""") } ?: MockResponse(404, body = """{"error":{"code":"ErrorItemNotFound"}}""")
            path.startsWith("/v1.0/me/messages/") -> ok("""{"uniqueBody":{"contentType":"text","content":"${bodies[path.substringAfterLast('/')]}"}}""")
            path == "/v1.0/me/calendarView" -> ok("""{"value":[{"id":"e1","subject":"Comité","start":{"dateTime":"2026-03-04T10:00:00.0000000","timeZone":"UTC"},"end":{"dateTime":"2026-03-04T11:00:00.0000000","timeZone":"UTC"},"isAllDay":false,"isCancelled":false,"showAs":"busy","attendees":[],"location":{"displayName":"Salle"}},{"id":"e2","subject":"Refusée","start":{"dateTime":"2026-03-04T10:00:00.0000000","timeZone":"UTC"},"end":{"dateTime":"2026-03-04T11:00:00.0000000","timeZone":"UTC"},"responseStatus":{"response":"declined"}}]}""")
            path == "/v1.0/me/todo/lists" -> ok("""{"value":[{"id":"L1","wellknownListName":"defaultList"},{"id":"L2","wellknownListName":"flaggedEmails"}]}""")
            path == "/v1.0/me/todo/lists/L1/tasks" -> ok("""{"value":[{"id":"T1","title":"Relire le plan","importance":"high","status":"notStarted","createdDateTime":"2026-03-01T08:00:00Z","dueDateTime":{"dateTime":"2026-03-05T00:00:00.0000000","timeZone":"UTC"}}]}""")
            else -> MockResponse(404, body = """{"error":{"code":"inconnu"}}""")
        }
    }
}

val ZONE: ZoneId = ZoneId.of("Africa/Casablanca")
fun at(s: String): Instant = LocalDateTime.parse(s).atZone(ZONE).toInstant()

class Rig(context: Context, scope: CoroutineScope) {
    val server = MockWebServer(); val fake = FakeGraph(); val tokens = FakeTokens(); val ai = FakeAi()
    var now: Instant = at("2026-03-04T09:30")
    val critical = mutableListOf<Dossier>()
    init { server.dispatcher = fake; server.start(); fake.base = server.url("/").toString() }
    val http = GraphHttp(tokens, server.url("/"))
    val dbs = mapOf(true to memoryDb(context), false to memoryDb(context)).mapValues { Workspace(it.value) }
    private val dir = java.nio.file.Files.createTempDirectory("elf").toFile()
    val store = SettingsStore(object : android.content.ContextWrapper(context) { override fun getFilesDir() = dir }, PlainVault, scope)
    val repo = AssistantRepository(store, dbs::getValue, GraphApi(http), ai, { now }, onCritical = { critical += it })
    val real get() = dbs.getValue(false)
    fun paths() = fake.requests.map { it.url.encodedPath }
}
