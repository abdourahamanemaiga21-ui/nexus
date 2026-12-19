package com.nexus.assistant.ui.modern

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * Prise de vue plein format.
 *
 * `TakePicturePreview()` ne rendait qu'une miniature (souvent 160×120 sur
 * MIUI) : illisible pour un document ou un exercice. `TakePicture()` écrit la
 * vraie photo dans un fichier que nous contrôlons, partagé avec l'application
 * appareil photo par [FileProvider].
 *
 * Le fichier vit dans `cache/nexus_photos` et est supprimé dès qu'il est
 * encodé — y compris si la capture échoue ou est annulée. Aucune photo ne
 * traîne dans le stockage de Nexus.
 */
object PhotoCapture {

    /** Seul dossier exposé au FileProvider (voir res/xml/file_paths.xml). */
    private const val DIR = "nexus_photos"

    /** Fichier temporaire prêt à recevoir la photo. */
    fun newFile(context: Context): File? = runCatching {
        val dir = File(context.cacheDir, DIR)
        if (!dir.exists()) dir.mkdirs()
        File.createTempFile("photo_", ".jpg", dir)
    }.getOrNull()

    /** URI `content://…fileprovider/…` autorisant l'appareil photo à écrire. */
    fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    /**
     * Encode la photo et supprime le fichier temporaire, dans tous les cas.
     * Retourne null si le fichier est absent ou illisible : rien n'est envoyé.
     */
    fun encodeAndDelete(file: File?): String? {
        if (file == null) return null
        return try {
            PhotoAttach.encode(file)
        } finally {
            delete(file)
        }
    }

    /** Supprime un fichier de capture (capture annulée, échec, fin d'encodage). */
    fun delete(file: File?) {
        if (file == null) return
        runCatching { file.delete() }
    }
}
