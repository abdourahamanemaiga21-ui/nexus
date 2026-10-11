package com.nexus.assistant.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityPolicyTest {

    private val policy = SecurityPolicy()

    @Test
    fun safeActionsAreClassifiedSafe() {
        assertEquals(SecurityPolicy.RiskLevel.SAFE, policy.classify("search", "meteo dakar").level)
        assertEquals(SecurityPolicy.RiskLevel.SAFE, policy.classify("open_app", "YouTube").level)
        assertEquals(SecurityPolicy.RiskLevel.SAFE, policy.classify("read_screen").level)
    }

    @Test
    fun sensitiveActionsRequireConfirmation() {
        assertEquals(SecurityPolicy.RiskLevel.CONFIRM, policy.classify("call", "+221770000000").level)
        assertEquals(SecurityPolicy.RiskLevel.CONFIRM, policy.classify("sms", "077 000").level)
        assertEquals(SecurityPolicy.RiskLevel.CONFIRM, policy.classify("tap", "Envoyer").level)
        assertEquals(SecurityPolicy.RiskLevel.CONFIRM, policy.classify("home").level)
    }

    @Test
    fun forbiddenActionsAreNeverAllowed() {
        assertEquals(SecurityPolicy.RiskLevel.FORBIDDEN, policy.classify("factory_reset").level)
        assertEquals(SecurityPolicy.RiskLevel.FORBIDDEN, policy.classify("payment").level)
    }

    @Test
    fun sensitiveArgumentRaisesRiskEvenForSafeTool() {
        assertEquals(
            SecurityPolicy.RiskLevel.CONFIRM,
            policy.classify("note", "supprimer tous les fichiers").level,
        )
    }

    @Test
    fun disabledConfirmationsFallBackToSafeExceptForbidden() {
        val dev = SecurityPolicy(confirmationsEnabled = false)
        assertEquals(SecurityPolicy.RiskLevel.SAFE, dev.classify("call", "+221770000000").level)
        assertEquals(SecurityPolicy.RiskLevel.FORBIDDEN, dev.classify("payment").level)
    }

    @Test
    fun redactMasksPhonesEmailsAndApiKeys() {
        val redacted = policy.redact("Appelle +221 77 123 45 67 pour bob@mail.com cle sk-abcdefghij1234567890")
        assertFalse(redacted.contains("771234567"))
        assertFalse(redacted.contains("bob@mail.com"))
        assertFalse(redacted.contains("abcdefghij1234567890"))
        assertTrue(redacted.contains("•••"))
    }

    @Test
    fun redactKeepsSmallNumbers() {
        assertEquals("J'ai 3 pommes", policy.redact("J'ai 3 pommes"))
    }

    @Test
    fun containsSensitiveDetectsRawData() {
        assertTrue(policy.containsSensitive("mon mail toto.dupont@free.fr"))
        assertFalse(policy.containsSensitive("rendez-vous demain"))
    }

    @Test
    fun redactIsIdempotent() {
        val once = policy.redact("Appelle +221 77 123 45 67")
        val twice = policy.redact(once)
        assertEquals(once, twice)
        assertNotEquals(once, "Appelle +221 77 123 45 67")
    }
}
