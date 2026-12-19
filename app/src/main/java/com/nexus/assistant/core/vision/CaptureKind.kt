package com.nexus.assistant.core.vision

/**
 * Photo demandée par une commande : « scanne ce document », « reconnais ce
 * QR code », « identifie cet objet ».
 *
 * L'écran observe cette demande et ouvre directement la caméra, au lieu de
 * répondre « prends la photo avec l'icône caméra ».
 */
enum class CaptureKind { DOCUMENT, CODE, OBJECT }
