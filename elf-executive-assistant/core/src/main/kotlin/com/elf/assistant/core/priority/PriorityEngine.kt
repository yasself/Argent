package com.elf.assistant.core.priority

import com.elf.assistant.core.analysis.DeadlineExtractor
import com.elf.assistant.core.analysis.TextSignals
import com.elf.assistant.core.model.*
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.roundToInt

/** Moteur local, déterministe et explicable. Toute conclusion est rattachée à un critère affiché. */
class PriorityEngine(private val s: Settings, private val now: Instant) {
    private val zone = ZoneId.of(s.zoneId)
    private val deadlines = DeadlineExtractor(zone, LocalTime.MIN.plusMinutes(minOf(s.workEnd, 1439).toLong()))

    fun analyze(
        mails: List<Mail>,
        todos: List<TodoItem> = emptyList(),
        actions: List<UserAction> = emptyList(),
        ai: List<AiAssessment> = emptyList(),
    ): List<Dossier> {
        val base = dedupe(mails.groupBy { it.conversationId }.values.mapNotNull(::fromConversation)) + todos.map(::fromTodo)
        val byAction = actions.groupBy { it.dossierId }.mapValues { (_, v) -> v.maxBy { it.at } }
        val promptHash = s.copilotPrompt.hashCode()
        val byAi = if (s.mode == AssistantMode.COPILOT) ai.filter { it.promptHash == promptHash }.associateBy { it.dossierId } else emptyMap()
        return base.map { d ->
            val assessed = byAi[d.id]?.takeIf { it.fingerprint == d.fingerprint }?.let { merge(d, it) } ?: d
            applyAction(assessed, byAction[d.id])
        }.sortedWith(Dossier.ORDER)
    }

    // --- Conversations -------------------------------------------------------------------------

    private class Read(val mail: Mail, val text: String) {
        val n = TextSignals.normalize(text)
        val requests = TextSignals.request.containsMatchIn(n) || TextSignals.decision.containsMatchIn(n) ||
            TextSignals.validation.containsMatchIn(n) || TextSignals.arbitration.containsMatchIn(n)
        val ackOnly = text.length < 140 && !requests && TextSignals.ack.containsMatchIn(n)
    }

