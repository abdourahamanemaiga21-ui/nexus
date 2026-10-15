package com.nexus.assistant.core.local

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Persistance du nouveau Nexus (zip : store.ts hydraté via localStorage).
 * Le stockage bas niveau est injecté : SharedPreferences côté Android,
 * mémoire en tests JVM — aucune dépendance Android dans cette classe.
 */
interface KeyValueStore {
    fun read(key: String): String?
    fun write(key: String, value: String)
}

/** Implémentation en mémoire pour les tests JVM. */
class InMemoryKeyValueStore : KeyValueStore {
    private val map = mutableMapOf<String, String>()
    override fun read(key: String): String? = map[key]
    override fun write(key: String, value: String) {
        map[key] = value
    }
}

/**
 * État complet du nouveau Nexus, sérialisé JSON, écrit à chaque mutation
 * (petit volume : réglages + listes utilisateur + conversation bornée).
 */
@Serializable
data class StoreSnapshot(
    val settings: NexusSettings = NexusSettings(),
    val memories: List<MemoryFact> = emptyList(),
    val notes: List<NoteItem> = emptyList(),
    val reminders: List<ReminderItem> = emptyList(),
    val messages: List<ChatLine> = emptyList(),
)

class NexusStore(private val kv: KeyValueStore) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    var snapshot: StoreSnapshot = load()
        private set

    private fun load(): StoreSnapshot = try {
        kv.read(KEY)?.let { raw ->
            migrate(json.decodeFromString(StoreSnapshot.serializer(), raw))
        } ?: StoreSnapshot()
    } catch (_: Exception) {
        StoreSnapshot()
    }

    /**
     * Migration des réglages enregistrés par une version antérieure :
     * l'ancien interrupteur « conversation continue » (true) devient le mode
     * APPEL CONTINU, puis le champ binaire est remis à faux pour de bon.
     * Aucun réglage utilisateur n'est perdu, aucune donnée n'est inventée.
     */
    private fun migrate(loaded: StoreSnapshot): StoreSnapshot {
        val settings = loaded.settings
        if (!settings.voiceConversation) return loaded
        val migrated = loaded.copy(
            settings = settings.copy(
                voiceSession = VoiceSessionMode.CONTINUOUS_CALL,
                voiceConversation = false,
            ),
        )
        persist(migrated)
        return migrated
    }

    private fun persist(value: StoreSnapshot = snapshot) {
        kv.write(KEY, json.encodeToString(StoreSnapshot.serializer(), value))
    }

    // --- Réglages -------------------------------------------------------------

    fun updateSettings(patch: NexusSettings) {
        snapshot = snapshot.copy(settings = patch)
        persist()
    }

    // --- Conversation ---------------------------------------------------------

    fun addMessage(line: ChatLine) {
        val capped = (snapshot.messages + line).takeLast(MAX_MESSAGES)
        snapshot = snapshot.copy(messages = capped)
        persist()
    }

    fun clearMessages() {
        snapshot = snapshot.copy(messages = emptyList())
        persist()
    }

    // --- Mémoire / notes / rappels -------------------------------------------

    fun addMemory(fact: String) {
        val item = MemoryFact(id = uuid(), fact = fact)
        snapshot = snapshot.copy(memories = snapshot.memories + item)
        persist()
    }

    fun deleteMemory(id: String) {
        snapshot = snapshot.copy(memories = snapshot.memories.filterNot { it.id == id })
        persist()
    }

    fun clearMemories() {
        snapshot = snapshot.copy(memories = emptyList())
        persist()
    }

    fun addNote(title: String, body: String) {
        val item = NoteItem(id = uuid(), title = title, body = body)
        snapshot = snapshot.copy(notes = snapshot.notes + item)
        persist()
    }

    fun deleteNote(id: String) {
        snapshot = snapshot.copy(notes = snapshot.notes.filterNot { it.id == id })
        persist()
    }

    fun addReminder(text: String, whenMillis: Long, routine: String? = null) {
        val item = ReminderItem(id = uuid(), text = text, whenMillis = whenMillis, routine = routine)
        snapshot = snapshot.copy(reminders = snapshot.reminders + item)
        persist()
    }

    /** Mise à jour d'un rappel (utilisé par la re-programmation des routines). */
    fun updateReminder(item: ReminderItem) {
        snapshot = snapshot.copy(reminders = snapshot.reminders.map { if (it.id == item.id) item else it })
        persist()
    }

    fun deleteReminder(id: String) {
        snapshot = snapshot.copy(reminders = snapshot.reminders.filterNot { it.id == id })
        persist()
    }

    companion object {
        const val KEY = "nexus.state.v1"
        const val MAX_MESSAGES = 200

        fun uuid(): String = java.util.UUID.randomUUID().toString()
    }
}
