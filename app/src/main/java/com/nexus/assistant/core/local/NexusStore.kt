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
    // --- Parties 6/7 -------------------------------------------------------
    /** Listes de courses et de tâches (clé = "shopping" / "tasks"). */
    val lists: Map<String, List<ListEntry>> = emptyMap(),
    /** Commandes apprises : phrase personnelle → action Nexus. */
    val customCommands: List<CustomCommand> = emptyList(),
    /** Dernières commandes exécutées (borné, plus récent en premier). */
    val history: List<CommandRecord> = emptyList(),
    /** Routines nommées par l'utilisateur. */
    val routines: List<Routine> = emptyList(),
    /** Signature vocale de l'utilisateur (facultative, effaçable). */
    val voiceProfile: VoiceProfile? = null,
    /**
     * Mémoire contextuelle entre sessions : résumé compact de ce qui a été
     * dit, injecté dans le prompt IA pour ne pas tout répéter.
     */
    val sessionDigest: String = "",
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

    // --- Listes de courses / tâches (Partie 6) -------------------------------

    /** Ajoute une entrée à la liste [key] ("shopping" / "tasks"). */
    fun addListEntry(key: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val entry = ListEntry(id = uuid(), text = clean)
        snapshot = snapshot.copy(lists = snapshot.lists + (key to (snapshot.lists[key].orEmpty() + entry)))
        persist()
    }

    /** Entrées de la liste [key], dans l'ordre d'ajout. */
    fun listEntries(key: String): List<ListEntry> = snapshot.lists[key].orEmpty()

    /** Coche/décoche une entrée (les listes restent modifiables). */
    fun toggleListEntry(key: String, id: String) {
        val updated = snapshot.lists[key].orEmpty().map {
            if (it.id == id) it.copy(done = !it.done) else it
        }
        snapshot = snapshot.copy(lists = snapshot.lists + (key to updated))
        persist()
    }

    fun clearList(key: String) {
        snapshot = snapshot.copy(lists = snapshot.lists + (key to emptyList()))
        persist()
    }

    // --- Commandes apprises / historique / routines (Parties 6/7) ------------

    fun addCustomCommand(phrase: String, action: String) {
        val p = phrase.trim()
        val a = action.trim()
        if (p.isEmpty() || a.isEmpty()) return
        val item = CustomCommand(id = uuid(), phrase = p, action = a)
        snapshot = snapshot.copy(
            customCommands = snapshot.customCommands.filterNot { it.phrase.equals(p, true) } + item,
        )
        persist()
    }

    fun deleteCustomCommand(id: String) {
        snapshot = snapshot.copy(customCommands = snapshot.customCommands.filterNot { it.id == id })
        persist()
    }

    /** Commande apprise correspondant à [phrase], sans casse ni ponctuation. */
    fun customCommandFor(phrase: String): CustomCommand? {
        val key = normalizePhrase(phrase)
        if (key.isEmpty()) return null
        return snapshot.customCommands.firstOrNull { normalizePhrase(it.phrase) == key }
    }

    fun addHistory(text: String, outcome: String) {
        val record = CommandRecord(text = text.trim(), outcome = outcome)
        snapshot = snapshot.copy(history = (listOf(record) + snapshot.history).take(MAX_HISTORY))
        persist()
    }

    fun clearHistory() {
        snapshot = snapshot.copy(history = emptyList())
        persist()
    }

    fun saveRoutine(name: String, steps: List<String>) {
        val n = name.trim()
        val s = steps.map { it.trim() }.filter { it.isNotEmpty() }
        if (n.isEmpty() || s.isEmpty()) return
        val routine = Routine(name = n, steps = s)
        snapshot = snapshot.copy(routines = snapshot.routines.filterNot { it.name.equals(n, true) } + routine)
        persist()
    }

    fun routineFor(name: String): Routine? {
        val key = normalizePhrase(name)
        return snapshot.routines.firstOrNull { normalizePhrase(it.name) == key }
    }

    fun deleteRoutine(name: String) {
        val key = normalizePhrase(name)
        snapshot = snapshot.copy(routines = snapshot.routines.filterNot { normalizePhrase(it.name) == key })
        persist()
    }

    // --- Mémoire contextuelle / voix (Partie 7) ------------------------------                    

    /** Résumé compact de la conversation, borné pour rester utile et léger. */
    fun updateDigest(digest: String) {
        val value = digest.trim().take(MAX_DIGEST)
        if (value == snapshot.sessionDigest) return
        snapshot = snapshot.copy(sessionDigest = value)
        persist()
    }

    fun saveVoiceProfile(profile: VoiceProfile?) {
        snapshot = snapshot.copy(voiceProfile = profile)
        persist()
    }

    companion object {
        const val KEY = "nexus.state.v1"
        const val MAX_MESSAGES = 200
        const val MAX_HISTORY = 50
        const val MAX_DIGEST = 1_200

        fun uuid(): String = java.util.UUID.randomUUID().toString()

        /** Normalise une phrase de déclenchement (casse et ponctuation). */
        fun normalizePhrase(text: String): String = text.lowercase()
            .trim()
            .trimEnd('.', '!', '?', '…')
            .replace(Regex("\\s+"), " ")
    }
}
