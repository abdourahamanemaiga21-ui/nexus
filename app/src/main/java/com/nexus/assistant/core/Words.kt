package com.nexus.assistant.core

import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/**
 * Détection de mots-clés par **mot entier**, partagée par le catalogue de
 * compétences (`SkillCatalog`, `SkillSelector`) et le détecteur d'arnaque
 * (`ScamDetector`). Une seule implémentation : les trois endroits ne peuvent
 * pas diverger.
 *
 * Règles :
 *  - insensible à la casse et aux accents : « auto-évalue » = « auto-evalue » ;
 *  - frontières de mots Unicode : « doc » ne se déclenche pas dans « document »,
 *    « api » ni dans « rapide » ou « capitale », « plan » ni dans « planning » ;
 *  - pluriel français toléré (+s / +x) : « couche » couvre « couches » et
 *    « test » couvre « tests ». Sans cette tolérance, la correspondance par
 *    mots entiers casserait les demandes réelles au pluriel ;
 *  - expression multi-mots acceptée : « test unitaire », « effet de bord ».
 *
 * Pas de sonde : les motifs sont mis en cache ([patterns]).
 */
object Words {

    /** Vrai si [keyword] apparaît dans [text] comme mot (ou expression) entier. */
    fun contains(text: String, keyword: String): Boolean {
        val needle = normalize(keyword)
        if (needle.isEmpty()) return false
        val pattern = patterns.computeIfAbsent(needle) {
            // Frontières Unicode : lettre ou chiffre des deux côtés = refus.
            Regex("""(?<![\p{L}\p{N}])${Regex.escape(it)}(?:s|x)?(?![\p{L}\p{N}])""")
        }
        return pattern.containsMatchIn(normalize(text))
    }

    /** Vrai si l'un des [keywords] apparaît comme mot entier. */
    fun containsAny(text: String, keywords: List<String>): Boolean = keywords.any { contains(text, it) }

    private val patterns = ConcurrentHashMap<String, Regex>()

    private val marks = Regex("""\p{Mn}+""")

    /** Minuscules sans accents : la comparaison ne dépend plus de la saisie. */
    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD).replace(marks, "")
}
