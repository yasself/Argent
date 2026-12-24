package com.elf.assistant.core.demo

import com.elf.assistant.core.model.*
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Données ENTIÈREMENT FICTIVES (domaines .example) pour tester sans connexion Microsoft. */
object DemoData {
    val me = Person("Vous", "moi@demo.example")
    private val dg = Person("Direction Générale (fictif)", "dg@demo.example")
    private val salma = Person("Salma Benali", "salma.benali@demo.example")
    private val karim = Person("Karim Idrissi", "karim.idrissi@demo.example")
    private val nadia = Person("Nadia Tazi", "nadia.tazi@demo.example")
    private val omar = Person("Omar Lahlou", "omar.lahlou@demo.example")
    private val chen = Person("Li Chen", "li.chen@novasynth.example")
    private val anna = Person("Anna Keller", "a.keller@helvipharm.example")
    private val raj = Person("Raj Mehta", "raj.mehta@biocore.example")
    private val news = Person("Pharma Weekly", "newsletter@pharmaweekly.example")

    fun settings(base: Settings) = base.copy(
        myEmail = me.email, workDays = (1..7).toSet(), directionEmails = listOf(dg.email),
        collaborators = listOf(
            Collaborator(karim.name, karim.email, "supply", setOf(ExecutiveRole.DELEGATE, ExecutiveRole.VALIDATE), confirmed = true),
            Collaborator(omar.name, omar.email, "marketing", setOf(ExecutiveRole.DELEGATE, ExecutiveRole.VALIDATE), confirmed = true),
            Collaborator(salma.name, salma.email, "tenders", setOf(ExecutiveRole.DELEGATE), confirmed = true),
        ),
    )

    fun mails(anchor: Instant, step: Int, zone: ZoneId): List<Mail> {
        fun ago(h: Double) = anchor.minusSeconds((h * 3600).toLong())
        var n = 0
        fun mail(conv: String, subject: String, from: Person, hoursAgo: Double, body: String, to: List<Person> = listOf(me), cc: List<Person> = emptyList(), read: Boolean = true, flag: FlagStatus = FlagStatus.NONE, att: Boolean = false) =
            Mail("demo-${conv}-${n++}", conv, subject, from, to, cc, ago(hoursAgo), sentByMe = from == me, isRead = read, flag = flag, body = body, hasAttachments = att, folder = "demo")

        val soon = clock(anchor.plusSeconds(3 * 3600 + 1800), anchor, zone)
        val base = listOf(
            mail("nego", "Contrat d'approvisionnement — offre révisée", chen, 20.0, "Dear Sir, please find our revised offer. We can keep the current price if volumes are confirmed. We need your decision by tomorrow 5pm, otherwise we will have to release the production slot.", att = true),
            mail("amm", "Variation AMM — Amoxicilline 500 mg", nadia, 5.0, "Bonjour, le dossier de variation AMM est prêt. J'ai besoin de votre validation avant demain 12h pour le dépôt réglementaire. Sans signature nous ne pouvons pas avancer.", read = false, att = true),
            mail("dg", "Budget développement — nouveaux produits", dg, 26.0, "Bonjour, merci de me transmettre votre arbitrage entre les deux scénarios budgétaires d'ici vendredi.", flag = FlagStatus.FLAGGED),
            mail("stock", "Couverture de stock — Paracétamol", karim, 3.0, "Bonjour, la couverture de stock descend sous le seuil de sécurité. Pouvez-vous me confirmer le lancement de la commande complémentaire ? Livraison à planifier avec la logistique.", read = false),
            mail("visuel", "Campagne automne — choix des visuels", omar, 28.0, "Bonjour, pouvez-vous valider les visuels de la campagne marketing ? Trois propositions en pièce jointe.", att = true),
            mail("licence", "Licensing partnership — term sheet", anna, 96.0, "Dear all, thank you for the constructive call. Looking forward to your comments on the term sheet."),
            mail("licence", "RE: Licensing partnership — term sheet", me, 72.0, "Dear Anna, thank you. Could you share the stability data and the updated royalty table?", to = listOf(anna)),
            mail("api", "Commande principe actif — confirmation de délai", me, 98.0, "Bonjour Raj, pouvez-vous confirmer le lead time et la date d'expédition de notre bon de commande ?", to = listOf(raj)),
            mail("coo", "Projet sérialisation — point d'étape", dg, 22.0, "Pouvez-vous me faire un point sur le projet de sérialisation ?"),
            mail("coo", "RE: Projet sérialisation — point d'étape", me, 20.0, "Bonjour, bien noté. Je vous transmets la note de synthèse d'ici demain 18h.", to = listOf(dg)),
            mail("trans", "Dédouanement lot 24B", karim, 54.0, "Bonjour, le transit est bloqué, que dois-je faire ?"),
            mail("trans", "RE: Dédouanement lot 24B", me, 53.0, "Merci de gérer directement avec le transitaire et de me tenir informé.", to = listOf(karim)),
            mail("client", "Réclamation distributeur — livraison partielle", salma, 30.0, "Bonjour, le distributeur demande un geste commercial. Pouvez-vous me donner votre avis ?"),
            mail("client", "RE: Réclamation distributeur — livraison partielle", me, 29.0, "OK, je regarde.", to = listOf(salma)),
            mail("clos", "Certificat d'analyse manquant", nadia, 40.0, "Bonjour, il manque le certificat d'analyse, pouvez-vous intervenir ?"),
            mail("clos", "RE: Certificat d'analyse manquant", nadia, 22.0, "C'est réglé, le certificat a été reçu. Merci."),
            mail("news", "Actualités du secteur", news, 6.0, "Les actualités de la semaine. Se désabonner.", read = false),
            mail("info", "Compte rendu réunion Supply", karim, 8.0, "Pour information, le compte rendu de la réunion hebdomadaire.", read = false),
        )
        // Chaque actualisation manuelle révèle un événement : la réorganisation de la journée devient visible.
        val events = listOf(
            mail("ao", "Appel d'offres hôpitaux — pièce manquante", salma, 0.05, "Bonjour, l'acheteur exige l'attestation de cautionnement avant $soon, sinon notre soumission sera rejetée. J'ai besoin de votre décision sur le montant de la garantie.", read = false),
            mail("licence", "RE: Licensing partnership — term sheet", anna, 0.05, "Dear Sir, please find attached the stability data and the royalty table.", read = false, att = true),
            mail("nego", "RE: Contrat d'approvisionnement — offre révisée", chen, 0.03, "Good news: the slot is no longer at risk. This point is resolved, thank you.", read = false),
        )
        return base + events.take(step).map { it.copy(at = anchor.plusSeconds(60L * (step.coerceAtMost(3)))) }
    }

