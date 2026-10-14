package com.nexus.assistant.android

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import android.view.KeyEvent
import com.nexus.assistant.AndroidReminderReceiver
import com.nexus.assistant.core.ToolResult
import com.nexus.assistant.core.tools.ActionParsers
import com.nexus.assistant.core.tools.AppLauncher
import com.nexus.assistant.core.tools.AppLauncher.Resolved
import com.nexus.assistant.core.tools.AppSearch
import com.nexus.assistant.core.tools.BrowserLauncher
import com.nexus.assistant.core.tools.CalendarLauncher
import com.nexus.assistant.core.tools.ContactResolver
import com.nexus.assistant.core.tools.ContactResolver.Match
import com.nexus.assistant.core.tools.DialerLauncher
import com.nexus.assistant.core.tools.EmailLauncher
import com.nexus.assistant.core.tools.MediaControllerGateway
import com.nexus.assistant.core.tools.ReminderScheduler
import com.nexus.assistant.core.tools.SettingsLauncher
import com.nexus.assistant.core.tools.SmsLauncher

/**
 * Fabrique des gateways Android réelles, câblée depuis MainActivity.
 * Aucune logique de décision ici : les outils décident, ces classes
 * décrivent comment produire l'effet Android et convertissent chaque
 * erreur (SecurityException, ActivityNotFoundException...) en [ToolResult].
 */
object AndroidGateways {

    // --- Applications ------------------------------------------------------------

    /** PackageManager + launch intent, sans root ni ADB. */
    class AndroidAppLauncher(private val context: Context) : AppLauncher {

        /** Une app lançable : son nom affiché et son package. */
        private data class Launchable(val label: String, val packageName: String)

        /**
         * Apps réellement lançables (activité MAIN/LAUNCHER), dédoublonnées
         * par package. On ne propose jamais un composant système sans écran.
         */
        private fun launchables(pm: PackageManager): List<Launchable> {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val seen = HashSet<String>()
            val out = mutableListOf<Launchable>()
            for (info in pm.queryIntentActivities(intent, 0)) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (!seen.add(pkg)) continue
                val label = try {
                    info.loadLabel(pm).toString().trim()
                } catch (e: Exception) {
                    ""
                }
                if (label.isEmpty()) continue
                out += Launchable(label, pkg)
            }
            return out
        }

        override fun resolve(query: String): Resolved {
            val pm = context.packageManager
            return try {
                val apps = launchables(pm)
                // Le langage naturel (« ouvre l'application WhatsApp ») est
                // nettoyé puis rapproché des noms installés par AppSearch.
                val (_, resolution) = AppSearch.resolve(query, apps.map { it.label })
                when (resolution) {
                    is AppSearch.Resolution.Best -> {
                        val app = apps.firstOrNull { it.label == resolution.appName }
                            ?: return Resolved.NotFound
                        Resolved.Found(app.packageName, app.label)
                    }
                    is AppSearch.Resolution.Ambiguous -> Resolved.Ambiguous(resolution.candidates)
                    AppSearch.Resolution.None -> Resolved.NotFound
                }
            } catch (e: Exception) {
                Resolved.Error("recherche impossible : ${e.javaClass.simpleName}")
            }
        }

