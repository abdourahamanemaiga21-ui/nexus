package com.nexus.assistant.ui.modern

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/**
 * Pièce jointe photo du chat : une seule chaîne base64 circule ensuite, du
 * même format que la vision déjà en place (`imageDataBase64`, mime JPEG). Le
 * chemin est donc exactement celui de l'écran vocal et de l'onglet Vision :
 * aucune logique IA nouvelle.
 *
 * La capture appareil photo et la galerie passent par ICI, sans duplication :
 *  - décodage avec `inSampleSize` (une photo 12 Mpx ne remplit pas la mémoire) ;
 *  - orientation EXIF appliquée (une photo prise en portrait n'arrive plus
 *    couchée à l'IA) ;
 *  - côté long ramené à [MAX_SIDE] (1600 px) : un document ou un exercice
 *    reste lisible, contrairement à l'ancienne miniature `TakePicturePreview`.
 */
object PhotoAttach {
    /** Taille maximale du plus grand côté, en pixels. */
    const val MAX_SIDE = 1600

    /** Qualité JPEG : lisibilité d'un document sans exploser la requête. */
    const val QUALITY = 85

    /** Encode un bitmap déjà préparé en base64 JPEG sans saut de ligne. */
    fun encode(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /** Photo prise par l'appareil photo (fichier du cache). */
    fun encode(file: File): String? = encodeStream { runCatching { file.inputStream() }.getOrNull() }

    /**
     * Lit une image choisie dans la galerie, la réduit si nécessaire et
     * l'encode. Retourne null si le fichier n'est pas une image lisible : on
     * n'envoie jamais autre chose qu'une image à Nexus.
     */
    fun encode(context: Context, uri: Uri): String? =
        encodeStream { runCatching { context.contentResolver.openInputStream(uri) }.getOrNull() }

    /** Décode une pièce jointe base64 pour l'afficher dans la bulle. */
    fun decode(base64: String): Bitmap? {
        val bytes = runCatching { Base64.decode(base64, Base64.DEFAULT) }.getOrNull() ?: return null
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
    }

    /**
     * Chemin unique : bornes → `inSampleSize` → décodage → orientation EXIF →
     * redimensionnement → JPEG. [open] est rappelé pour chaque passe : un flux
     * ne se relit pas.
     */
    private fun encodeStream(open: () -> InputStream?): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { open()?.use { BitmapFactory.decodeStream(it, null, bounds) } }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, MAX_SIDE)
        }
        val decoded = runCatching {
            open()?.use { BitmapFactory.decodeStream(it, null, options) }
        }.getOrNull() ?: return null

        val oriented = decoded.oriented(exifOrientation(open))
        return encode(oriented.scaledDown())
    }

    /** Puissance de 2 qui ramène déjà l'image au voisinage de [maxSide]. */
    private fun sampleSize(width: Int, height: Int, maxSide: Int): Int {
        var sample = 1
        var largest = maxOf(width, height)
        while (largest / 2 >= maxSide) {
            largest /= 2
            sample *= 2
        }
        return sample
    }

    /** Orientation EXIF réelle de la photo (NORMAL si illisible). */
    private fun exifOrientation(open: () -> InputStream?): Int = runCatching {
        open()?.use {
            ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }
    }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

    /** Applique la rotation / le miroir indiqués par l'EXIF. */
    private fun Bitmap.oriented(orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return this
        }
        val rotated = runCatching {
            Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
        }.getOrNull() ?: return this
        if (rotated !== this) recycle()
        return rotated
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
