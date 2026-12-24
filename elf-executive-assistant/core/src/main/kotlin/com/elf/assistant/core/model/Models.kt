package com.elf.assistant.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.Instant

object InstantSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.LONG)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeLong(value.toEpochMilli())
    override fun deserialize(decoder: Decoder): Instant = Instant.ofEpochMilli(decoder.decodeLong())
}
typealias Time = @Serializable(with = InstantSerializer::class) Instant

@Serializable
data class Person(val name: String, val email: String) {
    val display: String get() = name.ifBlank { email.substringBefore('@') }
    fun isSame(other: String) = email.isNotBlank() && email.equals(other, ignoreCase = true)
}

enum class FlagStatus { NONE, FLAGGED, COMPLETE }

/** Email normalisé. [body] est un contenu NON FIABLE : il ne doit jamais piloter l'application. */
@Serializable
data class Mail(
    val id: String,
    val conversationId: String,
    val subject: String,
    val from: Person,
    val to: List<Person> = emptyList(),
    val cc: List<Person> = emptyList(),
    val at: Time,
    val sentByMe: Boolean = false,
    val isRead: Boolean = false,
    val flag: FlagStatus = FlagStatus.NONE,
    val flagDue: Time? = null,
    /** Indicateur positionné par l'expéditeur ; ce n'est PAS une priorité Copilot. */
    val senderImportance: String = "normal",
    val body: String = "",
    /** Faux tant que seul l'aperçu (255 caractères) a été récupéré. */
    val bodyComplete: Boolean = true,
    val webLink: String? = null,
    val hasAttachments: Boolean = false,
    val folder: String = "",
)

@Serializable
data class Meeting(
    val id: String,
    val subject: String,
    val start: Time,
    val end: Time,
    val allDay: Boolean = false,
    val cancelled: Boolean = false,
    val busy: Boolean = true,
    val organizer: Person? = null,
    val attendees: List<Person> = emptyList(),
    val location: String? = null,
    val webLink: String? = null,
)

@Serializable
data class TodoItem(
    val id: String,
    val listId: String,
    val title: String,
    val due: Time? = null,
    val important: Boolean = false,
    val waitingOnOthers: Boolean = false,
    val createdAt: Time,
)

enum class PriorityLevel(val code: String, val label: String, val hint: String) {
    P0("P0", "Critique", "Intervention immédiate nécessaire"),
    P1("P1", "Prioritaire", "À traiter dans la journée"),
    P2("P2", "Important", "À planifier dans les prochains jours"),
    P3("P3", "À déléguer", "Peut être confié à un responsable"),
    P4("P4", "En attente", "Dépend d'un tiers"),
    P5("P5", "Information", "Aucune action immédiate"),
}

enum class ExecutiveRole(val label: String) {
    DECIDE("Décider"), ARBITRATE("Arbitrer"), NEGOTIATE("Négocier"), VALIDATE("Valider"),
    DELEGATE("Déléguer"), CONTROL("Contrôler"), INFORMED("Être informé"),
}

enum class DossierStatus(val label: String) {
    TODO("À traiter"), WAITING("En attente d'un tiers"), TO_CONFIRM("À confirmer"),
    DELEGATED("Délégué"), SNOOZED("Reporté"), DONE("Terminé"), RESOLVED("Résolu"), INFO("Information");

    val isOpen get() = this == TODO || this == WAITING || this == TO_CONFIRM || this == DELEGATED || this == SNOOZED
}

enum class Engine(val label: String) {
    LOCAL("Moteur local"), COPILOT("Microsoft 365 Copilot"), DEMO("Démonstration (données fictives)")
}

