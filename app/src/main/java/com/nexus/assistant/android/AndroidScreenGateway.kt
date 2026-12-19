package com.nexus.assistant.android

import android.accessibilityservice.AccessibilityService
import android.content.Context
import com.nexus.assistant.core.vision.ScreenAction
import com.nexus.assistant.core.vision.ScreenGateway

/**
 * Implémentation Android du contrat [ScreenGateway] : délègue au service
 * d'accessibilité s'il est actif, sinon répond « indisponible » (honnêteté :
 * jamais de résultat inventé).
 */
class AndroidScreenGateway(private val context: Context) : ScreenGateway {

    override fun isAvailable(): Boolean = NexusAccessibilityService.Bridge.ready

    override fun currentAppName(): String? {
        val pkg = NexusAccessibilityService.Bridge.service?.rootInActiveWindow?.packageName?.toString()
            ?: return null
        return try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) {
            pkg
        }
    }

    override fun currentPackageName(): String? =
        NexusAccessibilityService.Bridge.service?.rootInActiveWindow?.packageName?.toString()

    override fun readScreenText(maxChars: Int): String? =
        NexusAccessibilityService.Bridge.service?.readScreenText(maxChars)

    override fun tapOn(label: String): Boolean =
        NexusAccessibilityService.Bridge.service?.tapOn(label) ?: false

    override fun scroll(forward: Boolean): Boolean =
        NexusAccessibilityService.Bridge.service?.scroll(forward) ?: false

    override fun globalAction(kind: ScreenAction): Boolean {
        val service = NexusAccessibilityService.Bridge.service ?: return false
        if (kind == ScreenAction.LOCK && android.os.Build.VERSION.SDK_INT < 28) return false
        val action = when (kind) {
            ScreenAction.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
            ScreenAction.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
            ScreenAction.RECENTS -> AccessibilityService.GLOBAL_ACTION_RECENTS
            // API 28+ uniquement : garde défensive au-dessus.
            ScreenAction.LOCK -> AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN
        }
        return service.performGlobalAction(action)
    }
}
