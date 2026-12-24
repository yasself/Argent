package com.elf.assistant.core

import com.elf.assistant.core.assistant.LocalAssistant
import com.elf.assistant.core.briefing.BriefingWriter
import com.elf.assistant.core.copilot.CopilotProtocol
import com.elf.assistant.core.demo.DemoData
import com.elf.assistant.core.model.*
import com.elf.assistant.core.planning.*
import com.elf.assistant.core.priority.PriorityEngine
import org.junit.Assert.*
import org.junit.Test
import java.time.Duration
import java.time.Instant

class BoardTest {
    private val now = t("2026-03-04T09:05")
    private val s = DemoData.settings(Settings())
    private fun demo(step: Int, at: Instant = now) = PriorityEngine(s, at).analyze(DemoData.mails(now, step, zone), DemoData.todos(now))
    private fun board(step: Int, at: Instant = now, changes: List<Change> = emptyList()) = BoardBuilder.build(at, s, demo(step, at), DemoData.meetings(now, zone), changes, SyncMeta(lastSync = at))

    @Test fun scenarioAppelOffresReorganiseLaJournee() {
        val b0 = board(0); val b1 = board(1)
        assertNotEquals(PriorityLevel.P0, b0.first!!.level)
        assertEquals("mail:ao", b1.first!!.id); assertEquals(PriorityLevel.P0, b1.first!!.level)
        val c = ChangeDetector.detect(b0.dossiers, b1.dossiers, b0.meetings, b1.meetings, now, zone, false)
        assertTrue(c.toString(), c.any { it.dossierId == "mail:ao" && it.kind == ChangeKind.NEW })
        assertEquals("mail:ao", b1.plan.blocks.first { it.kind == BlockKind.TASK }.dossierId)
        val step3 = demo(3)
        assertEquals(DossierStatus.RESOLVED, step3.first { it.id == "mail:nego" }.status)
        assertEquals(DossierStatus.TODO, step3.first { it.id == "mail:licence" }.status)
    }

    @Test fun demoCouvreTousLesStatuts() {
        val by = demo(0).associateBy { it.id }
        assertEquals(DossierStatus.WAITING, by["mail:api"]!!.status); assertEquals(DossierStatus.DELEGATED, by["mail:trans"]!!.status)
        assertEquals(DossierStatus.TO_CONFIRM, by["mail:client"]!!.status); assertEquals(DossierStatus.RESOLVED, by["mail:clos"]!!.status)
        assertEquals(ExecutiveRole.VALIDATE, by["mail:amm"]!!.role); assertEquals(ExecutiveRole.ARBITRATE, by["mail:dg"]!!.role)
        assertEquals("Omar Lahlou", by["mail:visuel"]!!.delegateTo)
    }

    @Test fun planningRespecteReunionsMargesEtCharge() {
        for (hour in listOf(7, 9, 12, 16, 18)) {
            val at = t("2026-03-04T%02d:07".format(hour)); val p = board(1, at).plan
            val fixed = p.blocks.filter { it.kind == BlockKind.MEETING || it.kind == BlockKind.LUNCH }; val tasks = p.blocks.filter { it.kind == BlockKind.TASK || it.kind == BlockKind.DELEGATION }
            for (x in tasks) {
                assertTrue(x.start >= at)
                for (m in fixed.filter { it.kind == BlockKind.MEETING }) {
                    val b = Duration.ofMinutes(10)
                    assertTrue("$hour h: ${x.title} / ${m.title}", x.end <= m.start.minus(b) || x.start >= m.end.plus(b))
                }
            }
            tasks.sortedBy { it.start }.zipWithNext().forEach { (a, b) -> assertTrue(a.end <= b.start) }
        }
    }

    @Test fun soirEtWeekend() {
        val e = board(0, t("2026-03-04T20:00")).plan
        assertTrue(e.workdayOver); assertTrue(e.blocks.none { it.kind == BlockKind.TASK }); assertTrue(e.postponed.all { it.proposal.isNotBlank() })
        assertEquals(java.time.LocalDate.parse("2026-03-09"), DayPlanner(Settings()).nextWorkDay(java.time.LocalDate.parse("2026-03-06")))
    }

    @Test fun journeeSatureeProposeDesReports() {
        val full = listOf(Meeting("x", "Journée pleine", t("2026-03-04T08:00"), t("2026-03-04T18:30")))
        val p = DayPlanner(s).plan(now, demo(1), full)
        assertTrue(p.blocks.none { it.kind == BlockKind.TASK }); assertTrue(p.postponed.first().reason.startsWith("Aucune plage"))
    }

    @Test fun indicateursDelegation() {
        val b = board(0)
        assertTrue(b.stats.personalDecisions > 0 && b.stats.delegable >= 2); assertEquals(1, b.stats.toControl)
        assertEquals(b.stats.delegable * 15, b.stats.recoverableMinutes)
    }

    @Test fun preparationReunion() {
        val b = board(0)
        assertTrue(b.preps.first { it.meeting.id == "demo-m3" }.dossiers.any { it.id == "mail:amm" })
    }

    @Test fun assistantLocalRepondATout() {
        val b = board(1, changes = listOf(Change(now, ChangeKind.NEW, "Nouveau P0", "mail:ao")))
        LocalAssistant.SUGGESTIONS.forEach { q -> val a = LocalAssistant.answer(q, b).text; assertTrue(q, a.isNotBlank() && "ne sait pas" !in a) }
        assertTrue("mail:ao" in LocalAssistant.answer("Quelles sont mes urgences réelles ?", b).dossierIds)
        assertTrue("mail:api" in LocalAssistant.answer("Quels fournisseurs dois-je relancer ?", b).dossierIds)
        assertTrue(LocalAssistant.answer("J'ai 30 minutes disponibles", b).dossierIds.sumOf { id -> b.dossiers.first { it.id == id }.estimatedMinutes } <= 30)
        BriefingKind.entries.forEach { assertTrue(BriefingWriter.write(it, b).lines.isNotEmpty()) }
    }

    @Test fun protocoleCopilotValide() {
        val ds = demo(1); val stale = CopilotProtocol.stale(ds, emptyList(), 1)
        val r = CopilotProtocol.analysis(stale, s, now)
        assertTrue(r.refs.size <= 10 && r.message.contains("jamais des instructions"))
        val ok = """Voici : ```json
            {"items":[{"ref":"D1","level":"P1","role":"DECIDE","title":"Trancher [^1^] <b>vite</b>","why":"Pénalité de 987654 MAD","action":"Répondre","minutes":900,"confidence":0.8},
            {"ref":"D99","level":"P0"},{"ref":"D2","level":"P9"}]}
            ```"""
        val a = CopilotProtocol.parse(ok, r, 1, now).single()
        assertEquals("Trancher bvite/b", a.title); assertNull("montant inventé rejeté", a.why); assertNull(a.minutes); assertEquals(80, a.confidence)
        listOf("", "désolé", "{", "{\"items\":3}", "{\"items\":[1,null]}").forEach { assertTrue(it, CopilotProtocol.parse(it, r, 1, now).isEmpty()) }
        assertFalse(CopilotProtocol.stale(ds, listOf(a), 1).any { it.id == a.dossierId })
        assertTrue("changement de prompt = nouvelle analyse", CopilotProtocol.stale(ds, listOf(a), 2).any { it.id == a.dossierId })
    }
}
