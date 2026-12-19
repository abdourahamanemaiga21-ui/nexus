package com.nexus.assistant.core.vision

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.common.HybridBinarizer

/** Code réellement lu sur une image : son texte et son format (« QR_CODE »…). */
data class ScannedCode(val text: String, val format: String)

/**
 * Lecteur de QR codes et codes-barres, 100 % local.
 *
 * Choix assumé : ZXing `core` (Java pur, aucun service Google, aucun réseau).
 * La photo ne quitte donc pas le téléphone pour être décodée, et un code se lit
 * même hors connexion.
 *
 * Aucune dépendance Android ici : l'appelant fournit un tableau de luminance
 * (`byte` par pixel), ce qui rend la lecture testable en JVM.
 */
object CodeScanner {

    /** Formats réellement gérés (les plus courants sur le terrain). */
    private val FORMATS = listOf(
        BarcodeFormat.QR_CODE,
        BarcodeFormat.EAN_13,
        BarcodeFormat.EAN_8,
        BarcodeFormat.UPC_A,
        BarcodeFormat.UPC_E,
        BarcodeFormat.CODE_128,
        BarcodeFormat.CODE_39,
        BarcodeFormat.DATA_MATRIX,
    )

    /**
     * Cherche un code dans [luminance] (un octet par pixel, ligne par ligne).
     *
     * Mode « TRY_HARDER » (images floues, codes penchés), puis une seconde
     * tentative sur l'image INVERSÉE : un QR clair sur fond sombre se décode
     * mal dans le sens normal. Retourne null si aucun code n'est trouvé.
     */
    fun decode(luminance: ByteArray, width: Int, height: Int): ScannedCode? {
        if (width <= 0 || height <= 0) return null
        if (luminance.size < width * height) return null
        val source = ByteLuminanceSource(luminance, width, height)
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to FORMATS,
            DecodeHintType.CHARACTER_SET to "UTF-8",
        )
        return read(source, hints) ?: read(source.invert(), hints)
    }

    private fun read(source: LuminanceSource, hints: Map<DecodeHintType, Any>): ScannedCode? {
        // Un lecteur par appel : MultiFormatReader garde un état interne et
        // n'est pas partageable entre deux threads.
        val reader = MultiFormatReader()
        return try {
            val result = reader.decode(BinaryBitmap(HybridBinarizer(source)), hints)
            val text = result.text?.trim().orEmpty()
            if (text.isEmpty()) null else ScannedCode(text, result.barcodeFormat.name)
        } catch (_: NotFoundException) {
            null
        } catch (_: Exception) {
            // Image illisible (bruit, mémoire) : « pas de code », jamais un plantage.
            null
        } finally {
            runCatching { reader.reset() }
        }
    }
}

/** Source de luminance en mémoire : un octet par pixel, déjà en niveaux de gris. */
private class ByteLuminanceSource(
    private val data: ByteArray,
    width: Int,
    height: Int,
) : LuminanceSource(width, height) {

    override fun getRow(y: Int, row: ByteArray?): ByteArray {
        val out = if (row == null || row.size < width) ByteArray(width) else row
        System.arraycopy(data, y * width, out, 0, width)
        return out
    }

    override fun getMatrix(): ByteArray = data
}
