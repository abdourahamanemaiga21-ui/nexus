package com.nexus.assistant.core.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexusStoreTest {

    private fun newStore() = NexusStore(InMemoryKeyValueStore())

    @Test
    fun `etat initial - réglages par défaut fr`() {
        val store = newStore()
        assertEquals(Locale.FR, store.snapshot.settings.locale)
        assertEquals(VoiceMode.VOICE, store.snapshot.settings.voiceMode)
        assertEquals(Personality.FRIENDLY, store.snapshot.settings.personality)
        assertTrue(store.snapshot.memories.isEmpty())
        assertTrue(store.snapshot.messages.isEmpty())
    }

    @Test
    fun `réglages - mise à jour persistée dans un nouveau store partageant le kv`() {
        val kv = InMemoryKeyValueStore()
        val store = NexusStore(kv)
        store.updateSettings(
            NexusSettings(
                locale = Locale.EN,
                voiceMode = VoiceMode.ALWAYS,
                personality = Personality.CONCISE,
                userName = "Awa",
                onboarded = true,
            ),
        )

        // Rechargement : nouvel store sur le même stockage (hydrate du zip).
        val reloaded = NexusStore(kv)
        assertEquals(Locale.EN, reloaded.snapshot.settings.locale)
        assertEquals(VoiceMode.ALWAYS, reloaded.snapshot.settings.voiceMode)
        assertEquals(Personality.CONCISE, reloaded.snapshot.settings.personality)
        assertEquals("Awa", reloaded.snapshot.settings.userName)
        assertTrue(reloaded.snapshot.settings.onboarded)
    }

    @Test
    fun `memoire - ajout suppression effacement`() {
        val store = newStore()
        store.addMemory("j'habite à Dakar")
        store.addMemory("j'aime le thé")
        assertEquals(2, store.snapshot.memories.size)
        assertEquals("j'habite à Dakar", store.snapshot.memories.first().fact)

        store.deleteMemory(store.snapshot.memories.first().id)
        assertEquals(1, store.snapshot.memories.size)

        store.clearMemories()
        assertTrue(store.snapshot.memories.isEmpty())
    }

    @Test
    fun `notes et rappels - CRUD`() {
        val store = newStore()
        store.addNote("Courses", "acheter du lait")
        assertEquals(1, store.snapshot.notes.size)

        val whenAt = System.currentTimeMillis() + 60_000
        store.addReminder("boire de l'eau", whenAt)
        assertEquals(1, store.snapshot.reminders.size)
        assertEquals(whenAt, store.snapshot.reminders.first().whenMillis)

        store.deleteNote(store.snapshot.notes.first().id)
        store.deleteReminder(store.snapshot.reminders.first().id)
        assertTrue(store.snapshot.notes.isEmpty())
        assertTrue(store.snapshot.reminders.isEmpty())
    }

    @Test
    fun `conversation - bornée à MAX_MESSAGES`() {
        val store = newStore()
        repeat(NexusStore.MAX_MESSAGES + 25) { i ->
            store.addMessage(ChatLine(id = "id$i", fromUser = i % 2 == 0, text = "msg $i"))
        }
        assertEquals(NexusStore.MAX_MESSAGES, store.snapshot.messages.size)
        assertEquals("msg ${NexusStore.MAX_MESSAGES + 24}", store.snapshot.messages.last().text)

        store.clearMessages()
        assertTrue(store.snapshot.messages.isEmpty())
    }

    @Test
    fun `corruption - json illisible retombe sur etat vierge`() {
        val kv = InMemoryKeyValueStore()
        kv.write(NexusStore.KEY, "{pas du json")
        val store = NexusStore(kv)
        assertEquals(Locale.FR, store.snapshot.settings.locale)
        assertTrue(store.snapshot.messages.isEmpty())
    }

    @Test
    fun `chip labels - actionChipLabel fr`() {
        assertEquals(
            "Minuteur · 5 min",
            ClientAction.Timer(300, "5 min").chipLabel(Locale.FR),
        )
        assertEquals(
            "Rappel · eau",
            ClientAction.Reminder("eau", 0L).chipLabel(Locale.FR),
        )
        assertEquals("Mémorisé", ClientAction.Memory("fait").chipLabel(Locale.FR))
        assertEquals("Mémorisé", ClientAction.Memory("fait").chipLabel(Locale.FR))
        assertEquals("Remembered", ClientAction.Memory("fact").chipLabel(Locale.EN))
        assertEquals("WhatsApp", ClientAction.Open("https://web.whatsapp.com", "WhatsApp").chipLabel(Locale.FR))
        assertEquals("YouTube · lofi", ClientAction.Youtube("lofi", "u").chipLabel(Locale.FR))
    }
}