    private fun fromConversation(raw: List<Mail>): Dossier? {
        val thread = raw.distinctBy { it.id }.sortedBy { it.at }.map { Read(it, TextSignals.stripQuoted(it.body)) }
        val last = thread.lastOrNull() ?: return null
        val lastIn = thread.lastOrNull { !it.mail.sentByMe }
        val lastOut = thread.lastOrNull { it.mail.sentByMe }
        val subject = TextSignals.cleanSubject(last.mail.subject)
        val flagged = thread.any { it.mail.flag == FlagStatus.FLAGGED }
        val flagDone = !flagged && thread.any { it.mail.flag == FlagStatus.COMPLETE }
        val automated = lastIn != null && lastOut == null &&
            (TextSignals.automated.containsMatchIn(TextSignals.normalize(lastIn.mail.from.email)) || TextSignals.bulk.containsMatchIn(lastIn.n))
        // Ni en À ni en Cc : alias ou liste de diffusion, traité comme direct plutôt que perdu.
        val direct = lastIn != null && (s.myEmail.isBlank() || lastIn.mail.to.any { it.isSame(s.myEmail) } || lastIn.mail.cc.none { it.isSame(s.myEmail) })

        var question: String? = null
        var committed = false
        var status: DossierStatus
        var confidence: Int
        when {
            flagDone -> { status = DossierStatus.RESOLVED; confidence = 90 }
            last.mail.sentByMe -> when {
                TextSignals.isResolved(last.n) -> { status = DossierStatus.RESOLVED; confidence = 85 }
                TextSignals.delegation.containsMatchIn(last.n) -> { status = DossierStatus.DELEGATED; confidence = 75 }
                TextSignals.commitment.containsMatchIn(last.n) -> { status = DossierStatus.TODO; confidence = 75; committed = true }
                last.requests -> { status = DossierStatus.WAITING; confidence = 80 }
                lastIn?.requests == true && (last.ackOnly || last.text.length < 40 || TextSignals.progress.containsMatchIn(last.n)) -> {
                    status = DossierStatus.TO_CONFIRM; confidence = 45
                    question = "Votre dernière réponse est brève : ce dossier est-il réellement traité ?"
                }
                else -> { status = DossierStatus.RESOLVED; confidence = 65 }
            }
            TextSignals.isResolved(last.n) -> { status = DossierStatus.RESOLVED; confidence = 80 }
            automated -> { status = DossierStatus.INFO; confidence = 90 }
            last.ackOnly && lastOut != null ->
                if (TextSignals.commitment.containsMatchIn(lastOut.n)) {
                    status = DossierStatus.TO_CONFIRM; confidence = 50; committed = true
                    question = "Votre interlocuteur a accusé réception : votre engagement est-il tenu ?"
                } else { status = DossierStatus.RESOLVED; confidence = 65 }
            TextSignals.fyi.containsMatchIn(last.n) && !strongAsk(last.n) -> { status = DossierStatus.INFO; confidence = 80 }
            last.requests && direct -> { status = DossierStatus.TODO; confidence = 80 }
            last.requests -> { status = DossierStatus.INFO; confidence = 60 } // en copie : la demande vise quelqu'un d'autre
            lastOut?.requests == true -> { status = DossierStatus.TODO; confidence = 60 } // réponse reçue, à examiner
            else -> { status = DossierStatus.INFO; confidence = if (last.mail.bodyComplete) 65 else 45 }
        }
        if (flagged && !status.isOpen) { status = DossierStatus.TODO; confidence = 70 }
        if (last.mail.sentByMe && lastIn == null && status == DossierStatus.RESOLVED) return null

        val criteria = linkedSetOf<Criterion>()
        val significant = (listOfNotNull(lastIn, lastOut).map { it.n } + TextSignals.normalize(subject)).joinToString("\n")
        val fromDirection = lastIn != null && s.directionEmails.any { lastIn.mail.from.isSame(it.trim()) }
        if (fromDirection) criteria += Criterion.DIRECTION
        if (committed) criteria += Criterion.COMMITMENT
        fun test(r: Regex, c: Criterion) { if (r.containsMatchIn(significant)) criteria += c }
        test(TextSignals.tender, Criterion.TENDER); test(TextSignals.regulatory, Criterion.REGULATORY)
        test(TextSignals.stock, Criterion.STOCK); test(TextSignals.blocking, Criterion.BLOCKING)
        test(TextSignals.consequence, Criterion.INACTION); test(TextSignals.finance, Criterion.FINANCIAL)
        test(TextSignals.supplier, Criterion.SUPPLIER); test(TextSignals.commercial, Criterion.COMMERCIAL)

        // Une échéance n'est retenue que si le dossier reste ouvert ; la plus récente formulation prévaut.
        val deadline = if (!status.isOpen) null else thread.asReversed()
            .filter { !committed || it.mail.sentByMe || lastOut == null }
            .firstNotNullOfOrNull { deadlines.extract(it.text, it.mail.at) }
            ?: raw.mapNotNull { it.flagDue }.minOrNull()?.let { Deadline(it, false, "Indicateur de suivi Outlook") }

        val department = departmentOf(significant)
        val person = when {
            status == DossierStatus.WAITING || status == DossierStatus.DELEGATED || committed -> last.mail.to.firstOrNull() ?: lastIn?.mail?.from
            else -> lastIn?.mail?.from ?: last.mail.to.firstOrNull()
        }
        return assemble(
            id = "mail:" + last.mail.conversationId, fingerprint = "${last.mail.id}#${thread.size}#$flagged#${last.mail.bodyComplete}",
            subject = subject, status = status, confidence = confidence, criteria = criteria, deadline = deadline, flagged = flagged,
            asks = lastIn?.n.orEmpty(), department = department, person = person, fromDirection = fromDirection, committed = committed,
            lastActivity = last.mail.at, link = (lastIn ?: last).mail.webLink ?: last.mail.webLink,
            excerpt = last.text.replace(Regex("\\s+"), " ").take(280), heavy = last.mail.hasAttachments || last.text.length > 1500,
            participants = raw.flatMap { it.to + it.cc + it.from }.map { it.email.lowercase() }.distinct().filter { it != s.myEmail.lowercase() },
            question = question, suspicious = thread.any { !it.mail.sentByMe && TextSignals.injection.containsMatchIn(it.n) },
            urgentWord = lastIn != null && TextSignals.urgent.containsMatchIn(lastIn.n), replyReceived = lastOut?.requests == true && !last.requests && !last.mail.sentByMe,
        )
    }

