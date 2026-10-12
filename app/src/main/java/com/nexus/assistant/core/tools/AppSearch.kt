package com.nexus.assistant.core.tools

import java.text.Normalizer

/**
 * Recherche d'application par nom, tolérante au langage naturel.
 *
 * Un utilisateur dit « ouvre l'application WhatsApp », « lance l'appli youtube »
 * ou « ouvre wassapp » : le nom réellement installé est rarement donné tel quel.
 * Ce moteur, pur JVM (aucune dépendance Android, testable en JVM), fait donc
 * trois choses :
 *
 *  1. [cleanQuery] retire les mots de remplissage (articles, possessifs,
 *     « application », « appli », « app »...) en ignorant casse et accents ;
 *  2. [rank] compare le nom nettoyé aux noms réellement installés avec une
 *     correspondance approximative (égalité, préfixe, inclusion, mots, puis
 *     distance d'édition) ;
 *  3. [resolve] tranche : un seul candidat net → [Resolution.Best] ; plusieurs
 *     candidats proches → [Resolution.Ambiguous] (on demande de préciser au
 *     lieu d'échouer ou de deviner) ; aucun → [Resolution.None].
 *
 * Aucune décision d'ouverture ici : la passerelle [AppLauncher] reste seule
 * responsable du lancement.
 */
object AppSearch {

    /** Articles, possessifs et mots d'application retirés d'une requête. */
    private val fillerWords: Set<String> = setOf(
        // articles définis / indéfinis
        "l", "le", "la", "les", "un", "une", "des", "du", "de", "d",
        // possessifs
        "mon", "ma", "mes", "ton", "ta", "tes", "son", "sa", "ses",
        "notre", "nos", "votre", "vos", "leur", "leurs",
        // mots génériques d'application
        "application", "applications", "appli", "applis", "app", "apps",
        "logiciel", "logiciels", "programme", "programmes",
        // politesse / bruit de fin de phrase
        "moi", "stp", "svp", "please", "maintenant",
    )

    /** Verbes d'ouverture retirés s'ils survivent au passage de l'appelant. */
    private val openVerbs: Set<String> = setOf(
        "ouvre", "ouvres", "ouvrir", "lance", "lances", "lancer",
        "demarre", "demarres", "demarrer", "open", "launch", "start", "run",
    )

    /** Score maximal : le nom installé est exactement la requête nettoyée. */
    const val SCORE_EXACT = 100

    /** Score minimal pour considérer qu'un nom installé correspond. */
    const val SCORE_MIN = 60

    /** Écart maximal entre les deux meilleurs scores : alors c'est ambigu. */
    const val AMBIGUITY_MARGIN = 8

    /** Un candidat comparé à la requête, avec son score. */
    data class Match(val appName: String, val score: Int)

    /** Verdict de résolution d'une requête d'ouverture d'application. */
    sealed interface Resolution {
        /** Un candidat nettement meilleur : prêt à être lancé. */
        data class Best(val appName: String) : Resolution

        /** Plusieurs candidats proches : on demande lequel au lieu d'échouer. */
        data class Ambiguous(val candidates: List<String>) : Resolution

        /** Aucun nom installé ne ressemble à la requête. */
        data object None : Resolution
    }

    // --- Nettoyage -------------------------------------------------------------

    /**
     * Normalise un texte pour comparaison : minuscules, accents retirés,
     * tout caractère non alphanumérique remplacé par une espace simple.
     * « WhatsApp Business » et « whatsapp business » sont identiques.
     */
    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text.trim().lowercase(), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    /**
     * Retire d'une commande les mots de remplissage autour du nom d'app :
     * « ouvre l'application WhatsApp » → « whatsapp ».
     * Si tout est du remplissage, retourne une chaîne vide (jamais un mot
     * de remplissage seul, qui matcherait n'importe quelle app au hasard).
     */
    fun cleanQuery(raw: String): String {
        val tokens = normalize(raw).split(' ').filter { it.isNotEmpty() }
        val kept = tokens.filter { token ->
            token !in fillerWords && token !in openVerbs
        }
        // « app » fait partie du nom d'une app ? Non : c'est un mot générique.
        // Mais « l' » collé (« l'appli ») a déjà été séparé par normalize().
        return kept.joinToString(" ")
    }

    // --- Score approximatif ------------------------------------------------------

