package com.nexus.assistant.ui.modern

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream

/**
 * Pièce jointe photo du chat : une seule chaîne base64 circule ensuite, du
 * même format que la vision déjà en place (`imageDataBase64`, mime JPEG). Le
 * chemin est donc exactement celui de l'écran vocal et de l'onglet Vision :
 * aucune logique IA nouvelle.
 */
object PhotoAttach {
    /** Taille maximale du plus grand côté : une photo de téléphone reste légère. */
    const val MAX_SIDE = 1280

    /** Qualité JPEG : bon compromis lisibilité / taille de la requête. */
    const val QUALITY = 80

    /** Encode un bitmap (capture caméra) en base64 JPEG sans saut de ligne. */
    fun encode(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /**
     * Lit une image choisie dans la galerie, la réduit si nécessaire et
     * l'encode. Retourne null si le fichier n'est pas une image lisible : on
     * n'envoie jamais autre chose qu'une image à Nexus.
     */
    fun encode(context: Context, uri: Uri): String? {
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return null
        val decoded = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
            ?: return null
        return encode(decoded.scaledDown())
    }

    /** Décode une pièce jointe base64 pour l'afficher dans la bulle. */
    fun decode(base64: String): Bitmap? {
        val bytes = runCatching { Base64.decode(base64, Base64.DEFAULT) }.getOrNull() ?: return null
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
    }

    /** Réduit une image trop grande en gardant ses proportions. */
    private fun Bitmap.scaledDown(): Bitmap {
        val largest = maxOf(width, height)
        if (largest <= MAX_SIDE) return this
        val ratio = MAX_SIDE.toFloat() / largest
        val scaled = Bitmap.createScaledBitmap(
            this,
            (width * ratio).toInt().coerceAtLeast(1),
            (height * ratio).toInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== this) recycle()
        return scaled
    }
}