    private fun strongAsk(n: String) = TextSignals.decision.containsMatchIn(n) || TextSignals.validation.containsMatchIn(n) || TextSignals.blocking.containsMatchIn(n)

    private fun fromTodo(t: TodoItem): Dossier {
        val n = TextSignals.normalize(t.title)
        val criteria = linkedSetOf<Criterion>()
        listOf(
            TextSignals.tender to Criterion.TENDER, TextSignals.regulatory to Criterion.REGULATORY, TextSignals.stock to Criterion.STOCK,
            TextSignals.finance to Criterion.FINANCIAL, TextSignals.supplier to Criterion.SUPPLIER,
        ).forEach { (r, c) -> if (r.containsMatchIn(n)) criteria += c }
        return assemble(
            id = "todo:" + t.id, fingerprint = "${t.title.hashCode()}#${t.due?.epochSecond}#${t.waitingOnOthers}", subject = t.title,
            status = if (t.waitingOnOthers) DossierStatus.WAITING else DossierStatus.TODO, confidence = 90, criteria = criteria,
            deadline = t.due?.let { Deadline(it, false, "Échéance Microsoft To Do") }, flagged = t.important, asks = n, department = departmentOf(n),
            person = null, fromDirection = false, committed = false, lastActivity = t.createdAt, link = null, excerpt = "Tâche Microsoft To Do",
            heavy = false, participants = emptyList(), question = null, suspicious = false, urgentWord = false, replyReceived = false,
        )
    }

    // --- Notation ------------------------------------------------------------------------------

