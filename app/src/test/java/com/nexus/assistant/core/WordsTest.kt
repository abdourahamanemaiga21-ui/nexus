package com.nexus.assistant.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * La détection de mots-clés doit déclencher sur un mot entier, jamais sur une
 * sous-chaîne : « api » dans « rapide », « doc » dans « document », « plan »
 * dans « planning » sont des faux positifs observés en 0.1.6.
 */
class WordsTest {

    @Test
    fun `mot entier - sous chaine rejetee`() {
        assertFalse(Words.contains("c'est rapide", "api"))
        assertFalse(Words.contains("une capitale", "api"))
        assertFalse(Words.contains("je lis ce document", "doc"))
        assertFalse(Words.contains("un planning de trois jours", "plan"))
        assertFalse(Words.contains("la cryptographie progresse", "crypto"))
        assertFalse(Words.contains("l'urgentiste est venu", "urgent"))
    }

    @Test
    fun `mot entier - mot seul accepte`() {
        assertTrue(Words.contains("quelle api utiliser", "api"))
        assertTrue(Words.contains("voici le document demandé", "document"))
        assertTrue(Words.contains("ce plan est clair", "plan"))
    }

    @Test
    fun `accents et casse ignores`() {
        assertTrue(Words.contains("AUTO-Evalue ta réponse", "auto-évalue"))
        assertTrue(Words.contains("auto-évalue ta réponse", "auto-evalue"))
        assertTrue(Words.contains("Il faut VERIFIER le code", "verifier"))
        assertTrue(Words.contains("verifier le code", "vérifier"))
    }

    @Test
    fun `pluriel francais tolere`() {
        assertTrue(Words.contains("ce module a plusieurs couches", "couche"))
        assertTrue(Words.contains("regarde les tests", "test"))
        assertFalse(Words.contains("un plan", "plans"))
    }

    @Test
    fun `expression multi mots fonctionne`() {
        assertTrue(Words.contains("écris un test unitaire s'il te plaît", "test unitaire"))
        assertTrue(Words.contains("quel est l'effet de bord ?", "effet de bord"))
        assertFalse(Words.contains("un test rapide", "test unitaire"))
    }

    @Test
    fun `mot cle vide ou texte vide ne declenche rien`() {
        assertFalse(Words.contains("n'importe quoi", ""))
        assertFalse(Words.contains("", "test"))
    }
}