        override fun launch(target: String): ToolResult = try {
            val pm = context.packageManager
            val intent = pm.getLaunchIntentForPackage(target)
                ?: return ToolResult.NotFound("Cette application n'a pas d'écran d'accueil lançable.")
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            ToolResult.Success("J'ai lancé l'application.")
        } catch (e: ActivityNotFoundException) {
            ToolResult.NotFound("Nexus n'a pas trouvé cette application sur ton téléphone.")
        } catch (e: SecurityException) {
            ToolResult.PermissionRequired("Android refuse ce lancement : permission nécessaire.", "android.permission.INTERNET")
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu lancer cette application.", e.message)
        }
    }

    // --- Réglages système -------------------------------------------------------------

    /** Settings.*_SETTINGS via intents implicites, jamais de changement direct. */
    class AndroidSettingsLauncher(private val context: Context) : SettingsLauncher {

        // Clés internes → actions Settings Android (honnêtes, pas de toggle direct).
        private val actions: Map<String, String> = mapOf(
            "wifi" to Settings.ACTION_WIFI_SETTINGS,
            "bluetooth" to Settings.ACTION_BLUETOOTH_SETTINGS,
            "network" to Settings.ACTION_WIRELESS_SETTINGS,
            "location" to Settings.ACTION_LOCATION_SOURCE_SETTINGS,
            "display" to Settings.ACTION_DISPLAY_SETTINGS,
            "sound" to Settings.ACTION_SOUND_SETTINGS,
            "data" to Settings.ACTION_DATA_ROAMING_SETTINGS,
            "app_details" to Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            "alarms" to Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
            "general" to Settings.ACTION_SETTINGS,
        )

        /**
         * Ce qu'Android permet réellement, dit franchement.
         *
         * Depuis Android 10, une application ne peut plus activer le Wi-Fi ni
         * le Bluetooth elle-même : elle ne peut qu'ouvrir le panneau. Sans
         * cette explication, l'utilisateur croit que la fonction est cassée.
         */
        private val honest: Map<String, String> = mapOf(
            "wifi" to "J'ai ouvert les réglages Wi-Fi. Android n'autorise plus une application à " +
                "activer le Wi-Fi elle-même : touche l'interrupteur pour l'activer.",
            "bluetooth" to "J'ai ouvert les réglages Bluetooth. Android n'autorise plus une application " +
                "à l'activer elle-même : touche l'interrupteur pour l'activer.",
            "alarms" to "Voici l'écran « Alarmes et rappels » : autorise-le pour que mes rappels " +
                "tombent à l'heure exacte.",
        )

        override fun open(key: String): ToolResult {
            val action = actions[key]
                ?: return ToolResult.InvalidInput("Je ne connais pas ce réglage. Essaie Wi-Fi, Bluetooth, son, écran, localisation...")
            return openAction(action, message = honest[key])
        }

        override fun openAppDetails(): ToolResult =
            openAction(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

        private fun openAction(action: String, data: Uri? = null, message: String? = null): ToolResult = try {
            context.startActivity(
                Intent(action).apply {
                    this.data = data
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
            ToolResult.Success(message ?: "J'ai ouvert le réglage demandé.")
        } catch (e: ActivityNotFoundException) {
            // Certains panneaux n'existent pas selon les surcouches (MIUI...) :
            // on ouvre les paramètres généraux, sans prétendre avoir atteint
            // l'écran demandé.
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            ToolResult.Success("Ce réglage précis n'est pas accessible ; j'ai ouvert les paramètres généraux.")
        } catch (e: SecurityException) {
            // Une ouverture de panneau ne dépend d'aucune permission de l'app :
            // si le système refuse, c'est la surcouche — on le dit tel quel.
            ToolResult.Failure("Android refuse d'ouvrir ce réglage sur cet appareil.", e.message)
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu ouvrir ce réglage.", e.message)
        }
    }

    // --- Téléphone / SMS / e-mail ------------------------------------------------------

    /** ACTION_DIAL : composeur pré-rempli, jamais d'appel automatique (Phase H). */
    class AndroidDialerLauncher(private val context: Context) : DialerLauncher {
        override fun dial(number: String): ToolResult = try {
            context.startActivity(
                Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            ToolResult.Success("J'ai ouvert le composeur avec le numéro. Appuie sur appel pour lancer l'appel.")
        } catch (e: ActivityNotFoundException) {
            ToolResult.Unavailable("Aucune application téléphone n'est disponible sur cet appareil.")
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu ouvrir le composeur.", e.message)
        }

        /**
         * Appel réel (ACTION_CALL) : Nexus compose et lance l'appel jusqu'au
         * bout, sans s'arrêter sur le composeur. La permission CALL_PHONE est
         * demandée une seule fois (catégorie « appels » autorisée) ; sans
         * elle, on retombe sur le composeur pré-rempli au lieu d'échouer.
         */
        override fun call(number: String): ToolResult {
            if (context.checkSelfPermission(android.Manifest.permission.CALL_PHONE) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return ToolResult.PermissionRequired(
                    "Pour lancer l'appel moi-même, autorise « Téléphone » (appels). " +
                        "En attendant, j'ouvre le composeur.",
                    android.Manifest.permission.CALL_PHONE,
                )
            }
            return try {
                context.startActivity(
                    Intent(Intent.ACTION_CALL, Uri.parse("tel:$number"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                ToolResult.Success("J'ai lancé l'appel à $number.")
            } catch (e: ActivityNotFoundException) {
                ToolResult.Unavailable("Aucune application téléphone n'est disponible sur cet appareil.")
            } catch (e: SecurityException) {
                ToolResult.PermissionRequired(
                    "Android refuse l'appel direct : autorise les appels.",
                    android.Manifest.permission.CALL_PHONE,
                )
            } catch (e: Exception) {
                ToolResult.Failure("Je n'ai pas pu lancer cet appel.", e.message)
            }
        }
    }

    /** SMS : envoi réel par Nexus, ou composeur pré-rempli en repli. */
    class AndroidSmsLauncher(private val context: Context) : SmsLauncher {
        override fun compose(recipientAddress: String, body: String): ToolResult = try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$recipientAddress")).apply {
                putExtra("sms_body", body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            ToolResult.Success("J'ai préparé le SMS. Vérifie et envoie-le depuis l'application de messagerie.")
        } catch (e: ActivityNotFoundException) {
            ToolResult.Unavailable("Aucune application SMS n'est disponible sur cet appareil.")
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu préparer le SMS.", e.message)
        }

        /**
         * Envoi réel (SmsManager) : le message part, il n'attend plus de
         * validation à l'écran. Permission SEND_SMS demandée une seule fois.
         */
        override fun send(recipientAddress: String, body: String): ToolResult {
            if (context.checkSelfPermission(android.Manifest.permission.SEND_SMS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return ToolResult.PermissionRequired(
                    "Pour envoyer le SMS moi-même, autorise « Envoyer des SMS ».",
                    android.Manifest.permission.SEND_SMS,
                )
            }
            return try {
                val manager = if (android.os.Build.VERSION.SDK_INT >= 31) {
                    context.getSystemService(android.telephony.SmsManager::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    android.telephony.SmsManager.getDefault()
                }
                val parts = manager.divideMessage(body)
                if (parts.size <= 1) {
                    manager.sendTextMessage(recipientAddress, null, body, null, null)
                } else {
                    manager.sendMultipartTextMessage(recipientAddress, null, parts, null, null)
                }
                ToolResult.Success("SMS envoyé à $recipientAddress.")
            } catch (e: SecurityException) {
                ToolResult.PermissionRequired(
                    "Android refuse l'envoi du SMS : autorise les SMS.",
                    android.Manifest.permission.SEND_SMS,
                )
            } catch (e: Exception) {
                ToolResult.Failure("Je n'ai pas pu envoyer ce SMS.", e.message)
            }
        }
    }

    /** ACTION_SENDTO mailto: — aucun compte ni mot de passe gérés par Nexus. */
    class AndroidEmailLauncher(private val context: Context) : EmailLauncher {
        override fun compose(to: String, subject: String, body: String): ToolResult = try {
            val intent = Intent(Intent.ACTION_SENDTO).apply {
                this.data = Uri.parse("mailto:")
                putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            ToolResult.Success("J'ai préparé l'e-mail. Vérifie et envoie-le depuis ton application mail.")
        } catch (e: ActivityNotFoundException) {
            ToolResult.Unavailable("Aucune application e-mail n'est disponible sur cet appareil.")
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu préparer l'e-mail.", e.message)
        }
    }

    // --- Navigateur ----------------------------------------------------------------------

    /** ACTION_VIEW http(s) — pas de WebView intégré. */
    class AndroidBrowserLauncher(private val context: Context) : BrowserLauncher {
        override fun openUrl(url: String): ToolResult = try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            ToolResult.Success("J'ai ouvert la page dans ton navigateur.")
        } catch (e: ActivityNotFoundException) {
            ToolResult.Unavailable("Aucun navigateur n'est disponible sur cet appareil.")
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu ouvrir cette page.", e.message)
        }
    }

    // --- Contacts ------------------------------------------------------------------------

    /** ContentResolver + ContactsContract ; ambiguïtés jamais tranchées en silence. */
    class AndroidContactResolver(private val context: Context) : ContactResolver {

        private fun hasPermission(): Boolean =
            context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) ==
                PackageManager.PERMISSION_GRANTED

        override fun find(query: String): Match {
            if (!hasPermission()) return Match.PermissionMissing

            val wanted = ActionParsers.normalizeName(query)
            if (wanted.isEmpty()) return Match.None

            val numbers = mutableMapOf<Long, MutableSet<String>>()
            val names = mutableMapOf<Long, String>()
            try {
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        val name = cursor.getString(1) ?: continue
                        val number = cursor.getString(2) ?: continue
                        val normalized = ActionParsers.normalizeName(name)
                        if (normalized.contains(wanted)) {
                            numbers.getOrPut(id) { mutableSetOf() }.add(number)
                            names[id] = name
                        }
                    }
                }
            } catch (e: SecurityException) {
                return Match.PermissionMissing
            } catch (e: Exception) {
                return Match.Error("lecture des contacts impossible : ${e.javaClass.simpleName}")
            }

            if (numbers.isEmpty()) return Match.None

            if (numbers.size > 1) {
                val displayNames = names.values.distinct()
                return Match.Ambiguous(displayNames.first(), displayNames)
            }
            val id = numbers.keys.first()
            val name = names[id] ?: return Match.None
            val contactNumbers = numbers[id]?.toList().orEmpty()
            return when {
                contactNumbers.size > 1 -> Match.MultipleNumbers(name, contactNumbers)
                else -> Match.Unique(name, contactNumbers.first())
            }
        }
    }

    // --- Rappels (AlarmManager + ReminderReceiver) ----------------------------------------

    /** AlarmManager setExactAndAllowWhileIdle ; POST_NOTIFICATIONS vérifié côté récepteur. */
    class AndroidReminderScheduler(private val context: Context) : ReminderScheduler {

        override fun schedule(id: Int, fireAtMillis: Long, title: String, body: String): ToolResult = try {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = pendingIntent(context, id, title, body)
            if (exactAlarmsAllowed(am)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAtMillis, pi)
                ToolResult.Success("Rappel programmé.")
            } else {
                // Autorisation « alarmes et rappels » non accordée : avec une
                // cible SDK 35, Android ne l'accorde plus d'office, et
                // setExactAndAllowWhileIdle lève SecurityException. On
                // programme quand même, en mode tolérant : un rappel
                // approximatif vaut mieux qu'un rappel qui n'arrive jamais.
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAtMillis, pi)
                ToolResult.Success(
                    "Rappel programmé (heure approximative). Autorise « Alarmes et rappels » " +
                        "dans les réglages pour une précision à la minute.",
                )
            }
        } catch (e: SecurityException) {
            ToolResult.PermissionRequired(
                "Android refuse de programmer ce rappel : autorise « Alarmes et rappels » dans les réglages.",
                "android.permission.SCHEDULE_EXACT_ALARM",
            )
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu programmer ce rappel.", e.message)
        }

        /** Android 12+ : « alarmes exactes » n'est plus accordée d'office. */
        private fun exactAlarmsAllowed(am: AlarmManager): Boolean =
            android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()

        override fun scheduledIds(): List<Int> = emptyList() // AlarmManager ne liste pas les alarmes
    }

    /** PendingIntent sécurisé (IMMUTABLE) vers le récepteur de rappel. */
    fun pendingIntent(context: Context, id: Int, title: String, body: String): PendingIntent {
        val intent = Intent(context, AndroidReminderReceiver::class.java).apply {
            putExtra(AndroidReminderReceiver.EXTRA_TITLE, title)
            putExtra(AndroidReminderReceiver.EXTRA_BODY, body)
            putExtra(AndroidReminderReceiver.EXTRA_ID, id)
        }
        return PendingIntent.getBroadcast(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    // --- Calendrier ---------------------------------------------------------------------------

    /** ACTION_INSERT : l'utilisateur vérifie puis enregistre — jamais d'écriture directe. */
    class AndroidCalendarLauncher(private val context: Context) : CalendarLauncher {
        override fun insert(
            startMillis: Long,
            endMillis: Long,
            title: String,
            description: String?,
            location: String?,
        ): ToolResult = try {
            val intent = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI).apply {
                putExtra(CalendarContract.Events.TITLE, title)
                description?.let { putExtra(CalendarContract.Events.DESCRIPTION, it) }
                location?.let { putExtra(CalendarContract.Events.EVENT_LOCATION, it) }
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMillis)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            ToolResult.Success("J'ai préparé l'événement. Vérifie et enregistre-le dans ton calendrier.")
        } catch (e: ActivityNotFoundException) {
            ToolResult.Unavailable("Aucune application calendrier n'est disponible sur cet appareil.")
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu préparer l'événement.", e.message)
        }
    }

    // --- Média -------------------------------------------------------------------------------------

    /**
     * Contrôle média Phase H : touches média système via AudioManager
     * (best-effort honnête). Le contrôle fin par MediaController nécessite
     * une NotificationListenerService active — hors périmètre Phase H.
     */
    class AndroidMediaControllerGateway(private val context: Context) : MediaControllerGateway {

        override fun activeSession(): Any? {
            // Sans NotificationListener active, pas de session identifiable :
            // le best-effort par touches média système prend le relais.
            return null
        }

        override fun canControlWithoutSession(): Boolean = true // touches média système

        override fun sendCommand(session: Any?, command: String): Boolean = try {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val keyCode = when (command) {
                "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                "skipToNext" -> KeyEvent.KEYCODE_MEDIA_NEXT
                "skipToPrevious" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                else -> return false
            }
            // media_button en deux temps : DOWN puis UP (UP seul ne déclenche
            // pas toujours la commande côté apps média).
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            true
        } catch (e: Exception) {
            false
        }

        override fun availableCommands(session: Any?): List<String> =
            listOf("play", "pause", "skipToNext", "skipToPrevious")
    }
}