    private fun assemble(
        id: String, fingerprint: String, subject: String, status: DossierStatus, confidence: Int, criteria: LinkedHashSet<Criterion>,
        deadline: Deadline?, flagged: Boolean, asks: String, department: Department?, person: Person?, fromDirection: Boolean, committed: Boolean,
        lastActivity: Instant, link: String?, excerpt: String, heavy: Boolean, participants: List<String>, question: String?,
        suspicious: Boolean, urgentWord: Boolean, replyReceived: Boolean,
    ): Dossier {
        val sum = criteria.sumOf { s.weight(it) }
        val importance = (100 * (1 - exp(-sum / 12.0))).roundToInt()
        val urgency = urgency(status, deadline, flagged, urgentWord, lastActivity)
        val natural = when {
            status == DossierStatus.INFO || status == DossierStatus.RESOLVED -> ExecutiveRole.INFORMED
            status == DossierStatus.WAITING || status == DossierStatus.DELEGATED -> ExecutiveRole.CONTROL
            TextSignals.arbitration.containsMatchIn(asks) -> ExecutiveRole.ARBITRATE
            TextSignals.decision.containsMatchIn(asks) -> ExecutiveRole.DECIDE
            TextSignals.validation.containsMatchIn(asks) -> ExecutiveRole.VALIDATE
            TextSignals.negotiation.containsMatchIn(asks) -> ExecutiveRole.NEGOTIATE
            // Un engagement personnel ou une demande de la DG ne se délègue pas par défaut.
            committed || fromDirection -> ExecutiveRole.DECIDE
            department != null -> ExecutiveRole.DELEGATE
            else -> ExecutiveRole.DECIDE
        }
        val owner = department?.let { dep ->
            s.collaborators.firstOrNull { it.confirmed && it.departmentId == dep.id && natural in it.canHandle }
        }
        val active = status == DossierStatus.TODO || status == DossierStatus.TO_CONFIRM
        val delegable = active && !committed && !fromDirection && s.weight(Criterion.DELEGATION) > 0 &&
            (natural == ExecutiveRole.DELEGATE || owner != null)
        val role = if (delegable) ExecutiveRole.DELEGATE else natural
        val level = level(status, urgency, importance, delegable)
        val reasons = buildList {
            if (suspicious) add("Contenu suspect : tente de piloter l'assistant")
            deadline?.let { add(Phrases.deadline(it, now, zone)) }
            if (committed) add(Criterion.COMMITMENT.reason)
            criteria.filter { it != Criterion.COMMITMENT }.sortedByDescending { s.weight(it) }.forEach { add(it.reason) }
            if (status == DossierStatus.WAITING) add(Phrases.silence(lastActivity, now))
            if (replyReceived) add("Réponse reçue à votre demande")
            if (flagged) add(if (id.startsWith("todo:")) "Marquée importante dans To Do" else "Indicateur de suivi Outlook")
            if (isEmpty() && active) add(if (id.startsWith("todo:")) "Tâche ouverte" else "Attend votre réponse")
            if (isEmpty()) add("Aucune action détectée")
        }
        return Dossier(
            id = id, fingerprint = fingerprint, title = title(status, role, natural, subject, committed, replyReceived, person), subject = subject, level = level,
            urgency = urgency, importance = importance, delegable = delegable, status = status, role = role, reasons = reasons, person = person,
            deadline = deadline, estimatedMinutes = minutes(role, criteria, heavy), department = department?.name, sourceLink = link,
            recommendation = recommend(status, role, natural, owner, deadline, person, replyReceived), confidence = confidence, delegateTo = owner?.name?.takeIf { delegable },
            lastActivity = lastActivity, engine = if (s.mode == AssistantMode.DEMO) Engine.DEMO else Engine.LOCAL, excerpt = excerpt,
            criteria = criteria.toList(), participants = participants, question = question, suspicious = suspicious,
            isSupplier = Criterion.SUPPLIER in criteria, isOverdueCommitment = committed && deadline != null && deadline.at < now,
        )
    }

    private fun urgency(status: DossierStatus, deadline: Deadline?, flagged: Boolean, urgentWord: Boolean, last: Instant): Int {
        if (status == DossierStatus.INFO || status == DossierStatus.RESOLVED) return 0
        val days = Duration.between(last, now).toDays().toInt().coerceAtLeast(0)
        val byDeadline = deadline?.let {
            val h = Duration.between(now, it.at).toMinutes() / 60.0
            val sameDay = it.at.atZone(zone).toLocalDate() == now.atZone(zone).toLocalDate()
            when { h < 0 -> 95; h <= 4 -> 95; sameDay -> 82; h <= 36 -> 62; h <= 72 -> 48; h <= 168 -> 30; else -> 15 }
        } ?: 0
        val weighted = byDeadline * (0.4 + 0.6 * s.weight(Criterion.DEADLINE) / Criterion.DEADLINE.default)
        // Le mot « urgent » est une affirmation de l'expéditeur : il ne suffit jamais à créer une urgence.
        val soft = (if (urgentWord) 20 else 0) + (if (flagged) 15 else 0) + minOf(days * if (status == DossierStatus.WAITING) 20 else 6, 60)
        return maxOf(weighted, soft.toDouble()).plus(if (weighted > 0) minOf(soft, 5) else 0).roundToInt().coerceIn(0, 100)
    }

