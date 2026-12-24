package com.elf.assistant.core.model

import kotlinx.serialization.Serializable

enum class AssistantMode(val code: String, val label: String) {
    COPILOT("MODE A", "Microsoft 365 Copilot"),
    GRAPH("MODE B", "Microsoft Graph + moteur local"),
    DEMO("MODE C", "Démonstration"),
}

@Serializable
data class Department(
    val id: String,
    val name: String,
    /** Mots recherchés dans les messages (sans accents, minuscules). */
    val keywords: List<String>,
)

/** Une ligne de la matrice de responsabilités. */
@Serializable
data class Collaborator(
    val name: String,
    val email: String,
    val departmentId: String,
    /** Rôles que ce collaborateur peut assumer à ma place. */
    val canHandle: Set<ExecutiveRole> = setOf(ExecutiveRole.DELEGATE),
    val confirmed: Boolean = false,
)

enum class BriefingKind(val label: String, val title: String, val defaultMinute: Int) {
    MORNING("Briefing matinal", "Votre journée", 7 * 60 + 30),
    LATE_MORNING("Réévaluation des priorités", "Priorités réévaluées", 10 * 60 + 30),
    MIDDAY("Point de mi-journée", "Point de mi-journée", 13 * 60),
    AFTERNOON("Réévaluation de l'après-midi", "Votre après-midi", 15 * 60 + 30),
    EVENING("Bilan de journée", "Bilan de journée", 18 * 60),
    WEEKLY("Préparation de la semaine (dimanche)", "Votre semaine", 19 * 60),
}

@Serializable
data class BriefingSlot(val kind: BriefingKind, val minuteOfDay: Int, val enabled: Boolean = true)

enum class ThemeChoice(val label: String) { SYSTEM("Système"), DARK("Sombre OLED"), LIGHT("Clair") }

@Serializable
data class Settings(
    val mode: AssistantMode = AssistantMode.DEMO,
    val onboarded: Boolean = false,
    val clientId: String = "",
    val tenantId: String = "",
    val myEmail: String = "",
    val myName: String = "",
    val zoneId: String = "Africa/Casablanca",
    val windowDays: Int = 14,
    val includeSubfolders: Boolean = true,
    val includeTodo: Boolean = true,
    val workStart: Int = 8 * 60 + 30,
    val workEnd: Int = 18 * 60 + 30,
    val lunchStart: Int = 13 * 60,
    val lunchMinutes: Int = 60,
    /** 1 = lundi … 7 = dimanche. */
    val workDays: Set<Int> = setOf(1, 2, 3, 4, 5),
    val meetingBuffer: Int = 10,
    /** Part maximale du temps libre que le planning peut occuper. */
    val maxLoadPercent: Int = 70,
    val weights: Map<Criterion, Int> = Criterion.entries.associateWith { it.default },
    /** Adresses de la Direction Générale : aucune n'est devinée. */
    val directionEmails: List<String> = emptyList(),
    val departments: List<Department> = DefaultDepartments,
    val collaborators: List<Collaborator> = emptyList(),
    val copilotPrompt: String = DEFAULT_PROMPT,
    val aiMinIntervalMinutes: Int = 60,
    val aiMaxPerDay: Int = 12,
    val briefings: List<BriefingSlot> = BriefingKind.entries.map { BriefingSlot(it, it.defaultMinute) },
    val criticalAlerts: Boolean = true,
    val widgetPrivacy: Boolean = false,
    val widgetOpacity: Int = 100,
    val theme: ThemeChoice = ThemeChoice.DARK,
    val lastSeenAt: Long = 0,
) {
    fun weight(c: Criterion) = weights[c] ?: c.default

    companion object {
        const val DEFAULT_PROMPT =
            "Analyse mes échanges récents. Identifie ce qui exige réellement ma décision, mon arbitrage ou ma validation, " +
                "ce que je peux déléguer, qui attend une réponse de ma part et qui je dois relancer. " +
                "Priorise selon l'impact et l'échéance, pas selon le ton du message. Sois bref et orienté action."
    }
}

val DefaultDepartments = listOf(
    Department("tenders", "Appels d'offres", listOf("appel d'offres", "appels d'offres", "tender", "soumission", "rfp", "cautionnement")),
    Department("regulatory", "Affaires réglementaires", listOf("reglementaire", "regulatory", "amm", "ammps", "variation", "ctd", "enregistrement", "pharmacovigilance", "gmp", "bpf")),
    Department("supply", "Supply Chain", listOf("supply", "stock", "rupture", "stockout", "livraison", "shipment", "logistique", "transit", "dedouanement")),
    Department("purchasing", "Achats", listOf("achat", "achats", "purchase order", "bon de commande", "fournisseur", "supplier", "moq", "devis", "quotation")),
    Department("npd", "Développement de nouveaux produits", listOf("nouveau produit", "new product", "formulation", "bioequivalence", "pipeline produit", "stabilite")),
    Department("bizdev", "Business Development", listOf("licence", "license", "licensing", "partenariat", "partnership", "term sheet", "in-licensing", "due diligence")),
    Department("sales", "Développement commercial", listOf("client", "customer", "ventes", "sales", "grossiste", "distributeur", "distributor")),
    Department("marketing", "Marketing", listOf("marketing", "campagne", "campaign", "visuel", "brochure", "congres")),
)
