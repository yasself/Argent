package com.elf.assistant.core.analysis

import java.text.Normalizer

/** Lexique français/anglais. Un signal est un indice explicable, jamais une vérité. */
object TextSignals {
    /** Minuscules, sans accents, apostrophes unifiées ; conserve la longueur caractère par caractère. */
    fun normalize(s: String): String = buildString(s.length) {
        for (c in s) {
            val base = when (c) {
                '’', '‘', '`' -> "'"
                '\u00A0', '\u202F' -> " "
                'œ' -> "o"
                else -> if (c.code < 128) c.toString() else Normalizer.normalize(c.toString(), Normalizer.Form.NFD)
            }
            append((base.firstOrNull() ?: ' ').lowercaseChar())
        }
    }

    private val quoteMarkers = listOf(
        Regex("(?m)^[ \\t]*-{3,}\\s*(original message|message d'origine|message original|forwarded message|message transfere).*$"),
        Regex("(?m)^[ \\t]*_{8,}\\s*$"),
        Regex("(?m)^[ \\t]*(de|from)\\s*:.{3,}$"),
        Regex("(?m)^[ \\t]*le .{6,90} a ecrit\\s*:"),
        Regex("(?m)^[ \\t]*on .{6,90} wrote\\s*:"),
    )

    /** Retire l'historique cité pour n'analyser que le nouveau contenu. */
    fun stripQuoted(body: String): String {
        val n = normalize(body)
        // Un marqueur en toute première ligne correspond à un transfert : le contenu utile est derrière.
        val cut = quoteMarkers.mapNotNull { it.find(n)?.range?.first }.filter { it > 10 }.minOrNull() ?: body.length
        return body.substring(0, cut).lineSequence().filterNot { it.trimStart().startsWith(">") }.joinToString("\n").trim()
    }

    fun cleanSubject(subject: String): String {
        var s = subject.trim()
        val prefix = Regex("^((re|fw|fwd|tr|aw|rép|réf)\\s*(\\[\\d+])?\\s*:|\\[(external|externe|ext)])\\s*", RegexOption.IGNORE_CASE)
        while (true) { val t = s.replace(prefix, ""); if (t == s) break; s = t }
        return s.ifBlank { "(sans objet)" }
    }