    private fun level(status: DossierStatus, urgency: Int, importance: Int, delegable: Boolean) = when (status) {
        DossierStatus.INFO, DossierStatus.RESOLVED, DossierStatus.DONE -> PriorityLevel.P5
        DossierStatus.WAITING -> PriorityLevel.P4
        else -> when {
            urgency >= 90 && importance >= 45 -> PriorityLevel.P0 // y compris délégable : la délégation reste critique
            status == DossierStatus.DELEGATED -> PriorityLevel.P4
            delegable -> PriorityLevel.P3
            urgency >= 78 || (urgency >= 45 && importance >= 60) || importance >= 85 -> PriorityLevel.P1
            else -> PriorityLevel.P2
        }
    }

    private fun minutes(role: ExecutiveRole, criteria: Set<Criterion>, heavy: Boolean): Int {
        val base = when (role) {
            ExecutiveRole.DECIDE -> 15; ExecutiveRole.ARBITRATE -> 20; ExecutiveRole.NEGOTIATE -> 45; ExecutiveRole.VALIDATE -> 10
            ExecutiveRole.DELEGATE -> 5; ExecutiveRole.CONTROL -> 5; ExecutiveRole.INFORMED -> 2
        }
        if (role == ExecutiveRole.DELEGATE || role == ExecutiveRole.CONTROL || role == ExecutiveRole.INFORMED) return base
        return base + (if (heavy) 10 else 0) + (if (Criterion.TENDER in criteria || Criterion.REGULATORY in criteria) 10 else 0)
    }

    private fun title(status: DossierStatus, role: ExecutiveRole, natural: ExecutiveRole, subject: String, committed: Boolean, reply: Boolean, p: Person?): String = when {
        status == DossierStatus.WAITING -> "Relancer ${p?.display ?: "le contact"} : $subject"
        status == DossierStatus.DELEGATED -> "Contrôler : $subject"
        status == DossierStatus.INFO || status == DossierStatus.RESOLVED -> subject
        committed -> "Tenir votre engagement : $subject"
        reply -> "Examiner la réponse : $subject"
        role == ExecutiveRole.DECIDE && !subject.startsWith("Décider") -> if (natural == ExecutiveRole.DECIDE && p == null) subject else "Décider : $subject"
        else -> "${role.label} : $subject"
    }

    private fun recommend(status: DossierStatus, role: ExecutiveRole, natural: ExecutiveRole, owner: Collaborator?, dl: Deadline?, p: Person?, reply: Boolean): String {
        val who = p?.display ?: "votre interlocuteur"
        return when {
            status == DossierStatus.TO_CONFIRM -> "Confirmez si le dossier est clos ; à défaut il reste suivi."
            status == DossierStatus.WAITING -> "Relancez $who si aucun retour n'est attendu sous peu."
            status == DossierStatus.DELEGATED -> "Vérifiez l'avancement auprès de $who."
            !status.isOpen -> "Aucune action nécessaire."
            role == ExecutiveRole.DELEGATE && owner != null -> "Confiez ce point à ${owner.name}" + (dl?.let { " avec l'échéance " + Phrases.shortTime(it.at, now, zone) } ?: "") + "."
            role == ExecutiveRole.DELEGATE -> "Délégable : aucun responsable confirmé pour ce département (Réglages › Matrice)."
            reply -> "Lisez la réponse de $who et décidez de la suite."
            natural == ExecutiveRole.VALIDATE -> "Vérifiez le point clé, puis validez ou refusez par écrit à $who."
            natural == ExecutiveRole.NEGOTIATE -> "Fixez votre limite et votre contrepartie avant de répondre à $who."
            natural == ExecutiveRole.ARBITRATE -> "Tranchez et communiquez l'arbitrage aux équipes concernées."
            else -> "Donnez une réponse claire à $who."
        }
    }

