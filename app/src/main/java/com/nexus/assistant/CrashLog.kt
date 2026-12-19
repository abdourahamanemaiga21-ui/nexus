package com.nexus.assistant

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Journal de démarrage et de plantage, écrit HORS de l'application.
 *
 * Pourquoi : sur un téléphone réel, un plantage au démarrage ne laisse aucune
 * trace consultable (logcat n'est pas lisible hors de l'application). Ce
 * journal est donc déposé dans `Download/nexus-crash.txt`, où l'utilisateur —
 * ou l'outil de diagnostic — peut le lire :
 *  - les jalons ([mark]) disent jusqu'où le démarrage est allé, même quand le
 *    plantage n'est pas une exception Java (arrêt système, ANR) ;
 *  - la trace complète est ajoutée par [write].
 *
 * Les jalons restent d'abord EN MÉMOIRE : aucune entrée/sortie pendant le
 * démarrage, donc aucun ralentissement de l'ouverture. Le disque n'est touché
 * qu'une fois, à la fin du démarrage ([flush], en arrière-plan) ou juste avant
 * la mort du processus en cas de plantage ([write]).
 */
object CrashLog {

    const val FILE_NAME = "nexus-crash.txt"

    private val lock = Any()
    private val pending = mutableListOf<String>()

    private fun stamp(pattern: String): String =
        SimpleDateFormat(pattern, Locale.US).format(Date())

    /** Nouvelle session : le journal repart de zéro. */
    fun startSession() {
        synchronized(lock) {
            pending.clear()
            pending += "===== DÉMARRAGE ${stamp("yyyy-MM-dd HH:mm:ss")} ====="
        }
    }

    /** Étape franchie du démarrage (mémoire seulement). */
    fun mark(step: String) {
        val line = "[${stamp("HH:mm:ss.SSS")}] $step"
        synchronized(lock) { pending += line }
    }

    /**
     * Événement technique immédiat (échec d'enregistrement d'une clé API,
     * Keystore abîmé...). Écrit tout de suite sur le disque : la cause exacte
     * d'un échec doit être lisible sans provoquer de plantage. Jamais de
     * secret ici — seulement des causes et des longueurs.
     */
    fun event(context: Context, line: String) {
        val stamped = "[${stamp("HH:mm:ss.SSS")}] $line"
        synchronized(lock) { pending += stamped }
        runCatching { appendFiles(context, stamped + "\n") }
    }

    /** Démarrage réussi : dépôt du journal sans bloquer l'interface. */
    fun flush(context: Context) {
        val text = snapshot() ?: return
        Thread { runCatching { writeFiles(context, text) } }.start()
    }

    /** Plantage : écriture immédiate, tant que le processus est encore vivant. */
    fun write(context: Context, throwable: Throwable) {
        synchronized(lock) {
            pending += ""
            pending += "=== PLANTAGE ==="
            pending += "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
            pending += "Appareil : ${Build.MANUFACTURER} ${Build.MODEL}"
            pending += throwable.stackTraceToString()
        }
        val text = snapshot() ?: return
        // Synchrone : le processus va mourir, c'est la dernière chance d'écrire.
        runCatching { writeFiles(context, text) }
    }

    private fun snapshot(): String? = synchronized(lock) {
        if (pending.isEmpty()) null else pending.joinToString("\n") + "\n"
    }

    /**
     * Journal de la session précédente, lu depuis le stockage privé. Utilisé
     * par l'écran de diagnostic pour afficher/partager un échec sans passer
     * par un gestionnaire de fichiers ni par logcat.
     */
    fun read(context: Context): String? = runCatching {
        File(context.filesDir, FILE_NAME).takeIf { it.isFile }?.readText()
    }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun appendFiles(context: Context, text: String) {
        val internal = File(context.filesDir, FILE_NAME)
        runCatching {
            if (internal.isFile) internal.appendText(text) else internal.writeText(text)
        }
        runCatching { appendToDownloads(context, text) }
    }

    private fun appendToDownloads(context: Context, text: String) {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val existing = resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                arrayOf(FILE_NAME),
                null,
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }

            val target = existing?.let {
                android.content.ContentUris.withAppendedId(collection, it)
            } ?: resolver.insert(
                collection,
                ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                },
            ) ?: return

            resolver.openOutputStream(target, "wa")?.use { it.write(text.toByteArray()) }
        } else {
            val file = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                FILE_NAME,
            )
            if (file.isFile) file.appendText(text) else file.writeText(text)
        }
    }

    private fun writeFiles(context: Context, text: String) {
        // Copie interne (toujours disponible) et copie partagée dans Download.
        runCatching { File(context.filesDir, FILE_NAME).writeText(text) }
        runCatching { writeToDownloads(context, text) }
    }

    private fun writeToDownloads(context: Context, text: String) {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI

            // On écrit toujours la session complète : on repart d'un fichier
            // neuf (la suppression remplace le contenu, le mode « w » ne
            // tronquant pas de façon fiable selon le fournisseur MediaStore).
            resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                arrayOf(FILE_NAME),
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    resolver.delete(
                        android.content.ContentUris.withAppendedId(collection, cursor.getLong(0)),
                        null,
                        null,
                    )
                }
            }

            val target = resolver.insert(
                collection,
                ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                },
            ) ?: return

            resolver.openOutputStream(target, "wa")?.use { it.write(text.toByteArray()) }
        } else {
            val file = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                FILE_NAME,
            )
            file.writeText(text)
        }
    }
}
