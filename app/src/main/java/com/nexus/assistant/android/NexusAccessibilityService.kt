package com.nexus.assistant.android

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Phase Accessibilité — service de lecture/contrôle d'écran.
 *
 * Permet à Nexus de :
 *  - lire le texte affiché dans l'application au premier plan (vision écran) ;
 *  - toucher un élément visible par son texte (contrôle d'autres apps) ;
 *  - faire défiler, revenir en arrière, retourner à l'accueil.
 *
 * Rien n'est fait en silence : chaque usage passe par le ViewModel, qui
 * annonce l'action dans la conversation ; les étapes agent « tap/back/home »
 * exigent une confirmation utilisateur (SecurityPolicy).
 *
 * L'activation est volontaire : Réglages Android → Accessibilité → Nexus.
 */
class NexusAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        Bridge.service = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Écoute passive : la lecture est demandée à la demande, pas en continu.
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        Bridge.service = null
        super.onDestroy()
    }

    // --- Capacités ---------------------------------------------------------

    /** Texte visible de l'app au premier plan (parcours en profondeur borné). */
    fun readScreenText(maxChars: Int = 1500): String? {
        val root = rootInActiveWindow ?: return null
        val sb = StringBuilder()

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 14 || sb.length >= maxChars) return
            node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { sb.appendLine(it) }
            node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { sb.appendLine(it) }
            for (i in 0 until node.childCount) {
                walk(node.getChild(i), depth + 1)
            }
        }

        walk(root, 0)
        return sb.toString().trim().take(maxChars).ifBlank { null }
    }

    /**
     * Touche l'élément visible dont le texte/description correspond à
     * [label] (égalité puis contenance). Retourne false si non trouvé.
     */
    fun tapOn(label: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val wanted = label.trim().lowercase()
        if (wanted.isEmpty()) return false

        var found: AccessibilityNodeInfo? = null
        fun search(node: AccessibilityNodeInfo?) {
            if (found != null || node == null) return
            val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            if (text == wanted || desc == wanted) {
                found = node
                return
            }
            if (found == null && (text.contains(wanted) || desc.contains(wanted))) {
                found = node
            }
            for (i in 0 until node.childCount) {
                if (found != null) return
                search(node.getChild(i))
            }
        }

        search(root)
        var target = found ?: return false

        // Remonte jusqu'à un ancêtre cliquable si l'élément lui-même ne l'est pas.
        var hop = 0
        while (!target.isClickable && target.parent != null && hop < 5) {
            target = target.parent ?: return false
            hop++
        }
        return if (target.isClickable) target.performAction(AccessibilityNodeInfo.ACTION_CLICK) else false
    }

    /** Fait défiler le premier nœud défilant trouvé. */
    fun scroll(forward: Boolean = true): Boolean {
        val root = rootInActiveWindow ?: return false
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }

        fun search(node: AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            if (node.isScrollable && node.performAction(action)) return true
            for (i in 0 until node.childCount) {
                if (search(node.getChild(i))) return true
            }
            return false
        }

        return search(root)
    }

    /**
     * Écrit [text] dans le champ de saisie visible (WhatsApp, Messages…).
     * Utilisé uniquement après validation de l'utilisateur : c'est l'écriture
     * qui précède un envoi, jamais un envoi en soi.
     */
    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false

        fun search(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            if (node.isEditable) return node
            for (i in 0 until node.childCount) {
                search(node.getChild(i))?.let { return it }
            }
            return null
        }

        val field = search(root) ?: return false
        val args = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    /** Nom du paquet de l'application au premier plan, ou null. */
    fun foregroundPackage(): String? =
        rootInActiveWindow?.packageName?.toString()

    /**
     * Liste les éléments cliquables visibles (texte + description) : sert à
     * retrouver une conversation précise dans une liste (WhatsApp).
     */
    fun clickableLabels(max: Int = 60): List<String> {
        val root = rootInActiveWindow ?: return emptyList()
        val out = LinkedHashSet<String>()

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 14 || out.size >= max) return
            if (node.isClickable) {
                val text = node.text?.toString()?.trim().orEmpty()
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                (text.ifBlank { desc }).takeIf { it.isNotEmpty() }?.let { out += it }
            }
            for (i in 0 until node.childCount) walk(node.getChild(i), depth + 1)
        }

        walk(root, 0)
        return out.toList()
    }

    /** Pont statique vers l'instance active (le service est unique). */
    object Bridge {
        @Volatile
        var service: NexusAccessibilityService? = null

        val ready: Boolean get() = service != null
    }
}
