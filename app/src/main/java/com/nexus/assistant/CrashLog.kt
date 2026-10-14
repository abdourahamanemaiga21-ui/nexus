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
 * Journal de plantage et de démarrage, écrit À L'EXTÉRIEUR de l'application.
 *
 * Pourquoi : sur le téléphone de test, un plantage au démarrage ne laisse
 * aucune trace consultable (logcat n'est pas lisible hors de l'app). Ce
 * journal dépose dans `Download/nexus-crash.txt` :
 *  - chaque étape franchie du démarrage ([mark]) — si le plantage n'est pas
 *    une exception Java (ANR, arrêt système), la dernière étape inscrite dit
 *    exactement où l'application s'est arrêtée ;
 *  - la trace complète du dernier plantage ([write]).
 *
 * Écriture en « best effort » : jamais cette journalisation ne doit elle-même
 * faire tomber l'application.
 */
object CrashLog {

    const val FILE_NAME = "nexus-crash.txt"

    /** Étape franchie du démarrage (append). */
    fun mark(context: Context, step: String) {
        val stamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        append(context, "[$stamp] $step", reset = false)
    }

    /** Trace complète du plantage (append). */
    fun write(context: Context, throwable: Throwable) {
        val header = buildString {
            appendLine()
            appendLine("=== PLANTAGE ===")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Appareil : ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine(throwable.stackTraceToString())
        }
        append(context, header, reset = false)
    }

    /**
     * Nouvelle session : le journal est REMIS À ZÉRO, pour ne garder que le
     * démarrage courant (jalons + plantage éventuel) et ne pas grossir sans fin
     * dans le dossier Téléchargements.
     */
    fun startSession(context: Context) {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        append(context, "===== DÉMARRAGE $stamp =====", reset = true)
    }

    private fun append(context: Context, text: String, reset: Boolean) {
        // 1. Copie interne (toujours écrite, même sans accès partagé).
        runCatching {
            val file = File(context.filesDir, FILE_NAME)
            if (reset) file.writeText(text + "\n") else file.appendText(text + "\n")
        }
        // 2. Copie partagée dans Download : lisible depuis Termux ou le
        //    gestionnaire de fichiers, donc exploitable hors de l'app.
        runCatching { writeToDownloads(context, text + "\n", reset) }
    }

    private fun writeToDownloads(context: Context, text: String, reset: Boolean) {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI

            // Fichier existant : identifiant + taille (pour plafonner le journal).
            var existingId: Long? = null
            var existingSize = 0L
            resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE),
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                arrayOf(FILE_NAME),
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    existingId = cursor.getLong(0)
                    existingSize = cursor.getLong(1)
                }
            }

            // Nouvelle session, ou journal devenu trop gros : on repart d'un
            // fichier neuf. Suppression puis recréation, car le mode « w » ne
            // tronque pas de façon fiable selon le fournisseur MediaStore.
            if (existingId != null && (reset || existingSize > MAX_BYTES)) {
                resolver.delete(
                    android.content.ContentUris.withAppendedId(collection, existingId!!),
                    null,
                    null,
                )
                existingId = null
            }

            val target = existingId?.let {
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
            if (reset || file.length() > MAX_BYTES) file.writeText(text) else file.appendText(text)
        }
    }

    /** Plafond du journal : au-delà, il est recréé à neuf. */
    private const val MAX_BYTES = 64_000L
}
