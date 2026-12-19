package com.nexus.assistant.android

import android.graphics.Bitmap

/**
 * Petit adaptateur Android → [com.nexus.assistant.core.vision.CodeScanner] :
 * convertit un Bitmap déjà redimensionné en tableau de luminance (un octet par
 * pixel, formule standard 0,299 R + 0,587 V + 0,114 B).
 *
 * Séparé du décodeur pour que celui-ci reste du Kotlin pur, testable en JVM.
 */
object BitmapLuminance {

    /** Luminance de [bitmap], ligne par ligne, largeur × hauteur octets. */
    fun of(bitmap: Bitmap): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return ByteArray(0)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val out = ByteArray(pixels.size)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            out[i] = ((red * 299 + green * 587 + blue * 114) / 1000).toByte()
        }
        return out
    }
}
