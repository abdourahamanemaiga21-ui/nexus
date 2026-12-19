package com.nexus.assistant.core.vision

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Chantier 3 (0.1.4) — décodage local : on génère un vrai QR et un vrai
 * EAN-13, on les convertit en luminance (comme le fera l'adaptateur Android),
 * et on vérifie que le décodeur retrouve exactement le texte d'origine.
 */
class CodeScannerTest {

    /** BitMatrix → luminance : noir = 0, blanc = 255 (un octet par pixel). */
    private fun BitMatrix.toLuminance(): ByteArray {
        val out = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                out[y * width + x] = if (get(x, y)) 0 else 255.toByte()
            }
        }
        return out
    }

    @Test
    fun `lit un QR code`() {
        val matrix = QRCodeWriter().encode("https://nexus.example/scan", BarcodeFormat.QR_CODE, 240, 240)
        val code = CodeScanner.decode(matrix.toLuminance(), matrix.width, matrix.height)
        assertNotNull(code)
        assertEquals("https://nexus.example/scan", code!!.text)
        assertEquals("QR_CODE", code.format)
    }

    @Test
    fun `lit un EAN-13`() {
        val ean = "9780201379624"
        val matrix = MultiFormatWriter().encode(ean, BarcodeFormat.EAN_13, 300, 150)
        val code = CodeScanner.decode(matrix.toLuminance(), matrix.width, matrix.height)
        assertNotNull(code)
        assertEquals(ean, code!!.text)
        assertEquals("EAN_13", code.format)
    }

    @Test
    fun `lit un QR code inversé (clair sur fond sombre)`() {
        val matrix = QRCodeWriter().encode("nexus-inverse", BarcodeFormat.QR_CODE, 240, 240)
        val normal = matrix.toLuminance()
        val inverted = ByteArray(normal.size) { i -> (255 - (normal[i].toInt() and 0xFF)).toByte() }
        val code = CodeScanner.decode(inverted, matrix.width, matrix.height)
        assertNotNull(code)
        assertEquals("nexus-inverse", code!!.text)
    }

    @Test
    fun `image vide ne trouve rien`() {
        assertNull(CodeScanner.decode(ByteArray(120 * 120), 120, 120))
        assertNull(CodeScanner.decode(ByteArray(0), 0, 0))
        // Tableau trop court pour la taille annoncée : refus, pas de plantage.
        assertNull(CodeScanner.decode(ByteArray(10), 100, 100))
    }
}
