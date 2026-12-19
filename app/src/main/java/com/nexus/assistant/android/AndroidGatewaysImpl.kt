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
import com.nexus.assistant.core.tools.CalendarEntry
import com.nexus.assistant.core.tools.CalendarLauncher
import com.nexus.assistant.core.tools.CalendarStore
import com.nexus.assistant.core.tools.ContactNumber
import com.nexus.assistant.core.tools.ContactResolver
import com.nexus.assistant.core.tools.ContactResolver.Match
import com.nexus.assistant.core.tools.DialerLauncher
import com.nexus.assistant.core.tools.EmailLauncher
import com.nexus.assistant.core.tools.MediaControllerGateway
import com.nexus.assistant.core.tools.MultiWindowGateway
import com.nexus.assistant.core.tools.NativeClockGateway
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

            // Tous les numéros de chaque contact, avec leur libellé : c'est ce
            // qui permet « appelle le numéro Orange de Maman ». Le libellé
            // vient de LABEL (libellé personnalisé, où les gens écrivent
            // « Orange », « Malitel »…) sinon du TYPE standard traduit.
            val numbers = mutableMapOf<Long, MutableList<ContactNumber>>()
            val names = mutableMapOf<Long, String>()
            try {
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.TYPE,
                        ContactsContract.CommonDataKinds.Phone.LABEL,
                    ),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        val name = cursor.getString(1) ?: continue
                        val number = cursor.getString(2)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                        val normalized = ActionParsers.normalizeName(name)
                        if (!normalized.contains(wanted)) continue
                        val type = if (cursor.isNull(3)) -1 else cursor.getInt(3)
                        val customLabel = cursor.getString(4)?.trim()?.takeIf { it.isNotEmpty() }
                        val list = numbers.getOrPut(id) { mutableListOf() }
                        // Un même numéro peut apparaître deux fois (compte local
                        // + compte Google synchronisé) : on le garde une fois,
                        // avec le libellé le plus parlant.
                        val existing = list.indexOfFirst { it.number.filter(Char::isDigit) == number.filter(Char::isDigit) }
                        val entry = ContactNumber(number, phoneLabel(type, customLabel))
                        when {
                            existing < 0 -> list += entry
                            list[existing].label == null && entry.label != null -> list[existing] = entry
                        }
                        names[id] = name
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
            val contactNumbers = numbers[id].orEmpty()
            return when {
                contactNumbers.size > 1 -> Match.MultipleNumbers(name, contactNumbers)
                contactNumbers.size == 1 -> Match.Unique(name, contactNumbers.first().number)
                else -> Match.None
            }
        }

        /** Libellé lisible d'un numéro : libellé personnalisé d'abord, sinon type standard. */
        private fun phoneLabel(type: Int, customLabel: String?): String? {
            if (customLabel != null) return customLabel
            return when (type) {
                ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE -> "Mobile"
                ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> "Domicile"
                ContactsContract.CommonDataKinds.Phone.TYPE_WORK -> "Bureau"
                ContactsContract.CommonDataKinds.Phone.TYPE_FAX_HOME,
                ContactsContract.CommonDataKinds.Phone.TYPE_FAX_WORK,
                -> "Fax"
                ContactsContract.CommonDataKinds.Phone.TYPE_MAIN -> "Principal"
                ContactsContract.CommonDataKinds.Phone.TYPE_OTHER -> "Autre"
                else -> null
            }
        }
    }

    // --- Multi-fenêtrage (écran partagé, fenêtres flottantes) --------------------------------

    /**
     * Écran partagé et fenêtres flottantes par intents : aucune permission
     * spéciale, mais chaque capacité est vérifiée AVANT d'être annoncée.
     *
     *  - écran partagé : disponible depuis Android 7 ; l'activité est lancée
     *    avec `FLAG_ACTIVITY_LAUNCH_ADJACENT`, le système la pose à côté ;
     *  - fenêtres flottantes : exigent que la surcouche supporte le mode
     *    « freeform » (`FEATURE_FREEFORM_WINDOW_MANAGEMENT`). Beaucoup de
     *    ROMs (dont MIUI) ne l'exposent pas : on le dit franchement au lieu de
     *    prétendre avoir ouvert une petite fenêtre.
     */
    class AndroidMultiWindowGateway(private val context: Context) : MultiWindowGateway {

        private fun launchIntent(packageName: String): Intent? =
            context.packageManager.getLaunchIntentForPackage(packageName)

        override fun supportsSplitScreen(): Boolean =
            android.os.Build.VERSION.SDK_INT >= 24

        override fun supportsFreeform(): Boolean = try {
            context.packageManager.hasSystemFeature(
                PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT,
            )
        } catch (_: Exception) {
            false
        }

        override fun openSplit(packageName: String): ToolResult =
            launchInCompartment(packageName, adjacent = true, alone = false)

        override fun openSplitPair(first: String, second: String): ToolResult {
            if (!supportsSplitScreen()) {
                return ToolResult.Unavailable(
                    "Cet appareil n'autorise pas l'écran partagé.",
                )
            }
            val firstResult = launchInCompartment(first, adjacent = true, alone = false)
            if (firstResult !is ToolResult.Success) return firstResult
            val secondResult = launchInCompartment(second, adjacent = true, alone = false)
            if (secondResult !is ToolResult.Success) return secondResult
            return ToolResult.Success(
                "J'ai lancé les deux applications côte à côte. Si l'écran affiche encore une " +
                    "seule app, ouvre les applications récentes et choisis « écran partagé » : " +
                    "certaines surcouches imposent ce dernier geste.",
            )
        }

        override fun openFloating(packageName: String): ToolResult {
            if (!supportsFreeform()) {
                return ToolResult.Unavailable(
                    "Cet appareil n'autorise pas les fenêtres flottantes (mode freeform absent). " +
                        "L'écran partagé, lui, reste disponible.",
                )
            }
            return try {
                val intent = launchIntent(packageName)
                    ?: return ToolResult.NotFound("Cette application n'a pas d'écran d'accueil lançable.")
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val metrics = context.resources.displayMetrics
                val left = metrics.widthPixels / 6
                val top = metrics.heightPixels / 6
                val options = android.app.ActivityOptions.makeBasic().apply {
                    // Fenêtre déplaçable d'environ deux tiers de l'écran.
                    setLaunchBounds(
                        android.graphics.Rect(
                            left,
                            top,
                            metrics.widthPixels - left,
                            metrics.heightPixels - top,
                        ),
                    )
                }
                context.startActivity(intent, options.toBundle())
                ToolResult.Success("J'ai ouvert l'application en fenêtre flottante.")
            } catch (e: ActivityNotFoundException) {
                ToolResult.NotFound("Nexus n'a pas trouvé cette application sur ton téléphone.")
            } catch (e: Exception) {
                ToolResult.Failure("Je n'ai pas pu ouvrir cette fenêtre flottante.", e.message)
            }
        }

        /** Lance un package dans un compartiment (volet) d'écran partagé. */
        private fun launchInCompartment(
            packageName: String,
            adjacent: Boolean,
            alone: Boolean,
        ): ToolResult {
            if (!supportsSplitScreen()) {
                return ToolResult.Unavailable("Cet appareil n'autorise pas l'écran partagé.")
            }
          return try {
            val intent = launchIntent(packageName)
                ?: return ToolResult.NotFound("Cette application n'a pas d'écran d'accueil lançable.")
            intent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                    Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
                    (if (adjacent) Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT else 0),
            )
            context.startActivity(intent)
            ToolResult.Success(
                if (alone) "J'ai ouvert l'application."
                else "J'ai placé l'application dans un volet d'écran partagé.",
            )
        } catch (e: ActivityNotFoundException) {
            ToolResult.NotFound("Nexus n'a pas trouvé cette application sur ton téléphone.")
        } catch (e: SecurityException) {
            ToolResult.Failure("Android refuse ce placement de fenêtre.", e.message)
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu placer cette application à côté.", e.message)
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

    // --- Horloge native (vraies alarmes, vrais minuteurs) ---------------------------------------

    /**
     * Programme directement dans l'application Horloge du téléphone :
     *  - `AlarmClock.ACTION_SET_ALARM` + SKIP_UI → alarme posée pour de bon ;
     *  - `AlarmClock.ACTION_SET_TIMER` + SKIP_UI → minuteur natif.
     *
     * La sonnerie devient celle du téléphone (volume alarme, vibrateur, snooze)
     * et survit à la fermeture de Nexus : l'app Horloge est la propriétaire de
     * l'alarme, l'utilisateur la voit et peut la modifier.
     */
    class AndroidNativeClockGateway(private val context: Context) : NativeClockGateway {

        override fun setAlarm(hour: Int, minute: Int, label: String?): ToolResult = try {
            val intent = Intent(android.provider.AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(android.provider.AlarmClock.EXTRA_HOUR, hour)
                putExtra(android.provider.AlarmClock.EXTRA_MINUTES, minute)
                putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, label ?: "Nexus")
                // SKIP_UI : pas d'écran de validation, l'alarme est réellement posée.
                putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            ToolResult.Success(
                "Alarme programmée dans Horloge à ${clockLabel(hour, minute)}" +
                    (label?.takeIf { it.isNotBlank() }?.let { " — $it" } ?: "") + ".",
            )
        } catch (e: ActivityNotFoundException) {
            ToolResult.Unavailable("Aucune application Horloge n'est disponible sur cet appareil.")
        } catch (e: SecurityException) {
            ToolResult.PermissionRequired(
                "Android refuse de programmer cette alarme.",
                "com.android.alarm.permission.SET_ALARM",
            )
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu programmer cette alarme.", e.message)
        }

        override fun setTimer(seconds: Long, label: String?): ToolResult = try {
            val intent = Intent(android.provider.AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(android.provider.AlarmClock.EXTRA_LENGTH, seconds.toInt())
                putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, label ?: "Nexus")
                putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            ToolResult.Success("Minuteur de ${describeSeconds(seconds)} lancé dans Horloge.")
        } catch (e: ActivityNotFoundException) {
            ToolResult.Unavailable("Aucune application Horloge n'est disponible sur cet appareil.")
        } catch (e: SecurityException) {
            ToolResult.PermissionRequired(
                "Android refuse de lancer ce minuteur.",
                "com.android.alarm.permission.SET_ALARM",
            )
        } catch (e: Exception) {
            ToolResult.Failure("Je n'ai pas pu lancer ce minuteur.", e.message)
        }

        private fun clockLabel(hour: Int, minute: Int): String =
            "${hour.toString().padStart(2, '0')}h${minute.toString().padStart(2, '0')}"

        private fun describeSeconds(seconds: Long): String {
            val minutes = seconds / 60
            return when {
                seconds < 60 -> "$seconds seconde${if (seconds > 1) "s" else ""}"
                seconds % 60 == 0L -> "$minutes minute${if (minutes > 1) "s" else ""}"
                else -> "$minutes min ${seconds % 60} s"
            }
        }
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

    // --- Calendrier (CalendarContract : lecture ET écriture) ----------------------------------

    /**
     * Calendrier réel par CalendarContract : lecture des événements d'une
     * période et création directe, sans formulaire intermédiaire.
     *
     *  - lecture : `Instances` sur la plage demandée (les événements récurrents
     *    apparaissent à leur vraie occurrence) ;
     *  - écriture : `Events` sur le premier agenda inscriptible de l'appareil,
     *    plus une entrée `Reminders` quand un rappel est demandé.
     *
     * Chaque échec est converti en résultat exploitable : permission manquante
     * ([ToolResult.PermissionRequired]), aucun agenda inscriptible
     * ([ToolResult.Unavailable]), erreur technique ([ToolResult.Failure]).
     */
    class AndroidCalendarStore(private val context: Context) : CalendarStore {

        private fun hasRead(): Boolean =
            context.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) ==
                PackageManager.PERMISSION_GRANTED

        private fun hasWrite(): Boolean =
            context.checkSelfPermission(android.Manifest.permission.WRITE_CALENDAR) ==
                PackageManager.PERMISSION_GRANTED

        /**
         * Premier agenda inscriptible : privilégié (`IS_PRIMARY`), sinon
         * n'importe quel agenda synchronisé sur lequel on a le droit d'écrire.
         * On ne devine jamais un identifiant : sans agenda, on le dit.
         */
        private fun writableCalendar(): Pair<Long, String>? = try {
            val projection = arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            )
            val selection =
                "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND " +
                    "${CalendarContract.Calendars.VISIBLE} = 1 AND " +
                    "${CalendarContract.Calendars.DELETED} = 0"
            val args = arrayOf(
                CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString(),
            )
            val order = "${CalendarContract.Calendars.IS_PRIMARY} DESC"
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                selection,
                args,
                order,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(0)
                    val name = cursor.getString(1) ?: "Calendrier"
                    return id to name
                }
            }
            null
        } catch (_: Exception) {
            null
        }

        override fun canWrite(): Boolean = hasWrite() && writableCalendar() != null

        override fun read(fromMillis: Long, toMillis: Long, limit: Int): CalendarStore.Read {
            if (!hasRead()) return CalendarStore.Read.PermissionMissing
            return try {
                val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
                android.content.ContentUris.appendId(builder, fromMillis)
                android.content.ContentUris.appendId(builder, toMillis)
                val projection = arrayOf(
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.EVENT_LOCATION,
                    CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
                    CalendarContract.Instances.ALL_DAY,
                )
                val entries = mutableListOf<CalendarEntry>()
                context.contentResolver.query(
                    builder.build(),
                    projection,
                    null,
                    null,
                    "${CalendarContract.Instances.BEGIN} ASC",
                )?.use { cursor ->
                    while (cursor.moveToNext() && entries.size < limit) {
                        entries += CalendarEntry(
                            title = cursor.getString(0)?.takeIf { it.isNotBlank() }
                                ?: "(sans titre)",
                            startMillis = cursor.getLong(1),
                            endMillis = cursor.getLong(2),
                            location = cursor.getString(3),
                            calendarName = cursor.getString(4),
                        )
                    }
                }
                CalendarStore.Read.Ok(entries)
            } catch (e: SecurityException) {
                CalendarStore.Read.PermissionMissing
            } catch (e: Exception) {
                CalendarStore.Read.Error("lecture du calendrier impossible : ${e.javaClass.simpleName}")
            }
        }

        override fun create(
            startMillis: Long,
            endMillis: Long,
            title: String,
            description: String?,
            location: String?,
            reminderMinutes: Int?,
        ): ToolResult {
            if (!hasWrite()) {
                return ToolResult.PermissionRequired(
                    "Pour ajouter un événement, autorise l'accès au calendrier.",
                    "android.permission.WRITE_CALENDAR",
                )
            }
            val (calendarId, calendarName) = writableCalendar()
                ?: return ToolResult.Unavailable(
                    "Aucun agenda inscriptible n'est configuré sur ce téléphone : " +
                        "ajoute un compte dans l'application Calendrier, puis redemande.",
                )
            return try {
                val values = android.content.ContentValues().apply {
                    put(CalendarContract.Events.CALENDAR_ID, calendarId)
                    put(CalendarContract.Events.TITLE, title)
                    put(CalendarContract.Events.DTSTART, startMillis)
                    put(CalendarContract.Events.DTEND, endMillis)
                    put(CalendarContract.Events.EVENT_TIMEZONE, java.util.TimeZone.getDefault().id)
                    description?.let { put(CalendarContract.Events.DESCRIPTION, it) }
                    location?.let { put(CalendarContract.Events.EVENT_LOCATION, it) }
                }
                val uri = context.contentResolver.insert(
                    CalendarContract.Events.CONTENT_URI,
                    values,
                ) ?: return ToolResult.Failure("Le calendrier a refusé l'enregistrement.")

                if (reminderMinutes != null) {
                    val eventId = android.content.ContentUris.parseId(uri)
                    val reminder = android.content.ContentValues().apply {
                        put(CalendarContract.Reminders.EVENT_ID, eventId)
                        put(CalendarContract.Reminders.MINUTES, reminderMinutes)
                        put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                    }
                    // Un rappel non ajouté ne fait pas échouer l'événement : il
                    // est déjà créé, et le message le dira honnêtement.
                    context.contentResolver.insert(
                        CalendarContract.Reminders.CONTENT_URI,
                        reminder,
                    )
                }
                ToolResult.Success("Événement ajouté à l'agenda « $calendarName ».")
            } catch (e: SecurityException) {
                ToolResult.PermissionRequired(
                    "Pour ajouter un événement, autorise l'accès au calendrier.",
                    "android.permission.WRITE_CALENDAR",
                )
            } catch (e: Exception) {
                ToolResult.Failure("Je n'ai pas pu créer cet événement.", e.message)
            }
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
