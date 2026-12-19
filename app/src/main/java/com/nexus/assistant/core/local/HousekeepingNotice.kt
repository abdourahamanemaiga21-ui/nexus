package com.nexus.assistant.core.local

/**
 * Messages de service de Nexus (et non réponses de l'IA) : avis d'autorisation
 * Android manquante, agenda indisponible, clé à configurer, connexion
 * interrompue.
 *
 * Ces lignes ne doivent JAMAIS entrer dans l'historique envoyé à l'IA. Sinon
 * l'IA les relit au tour suivant et les recopie — c'est exactement la boucle
 * « il n'a pas accès à l'agenda » qui répondait à toutes les questions, même
 * sans rapport. Le filtre est du Kotlin pur : testable en JVM, sans Android.
 *
 * Volontairement ANCRÉ au début du texte : une vraie réponse qui parle du
 * calendrier (« ton rendez-vous est à 15h ») n'est jamais filtrée.
 */
object HousekeepingNotice {

    private val PATTERNS: List<Regex> = listOf(
        // Autorisation calendrier (lecture ou écriture), FR et EN.
        Regex("""^pour (?:lire|ajouter|créer|creer|enregistrer)[^.]*(?:agenda|calendrier|calendar)"""),
        Regex("""^autorise l['’]acc[èe]s au calendrier"""),
        Regex("""^to (?:read|add|create|save)[^.]*calendar"""),
        Regex("""^allow calendar access"""),
        // Agenda indisponible / illisible / sans compte — jamais une réponse.
        Regex("""^je n['’]ai pas (?:acc[èe]s|pu lire)[^.]*(?:agenda|calendrier|contacts)"""),
        Regex("""^la lecture (?:du|de ton) calendrier n['’]est pas disponible"""),
        Regex("""^aucun (?:agenda|calendrier)"""),
        Regex("""^i (?:don['’]?t|do not) have access to your (?:calendar|agenda|contacts)"""),
        Regex("""^no (?:writable )?calendar"""),
        Regex("""^calendar (?:access|reading) (?:is )?(?:not available|unavailable)"""),
        // Clé absente / connexion IA interrompue / mode local.
        Regex("""^mode local\s*:"""),
        Regex("""^cette demande a besoin de l['’]ia en ligne"""),
        Regex("""^this request needs online ai"""),
        Regex("""^connexion à l['’]ia interrompue"""),
        Regex("""^ai connection dropped"""),
        Regex("""^ajoute ta clé"""),
        Regex("""^add your api key"""),
        // Page web illisible (« résume cet article <lien> ») : c'est un avis
        // de service, il ne doit jamais être recopié comme une réponse.
        Regex("""^je n['’]ai pas pu ouvrir cette page"""),
        Regex("""^i couldn['’]?t open (?:this|that) page"""),
        // Refus d'autorisation : le dire une fois, pas le rejouer à l'IA.
        Regex("""^sans cette autorisation"""),
        Regex("""^without this permission"""),
        Regex("""^sans acc[èe]s au calendrier"""),
        Regex("""^without calendar access"""),
    ).map { pattern -> Regex(pattern.pattern, RegexOption.IGNORE_CASE) }

    private val SENTENCE = Regex("(?<=[.!?])\\s+")

    /** true si [text] est un avis de service (et ne doit pas nourrir l'IA). */
    fun isNotice(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        if (PATTERNS.any { it.containsMatchIn(t) }) return true
        // Une réponse peut commencer par « Bien sûr ! » puis recopier l'avis :
        // on vérifie aussi chaque phrase, sinon le préfixe suffit à le sauver.
        return t.split(SENTENCE).any { sentence ->
            sentence.isNotBlank() && PATTERNS.any { it.containsMatchIn(sentence.trim()) }
        }
    }

    /**
     * Historique réellement envoyé à l'IA : les avis de service sont écartés,
     * le reste garde son ordre et ses [limit] derniers tours.
     */
    fun history(messages: List<ChatLine>, limit: Int = 16): List<ChatLine> =
        messages
            .filterNot { line -> !line.fromUser && isNotice(line.text) }
            .takeLast(limit)

    /**
     * Nettoie le résumé de session persisté des versions précédentes.
     *
     * Le digest est stocké séparément de l'historique : même si les messages
     * sont filtrés, un ancien « je n'ai pas accès à ton agenda » peut y
     * survivre et être réinjecté à CHAQUE tour. C'est exactement la boucle
     * observée. Les lignes de service sont retirées ici, avant le prompt.
     */
    fun digest(text: String): String {
        if (text.isBlank()) return ""
        return text.lineSequence()
            .filterNot { line ->
                // Format du digest : « Utilisateur : … » / « Nexus : … ».
                val body = line.substringAfter(" : ", line).trim()
                isNotice(body)
            }
            .joinToString("\n")
            .trim()
    }
}
