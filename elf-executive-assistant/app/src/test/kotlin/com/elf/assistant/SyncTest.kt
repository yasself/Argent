package com.elf.assistant

import androidx.test.core.app.ApplicationProvider
import com.elf.assistant.auth.MsalAuth
import com.elf.assistant.auth.Scopes
import com.elf.assistant.copilot.CopilotChat
import com.elf.assistant.core.model.*
import com.elf.assistant.data.AppJson
import com.elf.assistant.graph.GraphException
import com.elf.assistant.sync.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import mockwebserver3.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class SyncTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var r: Rig

    @Before fun up() { r = Rig(ApplicationProvider.getApplicationContext(), scope); runBlocking { r.store.update { it.copy(mode = AssistantMode.GRAPH, onboarded = true) } } }
    @After fun down() { r.server.close(); scope.cancel() }

    private fun seed() {
        r.fake.mail("m1", "c1", "Appel d'offres", "Il manque une pièce. Votre décision avant midi, sinon rejet de la soumission.", "2026-03-04T08:20:00Z")
        r.fake.mail("m2", "c2", "Devis", "Pouvez-vous valider ce devis ?", "2026-03-03T08:00:00Z")
    }

    @Test fun synchronisationComplete() = runBlocking {
        seed()
        assertEquals(SyncOutcome.Done, r.repo.sync(SyncReason.MANUAL))
        val b = r.repo.board.first()
        assertEquals("mail:c1", b.first!!.id); assertEquals(PriorityLevel.P0, b.first!!.level); assertEquals(at("2026-03-04T12:00"), b.first!!.deadline!!.at)
        assertEquals("Réunion refusée exclue", listOf("Comité"), b.meetings.map { it.subject })
        assertTrue(b.dossiers.any { it.id == "todo:T1" && it.deadline!!.at == at("2026-03-05T18:30") })
        assertEquals("moi@x.example", r.repo.rawSettings().myEmail); assertEquals(Connection.OK, b.meta.connection)
        assertTrue("lecture seule", r.fake.requests.all { it.method == "GET" })
        val first = r.fake.requests.first { it.url.encodedPath.endsWith("inbox/messages/delta") }
        assertTrue(first.url.queryParameter("\$filter")!!.startsWith("receivedDateTime ge 2026-02-18T"))
        assertTrue(first.headers.values("Prefer").any { "ImmutableId" in it })
    }

    @Test fun deltaReutiliseEtCorpsNonRecharges() = runBlocking {
        seed(); r.repo.sync(SyncReason.MANUAL); r.fake.requests.clear()
        r.repo.sync(SyncReason.PERIODIC)
        val delta = r.fake.requests.filter { it.url.encodedPath.endsWith("inbox/messages/delta") }
        assertEquals("t1", delta.single().url.queryParameter("token"))
        assertTrue(r.fake.requests.none { it.url.queryParameter("\$select") == "uniqueBody" })
    }

    @Test fun jetonDeltaExpire() = runBlocking {
        seed(); r.repo.sync(SyncReason.MANUAL)
        r.fake.fail = { if ("token=t1" in it) MockResponse(410, body = """{"error":{"code":"syncStateNotFound"}}""") else null }
        assertEquals(SyncOutcome.Done, r.repo.sync(SyncReason.PERIODIC)); assertEquals(2, r.real.mails().size)
    }

    @Test fun classerNestPasTraiterMaisSupprimerRetire() = runBlocking {
        seed(); r.repo.sync(SyncReason.MANUAL)
        r.fake.removed = listOf("m1"); r.repo.sync(SyncReason.PERIODIC)
        assertEquals("archive", r.real.mail("m1")!!.folder)
        r.real.putMails(listOf(r.real.mail("m1")!!.copy(folder = "inbox"))); r.fake.parent = "corbeille"; r.repo.sync(SyncReason.PERIODIC)
        assertNull(r.real.mail("m1"))
    }

    @Test fun actionsLocalesPersistent() = runBlocking {
        seed(); r.repo.sync(SyncReason.MANUAL)
        r.repo.act("mail:c1", ActionType.DONE); r.repo.snoozeTomorrow("mail:c2")
        r.repo.sync(SyncReason.PERIODIC)
        val b = r.repo.board.first()
        assertEquals(DossierStatus.DONE, b.dossiers.first { it.id == "mail:c1" }.status)
        assertEquals(at("2026-03-05T08:30"), b.dossiers.first { it.id == "mail:c2" }.snoozedUntil)
        assertTrue(r.fake.requests.all { it.method == "GET" })
        r.fake.mail("m3", "c1", "RE: Appel d'offres", "Nouvelle question : pouvez-vous confirmer le montant ?", "2026-03-04T09:40:00Z"); r.now = at("2026-03-04T11:00")
        r.repo.sync(SyncReason.PERIODIC)
        assertEquals(DossierStatus.TODO, r.repo.board.first().dossiers.first { it.id == "mail:c1" }.status)
        assertTrue(r.repo.board.first().changes.any { it.kind == ChangeKind.REOPENED })
    }

    @Test fun actionImmediatePendantUneSynchronisation() = runBlocking {
        seed(); r.repo.sync(SyncReason.MANUAL)
        r.fake.fail = { if ("calendarView" in it) MockResponse.Builder().body("{\"value\":[]}").headersDelay(3, java.util.concurrent.TimeUnit.SECONDS).build() else null }
        val sync = async(Dispatchers.IO) { r.repo.sync(SyncReason.PERIODIC) }
        delay(500)
        withTimeout(1500) { r.repo.act("mail:c1", ActionType.DONE) }
        assertTrue(sync.isActive); sync.await()
        assertEquals(DossierStatus.DONE, r.repo.board.first().dossiers.first { it.id == "mail:c1" }.status)
    }

    @Test fun copieReconnueDesLaPremiereAnalyse() = runBlocking {
        r.fake.mail("m9", "c9", "Info", "Paul, pouvez-vous confirmer ?", "2026-03-04T08:00:00Z", to = "paul@x.example")
        r.fake.inbox[0] = r.fake.inbox[0].replace("\"ccRecipients\":[]", "\"ccRecipients\":[{\"emailAddress\":{\"name\":\"Moi\",\"address\":\"moi@x.example\"}}]")
        r.repo.sync(SyncReason.MANUAL)
        assertEquals(DossierStatus.INFO, r.repo.board.first().dossiers.first { it.id == "mail:c9" }.status)
    }

    @Test fun horsLigneConserveEtSignale() = runBlocking {
        seed(); r.repo.sync(SyncReason.MANUAL); val last = r.real.meta().lastSync
        r.fake.fail = { MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build() }
        r.now = at("2026-03-04T10:30")
        assertEquals(SyncOutcome.Offline, r.repo.sync(SyncReason.PERIODIC))
        val b = r.repo.board.first()
        assertEquals(Connection.OFFLINE, b.meta.connection); assertEquals(last, b.meta.lastSync); assertTrue(b.meta.isStale(r.now)); assertEquals(3, b.dossiers.size)
    }

    @Test fun limitationRespecteRetryAfter() = runBlocking {
        r.fake.fail = { MockResponse(429, body = "{}").newBuilder().setHeader("Retry-After", "120").build() }
        assertEquals(120L, (r.repo.sync(SyncReason.MANUAL) as SyncOutcome.Later).seconds)
        val n = r.fake.requests.size
        assertTrue(r.repo.sync(SyncReason.MANUAL) is SyncOutcome.Later); assertEquals("aucun appel avant l'échéance", n, r.fake.requests.size)
    }

    @Test fun jetonExpireRenouveleUneFois() = runBlocking {
        seed(); var first = true
        r.fake.fail = { if (first) { first = false; MockResponse(401) } else null }
        assertEquals(SyncOutcome.Done, r.repo.sync(SyncReason.MANUAL)); assertTrue(r.tokens.refreshes[1])
        r.tokens.deny = true; r.repo.sync(SyncReason.MANUAL)
        assertEquals(Connection.AUTH_REQUIRED, r.repo.board.first().meta.connection)
    }

    @Test fun jetonJamaisEnvoyeAilleurs() = runBlocking {
        try { r.http.get("https://attaquant.example/x", emptyList()); fail() } catch (e: GraphException) { assertEquals(0, e.status) }
        assertTrue(r.tokens.refreshes.isEmpty())
    }

    @Test fun todoIndisponibleNeBloquePas() = runBlocking {
        seed(); r.fake.fail = { if ("/todo/" in it) MockResponse(403, body = """{"error":{"code":"accessDenied"}}""") else null }
        assertEquals(SyncOutcome.Done, r.repo.sync(SyncReason.MANUAL)); assertTrue(r.repo.board.first().meta.message!!.contains("To Do"))
    }

    @Test fun alerteCritiqueUneSeuleFois() = runBlocking {
        r.fake.mail("m0", "c0", "Bonjour", "Pouvez-vous valider ?", "2026-03-03T08:00:00Z"); r.repo.sync(SyncReason.MANUAL)
        r.fake.mail("m1", "c1", "Appel d'offres", "Votre décision avant midi, sinon rejet de la soumission.", "2026-03-04T08:20:00Z")
        r.repo.sync(SyncReason.PERIODIC); r.repo.sync(SyncReason.PERIODIC)
        assertEquals(listOf("mail:c1"), r.critical.map { it.id })
    }

    @Test fun copilotCacheEtRepli() = runBlocking {
        seed(); r.store.update { it.copy(mode = AssistantMode.COPILOT) }
        r.ai.reply = { """{"items":[{"ref":"D1","level":"P0","role":"DECIDE","title":"Trancher la caution","why":"Rejet annoncé","action":"Répondre à Li","minutes":20,"confidence":90},{"ref":"D2","level":"P2"}]}""" }
        r.repo.sync(SyncReason.MANUAL)
        val d = r.repo.board.first().first!!
        assertEquals("Trancher la caution", d.title); assertEquals(Engine.COPILOT, d.engine); assertEquals(1, r.ai.calls)
        r.now = r.now.plusSeconds(4 * 3600); r.repo.sync(SyncReason.PERIODIC)
        assertEquals("analyses encore valables réutilisées", 1, r.ai.calls)
        r.ai.reply = { throw GraphException(403, "Forbidden") }; r.repo.sync(SyncReason.AI_REQUEST)
        assertTrue(r.repo.board.first().meta.aiMessage!!.contains("licence")); assertEquals("dernier avis valable conservé", Engine.COPILOT, r.repo.board.first().first!!.engine)
    }

    @Test fun modeGraphNAppelleJamaisCopilot() = runBlocking {
        seed(); r.repo.sync(SyncReason.AI_REQUEST); r.repo.ask("Quelles sont mes urgences ?")
        assertEquals(0, r.ai.calls); assertEquals("Moteur local", r.repo.chat.first().last().engine)
    }

    @Test fun protocoleHttpCopilot() = runBlocking {
        val seen = mutableListOf<RecordedRequest>()
        r.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse { seen += request
                return if (request.url.encodedPath == "/beta/copilot/conversations") MockResponse(201, body = """{"id":"abc","status":"active"}""")
                else MockResponse(200, body = """{"id":"abc","messages":[{"text":"question"},{"text":"réponse"}]}""") }
        }
        val c = CopilotChat(r.http); assertEquals("réponse", c.ask(c.open(), "question", listOf("ctx"), "Africa/Casablanca"))
        assertEquals("{}", seen[0].body!!.utf8()); assertEquals("/beta/copilot/conversations/abc/chat", seen[1].url.encodedPath)
        val o = AppJson.parseToJsonElement(seen[1].body!!.utf8()).jsonObject
        assertEquals("Africa/Casablanca", o["locationHint"]!!.jsonObject["timeZone"]!!.jsonPrimitive.content)
        assertFalse(o["contextualResources"]!!.jsonObject["webContext"]!!.jsonObject["isWebEnabled"]!!.jsonPrimitive.boolean)
    }

    @Test fun demonstrationIsoleeEtDeconnexion() = runBlocking {
        seed(); r.repo.sync(SyncReason.MANUAL)
        r.store.update { it.copy(mode = AssistantMode.DEMO) }; r.fake.requests.clear()
        r.repo.sync(SyncReason.APP_START); r.repo.sync(SyncReason.MANUAL)
        val b = r.repo.board.first()
        assertTrue(r.fake.requests.isEmpty()); assertTrue(b.dossiers.all { it.engine == Engine.DEMO }); assertEquals("mail:ao", b.first!!.id)
        assertEquals(2, r.real.mails().size)
        r.repo.eraseRealData()
        assertTrue(r.real.mails().isEmpty() && r.real.dossiers().isEmpty()); assertEquals("", r.repo.rawSettings().myEmail)
    }

    @Test fun configurationMsalEtPermissions() {
        val o = AppJson.parseToJsonElement(MsalAuth.config("id", "tenant", "msauth://p/x%3D")).jsonObject
        assertEquals("SINGLE", o["account_mode"]!!.jsonPrimitive.content); assertFalse(o["logging"]!!.jsonObject["pii_enabled"]!!.jsonPrimitive.boolean)
        assertTrue((Scopes.base(Settings()) + Scopes.COPILOT).none { "Write" in it || "Send" in it })
        assertTrue(MsalAuth.validClientId("11111111-2222-3333-4444-555555555555")); assertFalse(MsalAuth.validTenant("x/../y"))
    }

    @Test fun horairesBriefings() {
        val s = Settings(); fun n(k: BriefingKind, t: String) = Scheduler.next(s.briefings.first { it.kind == k }, s, ZonedDateTime.of(java.time.LocalDateTime.parse(t), ZONE)).toLocalDateTime().toString()
        assertEquals("2026-03-04T07:30", n(BriefingKind.MORNING, "2026-03-04T06:00")); assertEquals("2026-03-09T07:30", n(BriefingKind.MORNING, "2026-03-06T07:30")); assertEquals("2026-03-08T19:00", n(BriefingKind.WEEKLY, "2026-03-04T10:00"))
    }
}