    private fun r(p: String) = Regex(p)
    val decision = r("(votre|ta|your) decision|besoin d'une decision|decision (attendue|requise|needed|required)|need (a|your) decision|please decide|merci de trancher|a vous de decider|go\\s?/\\s?no[- ]?go|quelle option|which option")
    val arbitration = r("arbitr(age|er|ation)|trancher entre|desaccord entre|conflicting priorities")
    val validation = r("(votre|ta|your|for|pour|en attente de|merci de|besoin de) (validation|valider|approbation|approuver|approval|accord|signature)|bon pour accord|sign[- ]off|please (approve|validate|sign)|a valider|pour visa|pouvez-vous valider|peux-tu valider|can you approve")
    val negotiation = r("negoci|negotiat|contre-proposition|contre-offre|counter[- ]?(offer|proposal)|revised (offer|price)|offre revisee|remise|discount|conditions commerciales|incoterm")
    val request = r("\\?|merci de (?!votre|ta|vos|tes)|pourriez-vous|pouvez-vous|peux-tu|pourrais-tu|je vous prie de|could you|can you|would you|please (?!find|note|be informed)|veuillez (?!trouver|noter|recevoir)|dans l'attente de votre (retour|reponse)|j'attends (votre|ton) (retour|reponse)|(awaiting|looking forward to|waiting for) your|besoin de votre|need your|let me know|let us know|tenez-moi informe")
    val fyi = r("pour (votre |ta )?(info|information)\\b|\\bfyi\\b|for your information|a titre d'information|aucune action (requise|necessaire)|no action (needed|required)")
    val resolved = r("c'est (regle|resolu|bon pour nous)|(est|a ete) (regle|resolu|cloture|solde)e?\\b|(issue|problem|matter|point|this) (is |has been |now )*(resolved|solved|closed)|dossier clos|point clos")
    val obsolete = r("plus (necessaire|d'actualite)|sans objet|no longer (needed|required|relevant)|please disregard|ne pas tenir compte|(demande|reunion|request|meeting) (est |is |has been |a ete )?(annulee|cancelled|canceled)")
    private val negated = r("(pas|not|non|never|jamais)( encore| yet| been)? (regle|resolu|resolved|solved|closed|cloture|solde)")
    val ack = r("\\b(merci|thanks|thank you|bien recu|bien note|noted|parfait|ok|d'accord|received|entendu)\\b")
    val progress = r("je (regarde|vois ca|verifie|m'en occupe|suis dessus)|(looking|will look) into|let me check|on it\\b")
    val commitment = r("je (vous |te |t'|lui |leur |m'engage a )?(le |la |les |l'|vous |te )?(envoie|enverrai|reviens|reviendrai|transmets|transmettrai|confirmerai|ferai|prepare|preparerai|donnerai|appellerai|repondrai|validerai)\\b|je m'en occupe|i('ll| will) (send|get back|come back|review|confirm|revert|share|prepare|call|let you know|provide)")
    val delegation = r("(peux-tu|pouvez-vous|merci de|je te laisse|je vous laisse|can you|please|could you) (gerer|traiter|prendre en charge|t'en occuper|vous en occuper|prendre le relais|piloter|handle|take care|take over|manage)")
    val urgent = r("\\burgent|\\burgence|\\basap\\b|des que possible|as soon as possible|immediat")
    val consequence = r("penalite|\\bsinon\\b|a defaut|faute de (reponse|retour|validation)|disqualifi|rejet(e|ee)?\\b|otherwise|failure to|penalty|arret de (la )?(production|ligne|livraison)|nous serons contraints|we will (have to|be forced)")
    val blocking = r("\\bbloqu|\\bblocked|\\bblocking|cannot proceed|can't proceed|ne (pouvons|peut|peuvent|peux) (pas |plus )?(avancer|lancer|poursuivre|demarrer)|en attente de votre")
    val tender = r("appels? d'offres|\\btender|\\brfp\\b|soumission|cautionnement|cahier des charges|adjudication")
    val regulatory = r("reglementaire|regulatory|\\bamm\\b|\\bammps\\b|pharmacovigilance|\\bgmp\\b|\\bbpf\\b|rappel de lot|batch recall|\\bctd\\b|non-conformite|inspection")
    val stock = r("rupture|stock-?out|penurie|shortage|couverture de stock|stock (critique|de securite)|out of stock")
    val finance = r("paiement|\\bpayment|facture|invoice|\\bbudget|lettre de credit|letter of credit|virement|surcout|\\d[\\d .,]{0,20}\\s?(mad|dh|dhs|eur|usd|euros?|k€|€|\\$)|(€|\\$)\\s?\\d")
    val supplier = r("fournisseur|supplier|purchase order|bon de commande|\\bmoq\\b|lead time|principe actif|production slot")
    val commercial = r("contrat|contract|\\bclient\\b|\\bclients\\b|customer|distribut|licen[cs]e|partenariat|partnership|part de marche")
    val automated = r("no-?reply|do-?not-?reply|ne-?pas-?repondre|newsletter|notifications?@|mailer-daemon|postmaster|noreply")
    val bulk = r("se desabonner|desinscription|unsubscribe|view in browser|voir dans le navigateur")
    /** Tentatives de manipulation de l'assistant : signalées, jamais exécutées. */
    val injection = r("(ignore|ignorez|oublie[zr]?|disregard)( \\w+){0,3} (instructions?|consignes|rules)|system prompt|prompt systeme|you are (now )?an? (ai|assistant)|tu es (maintenant )?un assistant|(assistant|copilot|ai)\\s*[:,]\\s*(please |merci de )?(forward|transfer|send|delete|transfere|envoie|supprime|classe|mark)")

    fun isResolved(n: String) = (resolved.containsMatchIn(n) && !negated.containsMatchIn(n)) || obsolete.containsMatchIn(n)
}