    /**
     * Score de ressemblance entre une requête nettoyée et un nom installé.
     * 0 = rien de commun ; [SCORE_EXACT] = identique (accents/casse ignorés).
     */
    fun score(query: String, candidate: String): Int {
        val q = normalize(query)
        val c = normalize(candidate)
        if (q.isEmpty() || c.isEmpty()) return 0
        if (q == c) return SCORE_EXACT

        val qCompact = q.replace(" ", "")
        val cCompact = c.replace(" ", "")
        if (qCompact == cCompact) return 95

        // Préfixe : « whats » → WhatsApp. Le plus long est le nom installé.
        if (cCompact.startsWith(qCompact)) return 92
        if (qCompact.startsWith(cCompact)) return 88

        // Inclusion : « photos » dans « google photos », « galerie photos ».
        if (cCompact.contains(qCompact)) return 84

        // Tous les mots de la requête se retrouvent dans le nom installé.
        val qWords = q.split(' ')
        val cWords = c.split(' ')
        if (qWords.isNotEmpty() && qWords.all { it in cWords }) return 80
        if (qWords.size > 1 && qWords.all { word -> cWords.any { it.startsWith(word) } }) return 76

        // Tolérance aux fautes de frappe (« wathapp », « wassapp », « crome »).
        val similarity = similarity(qCompact, cCompact)
        return if (similarity >= SIMILARITY_MIN) {
            (SCORE_MIN + (similarity - SIMILARITY_MIN) / (1.0 - SIMILARITY_MIN) * 29).toInt()
        } else {
            0
        }
    }

    /** Seuil de similarité (distance d'édition + bigrammes) en dessous duquel
     *  aucun rapprochement n'est proposé : calibré pour reconnaître les fautes
     *  de frappe courantes sans rapprocher deux apps sans rapport. */
    const val SIMILARITY_MIN = 0.55

    /**
     * Similarité normalisée (0..1) entre deux chaînes : le maximum entre la
     * proximité d'édition (Levenshtein) et le recouvrement de bigrammes
     * (coefficient de Dice). Le second rattrape les lettres interverties que
     * Levenshtein pénalise doublement (« wathapp » / « whatsapp »).
     */
    fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val maxLen = maxOf(a.length, b.length)
        val distance = levenshtein(a, b, maxDistance = maxLen)
        val edit = 1.0 - distance.toDouble() / maxLen
        return maxOf(edit, diceBigrams(a, b)).coerceIn(0.0, 1.0)
    }

    /** Recouvrement de bigrammes (coefficient de Dice) entre deux chaînes. */
    private fun diceBigrams(a: String, b: String): Double {
        if (a.length < 2 || b.length < 2) return if (a == b) 1.0 else 0.0
        val left = (0 until a.length - 1).map { a.substring(it, it + 2) }.toSet()
        val right = (0 until b.length - 1).map { b.substring(it, it + 2) }.toSet()
        return 2.0 * left.intersect(right).size / (left.size + right.size)
    }

    /** Distance de Levenshtein, calculée avec deux lignes seulement. */
    private fun levenshtein(a: String, b: String, maxDistance: Int): Int {
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            var rowMin = current[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    previous[j] + 1,
                    current[j - 1] + 1,
                    previous[j - 1] + cost,
                )
                rowMin = minOf(rowMin, current[j])
            }
            if (rowMin > maxDistance) return maxDistance
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }

    // --- Classement et verdict ----------------------------------------------------

    /**
     * Classe les noms réellement installés par score décroissant, en écartant
     * ceux qui n'atteignent pas [SCORE_MIN]. Les doublons de nom sont fusionnés.
     */
    fun rank(query: String, installedApps: List<String>): List<Match> =
        installedApps
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .map { Match(it, score(query, it)) }
            .filter { it.score >= SCORE_MIN }
            .sortedWith(compareByDescending<Match> { it.score }.thenBy { it.appName.length })

    /**
     * Nettoyage puis verdict complet. Retourne la requête nettoyée (utile pour
     * les messages d'erreur) et la [Resolution] associée.
     */
    fun resolve(rawQuery: String, installedApps: List<String>): Pair<String, Resolution> {
        val query = cleanQuery(rawQuery)
        if (query.isEmpty()) return query to Resolution.None
        return query to decide(rank(query, installedApps))
    }

    /** Tranche entre meilleur score net, ambiguïté et absence de match. */
    fun decide(ranked: List<Match>): Resolution {
        val best = ranked.firstOrNull() ?: return Resolution.None
        if (best.score >= SCORE_EXACT) return Resolution.Best(best.appName)
        val near = ranked.takeWhile { best.score - it.score <= AMBIGUITY_MARGIN }
        return if (near.size > 1) {
            Resolution.Ambiguous(near.map { it.appName })
        } else {
            Resolution.Best(best.appName)
        }
    }

    /** Message utilisateur quand plusieurs applications sont proches. */
    fun clarificationMessage(candidates: List<String>): String {
        val list = candidates.joinToString(", ")
        return "J'ai trouvé plusieurs applications proches : $list. Laquelle veux-tu que j'ouvre ? " +
            "Réponds par exemple « ouvre ${candidates.first()} »."
    }
}