    private fun departmentOf(n: String): Department? = s.departments
        .map { d -> d to d.keywords.count { k -> k.isNotBlank() && Regex("(?<![a-z])" + Regex.escape(TextSignals.normalize(k)) + "(?![a-z])").containsMatchIn(n) } }
        .filter { it.second > 0 }.maxByOrNull { it.second }?.first

    /** Même objet et même interlocuteur dans deux fils ouverts : on conserve le plus récent. */
    private fun dedupe(all: List<Dossier>): List<Dossier> = all.sortedByDescending { it.lastActivity }
        .distinctBy { if (it.status.isOpen && it.subject != "(sans objet)" && it.person != null) "${TextSignals.normalize(it.subject)}|${it.person.email.lowercase()}|${it.status}" else it.id }

    // --- Avis IA et actions locales --------------------------------------------------------------

    private fun merge(d: Dossier, a: AiAssessment): Dossier {
        if (!d.status.isOpen && a.level == null) return d
        // Garde-fou : l'IA ne peut pas enterrer un dossier critique dont l'échéance est prouvée.
        val level = a.level?.let { if (d.level == PriorityLevel.P0 && it.ordinal > PriorityLevel.P1.ordinal) PriorityLevel.P1 else it } ?: d.level
        val role = a.role ?: d.role
        val keepOwner = role == ExecutiveRole.DELEGATE
        return d.copy(
            level = level, role = role, title = a.title ?: d.title, reasons = listOfNotNull(a.why) + d.reasons.filter { it != a.why },
            recommendation = a.action ?: d.recommendation, estimatedMinutes = a.minutes ?: d.estimatedMinutes, confidence = a.confidence ?: d.confidence,
            delegable = keepOwner, delegateTo = d.delegateTo.takeIf { keepOwner }, engine = Engine.COPILOT,
            status = if (d.status == DossierStatus.INFO && level.ordinal <= PriorityLevel.P2.ordinal) DossierStatus.TODO else d.status,
        )
    }

    private fun applyAction(d: Dossier, a: UserAction?): Dossier {
        a ?: return d
        // Un nouvel élément (empreinte différente et activité postérieure) justifie seul une réouverture.
        val newer = a.fingerprint != d.fingerprint && d.lastActivity > a.at
        return when (a.type) {
            ActionType.DONE -> if (newer && d.status.isOpen) d.copy(reasons = listOf("Rouvert : nouvel élément reçu") + d.reasons) else d.copy(status = DossierStatus.DONE, level = PriorityLevel.P5)
            ActionType.SNOOZE -> if (!newer && a.until != null && a.until > now) d.copy(status = DossierStatus.SNOOZED, snoozedUntil = a.until) else d
            ActionType.DELEGATED -> if (newer || !d.status.isOpen) d else d.copy(
                status = DossierStatus.DELEGATED, role = ExecutiveRole.CONTROL, title = "Contrôler : ${d.subject}", delegateTo = a.delegateTo ?: d.delegateTo,
                level = if (d.level == PriorityLevel.P0) PriorityLevel.P0 else PriorityLevel.P4, estimatedMinutes = 5,
                recommendation = "Vérifiez l'avancement" + (a.delegateTo?.let { " auprès de $it" } ?: "") + ".",
            )
            ActionType.REOPEN, ActionType.KEEP_OPEN -> if (d.status.isOpen && d.status != DossierStatus.TO_CONFIRM) d else {
                val lvl = level(DossierStatus.TODO, maxOf(d.urgency, 50), d.importance, false)
                d.copy(status = DossierStatus.TODO, level = lvl, question = null, confidence = 100, role = if (d.role == ExecutiveRole.INFORMED) ExecutiveRole.DECIDE else d.role)
            }
        }
    }
}