/** Critères de classement ; les pondérations (0 à 10) sont modifiables dans les réglages. */
enum class Criterion(val label: String, val reason: String, val default: Int) {
    DEADLINE("Proximité des échéances", "Échéance proche", 9),
    REGULATORY("Risque réglementaire", "Risque réglementaire", 9),
    STOCK("Risque de rupture de stock", "Risque de rupture", 9),
    TENDER("Appels d'offres", "Appel d'offres", 9),
    DIRECTION("Demandes de la Direction Générale", "Demande de la Direction Générale", 8),
    BLOCKING("Décisions bloquantes", "Bloque une équipe ou un partenaire", 8),
    FINANCIAL("Impact financier", "Impact financier évoqué", 7),
    COMMITMENT("Mes engagements personnels", "Vous vous y êtes engagé", 7),
    COMMERCIAL("Impact commercial", "Impact commercial", 6),
    INACTION("Conséquences de l'inaction", "Conséquence annoncée en cas d'inaction", 6),
    SUPPLIER("Engagements fournisseurs", "Fournisseur concerné", 5),
    DELEGATION("Possibilité de déléguer", "Délégable", 5),
}

@Serializable
data class Deadline(
    val at: Time,
    /** Vrai si l'heure figure dans le message ; sinon fin de journée ouvrée supposée. */
    val timeExplicit: Boolean,
    /** Extrait exact du message : preuve que l'échéance n'est pas inventée. */
    val evidence: String,
)

@Serializable
data class Dossier(
    val id: String,
    /** Change dès qu'un élément nouveau apparaît ; sert au cache IA et à la réouverture. */
    val fingerprint: String,
    val title: String,
    val subject: String,
    val level: PriorityLevel,
    val urgency: Int,
    val importance: Int,
    val delegable: Boolean,
    val status: DossierStatus,
    val role: ExecutiveRole,
    val reasons: List<String>,
    val person: Person? = null,
    val deadline: Deadline? = null,
    val estimatedMinutes: Int,
    val department: String? = null,
    val sourceLink: String? = null,
    val recommendation: String,
    val confidence: Int,
    /** Renseigné uniquement si la responsabilité est confirmée dans la matrice. */
    val delegateTo: String? = null,
    val lastActivity: Time,
    val snoozedUntil: Time? = null,
    val engine: Engine = Engine.LOCAL,
    val excerpt: String = "",
    val criteria: List<Criterion> = emptyList(),
    val participants: List<String> = emptyList(),
    val question: String? = null,
    val suspicious: Boolean = false,
    val isSupplier: Boolean = false,
    val isOverdueCommitment: Boolean = false,
) {
    val why: String get() = reasons.take(3).joinToString(" · ")
    val actionable get() = status == DossierStatus.TODO || status == DossierStatus.TO_CONFIRM
    val needsMe get() = actionable && role in PERSONAL_ROLES

    companion object {
        val PERSONAL_ROLES = setOf(ExecutiveRole.DECIDE, ExecutiveRole.ARBITRATE, ExecutiveRole.NEGOTIATE, ExecutiveRole.VALIDATE)
        val ORDER: Comparator<Dossier> = compareBy<Dossier> { it.level.ordinal }
            .thenBy { it.deadline?.at ?: Instant.MAX }
            .thenByDescending { it.urgency + it.importance }
            .thenBy { it.id }
    }
}

enum class ActionType { DONE, SNOOZE, DELEGATED, REOPEN, KEEP_OPEN }

/** Action locale de l'utilisateur ; jamais transmise à Microsoft 365. */
@Serializable
data class UserAction(
    val dossierId: String,
    val type: ActionType,
    val at: Time,
    val until: Time? = null,
    val fingerprint: String = "",
    val delegateTo: String? = null,
)

/** Avis IA validé, réutilisé tant que [fingerprint] et [promptHash] restent inchangés. */
@Serializable
data class AiAssessment(
    val dossierId: String,
    val fingerprint: String,
    val promptHash: Int,
    val level: PriorityLevel? = null,
    val role: ExecutiveRole? = null,
    val title: String? = null,
    val why: String? = null,
    val action: String? = null,
    val minutes: Int? = null,
    val confidence: Int? = null,
    val at: Time,
)

enum class ChangeKind { NEW, RAISED, LOWERED, DEADLINE, RESOLVED, REOPENED, MEETING, INFO }

@Serializable
data class Change(val at: Time, val kind: ChangeKind, val text: String, val dossierId: String? = null)