    private fun clock(t: Instant, now: Instant, zone: ZoneId): String {
        val z = t.atZone(zone)
        val rounded = z.withMinute(z.minute / 30 * 30)
        val label = "%02dh%02d".format(rounded.hour, rounded.minute)
        return if (z.toLocalDate() == now.atZone(zone).toLocalDate()) label else "demain $label"
    }

    fun meetings(now: Instant, zone: ZoneId): List<Meeting> {
        val today = now.atZone(zone).toLocalDate()
        fun m(id: String, day: Long, h: Int, min: Int, dur: Long, title: String, who: List<Person>, place: String) = today.plusDays(day).atTime(LocalTime.of(h, min)).atZone(zone).toInstant().let {
            Meeting("demo-$id", title, it, it.plus(Duration.ofMinutes(dur)), organizer = me, attendees = who, location = place)
        }
        return listOf(
            m("m1", 0, 11, 0, 45, "Comité Supply Chain — couverture de stock", listOf(karim), "Salle Atlas"),
            m("m2", 0, 15, 0, 60, "Négociation contrat d'approvisionnement", listOf(chen, salma), "Teams"),
            m("m3", 0, 17, 0, 30, "Point réglementaire — variation AMM", listOf(nadia), "Bureau"),
            m("m4", 1, 9, 30, 60, "Revue budget développement", listOf(dg), "Direction"),
            m("m5", 2, 14, 0, 45, "Licensing partnership call", listOf(anna), "Teams"),
        )
    }

    fun todos(now: Instant) = listOf(
        TodoItem("demo-t1", "demo", "Relire le plan de développement à 3 ans", due = now.plusSeconds(4 * 86400L), createdAt = now.minusSeconds(5 * 86400L)),
    )
}
