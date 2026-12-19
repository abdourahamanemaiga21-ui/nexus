package com.nexus.assistant.android

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.provider.Settings
import com.nexus.assistant.core.ToolResult
import com.nexus.assistant.core.tools.DeviceControl
import com.nexus.assistant.core.tools.SpaceItem
import com.nexus.assistant.core.tools.SpaceReport
import com.nexus.assistant.core.vision.ScreenAction
import com.nexus.assistant.core.web.PageText
import com.nexus.assistant.core.web.WebText
import java.io.File

/**
 * Partie 6 — exécution Android des nouvelles commandes.
 *
 * Chaque méthode produit un [ToolResult] honnête : quand Android interdit une
 * action à une application normale (Wi-Fi, données mobiles, mode avion,
 * luminosité…), Nexus ouvre le panneau système et le dit clairement au lieu de
 * prétendre avoir basculé le réglage. Tout ce qui est possible réellement
 * (silencieux, caméra, enregistrement audio, notifications, fichiers,
 * verrouillage, SMS différé, devises) l'est sans détour.
 */
class NexusQuickAndroid(private val context: Context) {

    private companion object {
        /** Connexion à une page web : 8 s, jamais plus. */
        const val PAGE_CONNECT_TIMEOUT_MS = 8_000

        /** Lecture de la page : 12 s, jamais plus. */
        const val PAGE_READ_TIMEOUT_MS = 12_000

        /** Octets lus au maximum : 1 Mo (au-delà, ce n'est plus un article). */
        const val PAGE_MAX_BYTES = 1_000_000
    }

    // --- Radio (Wi-Fi / Bluetooth / données / mode avion) ---------------------

    /**
     * Bascule demandée d'une radio. Depuis Android 10, une application normale
     * ne peut plus couper le Wi-Fi ni les données : le panneau système est
     * ouvert, avec la consigne exacte. Bluetooth reste pilotable sur les
     * versions où Android l'autorise encore.
     */
    fun toggleRadio(radio: com.nexus.assistant.core.tools.Radio, on: Boolean?, french: Boolean): ToolResult {
        val action = when (radio) {
            com.nexus.assistant.core.tools.Radio.WIFI -> Settings.ACTION_WIFI_SETTINGS
            com.nexus.assistant.core.tools.Radio.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS
            com.nexus.assistant.core.tools.Radio.MOBILE_DATA -> Settings.ACTION_DATA_ROAMING_SETTINGS
            com.nexus.assistant.core.tools.Radio.AIRPLANE -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
        }
        val label = when (radio) {
            com.nexus.assistant.core.tools.Radio.WIFI -> if (french) "Wi-Fi" else "Wi-Fi"
            com.nexus.assistant.core.tools.Radio.BLUETOOTH -> "Bluetooth"
            com.nexus.assistant.core.tools.Radio.MOBILE_DATA ->
                if (french) "données mobiles" else "mobile data"
            com.nexus.assistant.core.tools.Radio.AIRPLANE -> if (french) "mode avion" else "airplane mode"
        }
        val wanted = when (on) {
            true -> if (french) "activer" else "turn on"
            false -> if (french) "désactiver" else "turn off"
            null -> if (french) "régler" else "change"
        }
        return try {
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // Android 10+ : panneau rapide dédié quand il existe.
            if (Build.VERSION.SDK_INT >= 29 && radio == com.nexus.assistant.core.tools.Radio.WIFI) {
                runCatching { context.startActivity(Intent(Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .getOrElse { context.startActivity(intent) }
            } else {
                context.startActivity(intent)
            }
            ToolResult.Success(
                if (french) {
                    "Android interdit à une application de $wanted le $label elle-même. " +
                        "J'ai ouvert le réglage : bascule-le d'un geste, Nexus ne peut pas le faire à ta place."
                } else {
                    "Android forbids an app from toggling $label itself. " +
                        "I opened the setting: flip it once, Nexus can't do it for you."
                },
            )
        } catch (e: Exception) {
            ToolResult.Failure(
                if (french) "Je n'ai pas pu ouvrir le réglage $label." else "I couldn't open the $label setting.",
                e.message,
            )
        }
    }

    // --- Silencieux / ne pas déranger ----------------------------------------

    /**
     * Ringer mode réel. Android 6+ exige l'accès « Ne pas déranger » pour
     * passer en silencieux : sans cet accès, Nexus ouvre l'écran qui l'accorde
     * et ne prétend rien avoir changé.
     */
    fun silence(mode: com.nexus.assistant.core.tools.SilenceMode, french: Boolean): ToolResult {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val notifications = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val dndAccess = notifications.isNotificationPolicyAccessGranted
        return try {
            when (mode) {
                com.nexus.assistant.core.tools.SilenceMode.NORMAL -> {
                    audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
                    if (dndAccess) notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                    ToolResult.Success(if (french) "Sonnerie réactivée." else "Ringer back on.")
                }
                com.nexus.assistant.core.tools.SilenceMode.VIBRATE -> {
                    audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                    if (dndAccess) notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                    ToolResult.Success(if (french) "Mode vibreur activé." else "Vibrate mode on.")
                }
                com.nexus.assistant.core.tools.SilenceMode.SILENT -> {
                    if (!dndAccess) {
                        openDndAccess()
                        return ToolResult.Unavailable(
                            if (french) {
                                "Android exige l'accès « Ne pas déranger » pour couper le son. " +
                                    "J'ai ouvert l'écran : autorise Nexus, puis redemande."
                            } else {
                                "Android requires “Do not disturb” access to mute. " +
                                    "I opened the screen: allow Nexus, then ask again."
                            },
                        )
                    }
                    audio.ringerMode = AudioManager.RINGER_MODE_SILENT
                    ToolResult.Success(if (french) "Téléphone en silencieux." else "Phone muted.")
                }
                com.nexus.assistant.core.tools.SilenceMode.DO_NOT_DISTURB -> {
                    if (!dndAccess) {
                        openDndAccess()
                        return ToolResult.Unavailable(
                            if (french) {
                                "L'accès « Ne pas déranger » manque encore. Autorise Nexus dans l'écran ouvert, puis redemande."
                            } else {
                                "“Do not disturb” access is still missing. Allow Nexus on the opened screen, then ask again."
                            },
                        )
                    }
                    notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                    ToolResult.Success(
                        if (french) "Ne pas déranger activé (prioritaires seulement)."
                        else "Do not disturb on (priority only).",
                    )
                }
            }
        } catch (e: Exception) {
            ToolResult.Failure(
                if (french) "Android a refusé ce changement de son." else "Android refused the sound change.",
                e.message,
            )
        }
    }

    private fun openDndAccess() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    // --- Caméra / enregistrement audio ---------------------------------------

    /**
     * Photo et vidéo : Nexus ouvre l'application appareil photo du téléphone
     * (aucun accès silencieux à la caméra). Audio : vrai enregistrement dans
     * le dossier privé de Nexus, démarré/arrêté par la même commande.
     */
    fun camera(mode: com.nexus.assistant.core.tools.CaptureMode, french: Boolean): ToolResult = try {
        when (mode) {
            com.nexus.assistant.core.tools.CaptureMode.PHOTO -> {
                context.startActivity(
                    Intent(MediaStore.ACTION_IMAGE_CAPTURE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                ToolResult.Success(if (french) "Appareil photo ouvert : déclenche la prise de vue." else "Camera open: take the shot.")
            }
            com.nexus.assistant.core.tools.CaptureMode.VIDEO -> {
                context.startActivity(
                    Intent(MediaStore.ACTION_VIDEO_CAPTURE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                ToolResult.Success(if (french) "Caméra vidéo ouverte : démarre l'enregistrement." else "Video camera open: start recording.")
            }
            com.nexus.assistant.core.tools.CaptureMode.AUDIO -> toggleAudioRecording(french)
        }
    } catch (e: Exception) {
        ToolResult.Failure(
            if (french) "Aucune application caméra n'a répondu." else "No camera app answered.",
            e.message,
        )
    }

    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null

    private fun toggleAudioRecording(french: Boolean): ToolResult {
        val current = recorder
        if (current != null) {
            return try {
                current.stop()
                current.release()
                recorder = null
                val file = recordingFile
                recordingFile = null
                ToolResult.Success(
                    if (french) "Enregistrement audio terminé : ${file?.name ?: "fichier"}."
                    else "Audio recording saved: ${file?.name ?: "file"}.",
                )
            } catch (e: Exception) {
                runCatching { current.release() }
                recorder = null
                ToolResult.Failure(
                    if (french) "L'enregistrement audio n'a pas pu être finalisé." else "The audio recording couldn't be finalised.",
                    e.message,
                )
            }
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return ToolResult.PermissionRequired(
                if (french) "Le micro n'est pas autorisé." else "Microphone isn't allowed.",
                Manifest.permission.RECORD_AUDIO,
            )
        }
        return try {
            val dir = File(context.filesDir, "recordings").apply { mkdirs() }
            val file = File(dir, "note-${System.currentTimeMillis()}.m4a")
            val rec = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setOutputFile(file.absolutePath)
            rec.prepare()
            rec.start()
            recorder = rec
            recordingFile = file
            ToolResult.Success(
                if (french) "J'enregistre. Redis « arrête l'enregistrement » pour sauvegarder."
                else "Recording. Say “stop recording” to save.",
            )
        } catch (e: Exception) {
            runCatching { recorder?.release() }
            recorder = null
            ToolResult.Failure(
                if (french) "Je n'ai pas pu démarrer l'enregistrement audio." else "I couldn't start audio recording.",
                e.message,
            )
        }
    }

    // --- Lire à voix haute ----------------------------------------------------

    /**
     * Texte à lire : l'écran courant s'il est lisible (accessibilité), sinon
     * le contenu texte d'une URL. Le texte retourné est parlé par le moteur
     * TTS du ViewModel — aucune voix parallèle n'est créée ici.
     */
    fun readAloudText(url: String?, french: Boolean): ToolResult {
        if (url.isNullOrBlank()) {
            val screen = runCatching { AndroidScreenGateway(context).readScreenText(4000) }.getOrNull()
            return if (screen.isNullOrBlank()) {
                ToolResult.Unavailable(
                    if (french) {
                        "Je ne peux pas lire cet écran : l'accessibilité Nexus n'est pas active. " +
                            "Active-la dans Réglages → Accessibilité → Nexus, ou donne-moi un lien."
                    } else {
                        "I can't read this screen: Nexus accessibility isn't on. " +
                            "Enable it in Settings → Accessibility → Nexus, or give me a link."
                    },
                )
            } else {
                ToolResult.Success(screen)
            }
        }
        return try {
            val text = fetchReadableText(url)
            if (text.isBlank()) {
                ToolResult.NotFound(if (french) "Cette page ne contient pas de texte lisible." else "This page has no readable text.")
            } else {
                ToolResult.Success(text)
            }
        } catch (e: Exception) {
            ToolResult.Failure(
                if (french) "Je n'ai pas pu ouvrir cette page." else "I couldn't open that page.",
                e.message,
            )
        }
    }

    /**
     * Texte lisible d'une page, pour l'IA (« résume cet article <lien> »).
     *
     * Avant, le lien brut partait à l'IA, qui ne pouvait pas l'ouvrir : elle
     * inventait alors un résumé plausible. Le contenu réel est maintenant
     * téléchargé ici, hors du thread principal (l'appelant l'exécute sur IO).
     *
     * Garde-fous : http/https seulement, 8 s de connexion, 12 s de lecture,
     * 1 Mo lu au maximum, 12 000 caractères rendus, coupés à une fin de phrase.
     * Retourne null si la page est illisible (schéma refusé, réseau, vide) —
     * l'appelant n'envoie alors JAMAIS le lien à l'IA comme s'il en était le
     * contenu.
     */
    fun fetchPageText(url: String, french: Boolean): PageText? {
        val target = url.trim()
        val scheme = runCatching { java.net.URI(target).scheme?.lowercase() }.getOrNull()
        if (scheme != "http" && scheme != "https") return null
        val readable = runCatching {
            fetchReadableText(
                url = target,
                maxChars = WebText.MAX_PAGE_CHARS,
                connectTimeoutMs = PAGE_CONNECT_TIMEOUT_MS,
                readTimeoutMs = PAGE_READ_TIMEOUT_MS,
                maxBytes = PAGE_MAX_BYTES,
                language = if (french) "fr" else "en",
            )
        }.getOrNull()
        if (readable.isNullOrBlank()) return null
        return WebText.truncateAtSentence(readable, WebText.MAX_PAGE_CHARS)
    }

    /** Récupère une page et retire le balisage (lecture seule, bornée). */
    private fun fetchReadableText(
        url: String,
        maxChars: Int = 4_000,
        connectTimeoutMs: Int = 8_000,
        readTimeoutMs: Int = 8_000,
        maxBytes: Int = PAGE_MAX_BYTES,
        language: String = "fr",
    ): String {
        val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        connection.connectTimeout = connectTimeoutMs
        connection.readTimeout = readTimeoutMs
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Nexus Android)")
        connection.setRequestProperty("Accept-Language", language)
        val html = try {
            // Lecture BORNÉE : une page infinie ou un gros fichier ne doit pas
            // remplir la mémoire du téléphone.
            connection.inputStream.use { input ->
                val buffer = ByteArray(16 * 1024)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (total < maxBytes) {
                    val read = input.read(buffer, 0, minOf(buffer.size, maxBytes - total))
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    total += read
                }
                String(out.toByteArray(), Charsets.UTF_8)
            }
        } finally {
            connection.disconnect()
        }
        val withoutScripts = html
            .replace(Regex("(?is)<(script|style|noscript)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?is)<br\\s*/?>"), "\n")
            .replace(Regex("(?is)</p>"), "\n")
            .replace(Regex("(?s)<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("\\s+"), " ")
        return withoutScripts.take(maxChars).trim()
    }

    // --- Notifications --------------------------------------------------------

    /** Notifications récentes, éventuellement filtrées par application. */
    fun notifications(app: String?, french: Boolean): ToolResult {
        if (!NexusNotificationListener.enabled(context)) {
            return try {
                context.startActivity(
                    Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                ToolResult.Unavailable(
                    if (french) {
                        "Pour lire tes notifications, Android exige l'accès aux notifications. " +
                            "J'ai ouvert l'écran : autorise Nexus, puis redemande."
                    } else {
                        "To read your notifications, Android requires notification access. " +
                            "I opened the screen: allow Nexus, then ask again."
                    },
                )
            } catch (e: Exception) {
                ToolResult.Unavailable(
                    if (french) "L'accès aux notifications n'est pas autorisé." else "Notification access isn't granted.",
                )
            }
        }
        val all = NexusNotificationListener.recent()
        val filtered = if (app.isNullOrBlank()) all else all.filter { it.app.contains(app, true) }
        if (filtered.isEmpty()) {
            return ToolResult.Success(
                if (french) "Aucune notification récente${app?.let { " pour $it" } ?: ""}."
                else "No recent notifications${app?.let { " for $it" } ?: ""}.",
            )
        }
        val head = if (french) "Notifications récentes :" else "Recent notifications:"
        val lines = filtered.take(12).joinToString("\n") { "• ${it.app} — ${it.title}: ${it.text}" }
        return ToolResult.Success("$head\n$lines")
    }

    // --- WhatsApp vocal -------------------------------------------------------

    /**
     * WhatsApp n'expose aucune API pour envoyer un vocal : Nexus ouvre la
     * conversation exacte et le dit. L'utilisateur garde le geste du micro.
     */
    fun whatsAppVoice(contact: String, french: Boolean): ToolResult {
        val digits = contact.filter { it.isDigit() }
        val url = if (digits.length >= 6) "https://wa.me/$digits" else "https://wa.me/?text="
        return try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            ToolResult.Success(
                if (french) {
                    "J'ai ouvert WhatsApp sur la conversation. Pour un vocal, maintiens le micro : " +
                        "WhatsApp n'autorise aucune application à envoyer un vocal à ta place."
                } else {
                    "I opened the WhatsApp chat. For a voice note, hold the mic: " +
                        "WhatsApp doesn't let any app send a voice message for you."
                },
            )
        } catch (e: Exception) {
            ToolResult.NotFound(
                if (french) "WhatsApp n'est pas installé, ou la conversation n'a pas pu s'ouvrir."
                else "WhatsApp isn't installed, or the chat couldn't open.",
            )
        }
    }

    // --- Fichiers / espace ----------------------------------------------------

    /** Recherche dans le stockage partagé (images et documents visibles). */
    fun findFiles(query: String, imagesOnly: Boolean, french: Boolean): ToolResult {
        return try {
            val results = mutableListOf<String>()
            if (imagesOnly) {
                context.contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME),
                    "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?",
                    arrayOf("%$query%"),
                    "${MediaStore.Images.Media.DATE_ADDED} DESC",
                )?.use { cursor ->
                    val nameCol = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                    val idCol = cursor.getColumnIndex(MediaStore.Images.Media._ID)
                    while (cursor.moveToNext() && results.size < 15) {
                        val id = cursor.getLong(idCol)
                        val name = cursor.getString(nameCol)
                        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                        results += "$name — $uri"
                    }
                }
            } else {
                context.contentResolver.query(
                    MediaStore.Files.getContentUri("external"),
                    arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME),
                    "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?",
                    arrayOf("%$query%"),
                    null,
                )?.use { cursor ->
                    val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                    while (cursor.moveToNext() && results.size < 15) {
                        results += cursor.getString(nameCol)
                    }
                }
            }
            if (results.isEmpty()) {
                ToolResult.NotFound(
                    if (french) "Aucun fichier ne correspond à « $query »."
                    else "No file matches “$query”.",
                )
            } else {
                ToolResult.Success(
                    (if (french) "Fichiers trouvés :" else "Files found:") + "\n" +
                        results.joinToString("\n") { "• $it" },
                )
            }
        } catch (e: Exception) {
            ToolResult.Failure(
                if (french) "Je n'ai pas pu chercher dans le stockage." else "I couldn't search storage.",
                e.message,
            )
        }
    }

    /**
     * Plus gros consommateurs d'espace accessibles : tailles réelles des
     * applications installées et des caches de Nexus. Les données privées des
     * autres applications ne sont pas lisibles sans permission spéciale ; le
     * résultat le dit sans inventer.
     */
    fun freeSpace(french: Boolean): ToolResult {
        return try {
            val items = mutableListOf<SpaceItem>()
            val pm = context.packageManager
            pm.getInstalledApplications(0).forEach { info ->
                val apk = runCatching { File(info.sourceDir).length() }.getOrDefault(0L)
                if (apk > 8L * 1024 * 1024) {
                    val label = runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(info.packageName)
                    items += SpaceItem(label, apk)
                }
            }
            File(context.cacheDir.path).walkTopDown().filter { it.isFile }.forEach { items += SpaceItem("Cache Nexus/${it.name}", it.length()) }
            val stat = StatFs(Environment.getDataDirectory().path)
            ToolResult.Success(SpaceReport.format(items, stat.availableBytes, french))
        } catch (e: Exception) {
            ToolResult.Failure(
                if (french) "Je n'ai pas pu calculer l'espace utilisé." else "I couldn't compute used space.",
                e.message,
            )
        }
    }

    // --- Verrouillage ---------------------------------------------------------

    /** Verrouille l'écran via l'accessibilité (Android 9+), ou le dit. */
    fun lock(secure: Boolean, french: Boolean): ToolResult {
        if (secure) {
            return ToolResult.Unavailable(
                if (french) {
                    "Android ne permet pas à une application de passer le téléphone en mode sécurisé. " +
                        "Le verrouillage d'écran, lui, fonctionne si l'accessibilité Nexus est active."
                } else {
                    "Android doesn't let an app switch the phone to secure mode. " +
                        "Screen locking works when Nexus accessibility is enabled."
                },
            )
        }
        val gateway = AndroidScreenGateway(context)
        val done = runCatching { gateway.globalAction(ScreenAction.LOCK) }.getOrDefault(false)
        return if (done) {
            ToolResult.Success(if (french) "Écran verrouillé." else "Screen locked.")
        } else {
            ToolResult.Unavailable(
                if (french) {
                    "Le verrouillage demande l'accessibilité Nexus (Réglages → Accessibilité → Nexus) et Android 9+."
                } else {
                    "Locking requires Nexus accessibility (Settings → Accessibility → Nexus) and Android 9+."
                },
            )
        }
    }

    // --- SMS différé ----------------------------------------------------------

    /**
     * Programme un SMS réel à l'instant demandé (AlarmManager exact).
     * Sans SCHEDULE_EXACT_ALARM autorisé, Nexus le dit au lieu de retarder
     * silencieusement.
     */
    fun scheduleSms(recipient: String, body: String, atMillis: Long, french: Boolean): ToolResult {
        return try {
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, NexusScheduledSmsReceiver::class.java).apply {
                putExtra(NexusScheduledSmsReceiver.EXTRA_TO, recipient)
                putExtra(NexusScheduledSmsReceiver.EXTRA_BODY, body)
            }
            val pending = PendingIntent.getBroadcast(
                context,
                (atMillis % Int.MAX_VALUE).toInt(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val exact = if (Build.VERSION.SDK_INT >= 31) alarm.canScheduleExactAlarms() else true
            if (exact) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
            } else {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
            }
            val clock = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(atMillis))
            ToolResult.Success(
                if (french) {
                    "SMS programmé pour $clock à $recipient." + if (exact) "" else " (Android peut le décaler de quelques minutes.)"
                } else {
                    "SMS scheduled for $clock to $recipient." + if (exact) "" else " (Android may delay it by a few minutes.)"
                },
            )
        } catch (e: Exception) {
            ToolResult.Failure(
                if (french) "Je n'ai pas pu programmer ce SMS." else "I couldn't schedule that SMS.",
                e.message,
            )
        }
    }

    // --- Commande différée ----------------------------------------------------

    /**
     * Programme la réexécution d'une phrase Nexus dans [delayMillis].
     * L'alarme réveille [NexusDeferredReceiver] : si Android autorise le retour
     * dans l'application, la commande part immédiatement ; sinon une
     * notification propose de l'exécuter d'un geste. Rien n'est prétendu lancé.
     */
    fun scheduleDeferred(command: String, delayMillis: Long, french: Boolean): ToolResult {
        val at = System.currentTimeMillis() + delayMillis.coerceAtLeast(1_000L)
        return try {
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, NexusDeferredReceiver::class.java).apply {
                putExtra(NexusDeferredReceiver.EXTRA_COMMAND, command)
            }
            val pending = PendingIntent.getBroadcast(
                context,
                (at % Int.MAX_VALUE).toInt(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val exact = if (Build.VERSION.SDK_INT >= 31) alarm.canScheduleExactAlarms() else true
            if (exact) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            } else {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }
            val minutes = (delayMillis / 60_000L).coerceAtLeast(0)
            ToolResult.Success(
                if (french) {
                    "C'est noté : « $command » dans $minutes minute${if (minutes > 1) "s" else ""}." +
                        if (exact) "" else " Android peut décaler de quelques minutes."
                } else {
                    "Noted: “$command” in $minutes minute${if (minutes == 1L) "" else "s"}." +
                        if (exact) "" else " Android may delay it by a few minutes."
                },
            )
        } catch (e: Exception) {
            ToolResult.Failure(
                if (french) "Je n'ai pas pu programmer cette commande." else "I couldn't schedule that command.",
                e.message,
            )
        }
    }

    // --- Devises --------------------------------------------------------------

    /**
     * Taux du jour récupéré sur une API publique, sans clé. Aucun taux
     * n'est inventé : hors ligne, l'échec est annoncé tel quel.
     */
    fun convertCurrency(amount: Double, from: String, to: String, french: Boolean): ToolResult {
        val base = currencyCode(from)
        val target = currencyCode(to)
        if (base == null || target == null) {
            return ToolResult.InvalidInput(
                if (french) "Je ne connais pas cette devise. Essaie EUR, USD, GBP, MAD ou XOF."
                else "I don't know that currency. Try EUR, USD, GBP, MAD or XOF.",
            )
        }
        return try {
            val connection = java.net.URL("https://open.er-api.com/v6/latest/$base")
                .openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            val body = try {
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
            val rate = Regex("\"$target\"\\s*:\\s*([0-9.]+)").find(body)?.groupValues?.get(1)?.toDoubleOrNull()
            if (rate == null) {
                ToolResult.Failure(
                    if (french) "Le taux du jour n'est pas disponible pour $target." else "Today's rate isn't available for $target.",
                )
            } else {
                val converted = com.nexus.assistant.core.tools.QuickCommandEngine.trimNumber(amount * rate)
                ToolResult.Success(
                    if (french) {
                        "$amount $base = $converted $target (taux du jour : 1 $base = ${com.nexus.assistant.core.tools.QuickCommandEngine.trimNumber(rate)} $target)."
                    } else {
                        "$amount $base = $converted $target (today's rate: 1 $base = ${com.nexus.assistant.core.tools.QuickCommandEngine.trimNumber(rate)} $target)."
                    },
                )
            }
        } catch (e: Exception) {
            ToolResult.Unavailable(
                if (french) "Impossible de récupérer le taux du jour : vérifie la connexion."
                else "Can't fetch today's rate: check the connection.",
            )
        }
    }

    private fun currencyCode(raw: String): String? = when (raw.lowercase().trim()) {
        "eur", "euro", "euros" -> "EUR"
        "usd", "dollar", "dollars" -> "USD"
        "gbp", "livre", "livres", "pound", "pounds" -> "GBP"
        "mad", "dirham", "dirhams" -> "MAD"
        "cad" -> "CAD"
        "xof", "fcfa", "cfa", "f cfa" -> "XOF"
        else -> null
    }
}

/** Entrée de notification retenue par le service d'écoute. */
data class NexusNotification(
    val app: String,
    val title: String,
    val text: String,
    val atMillis: Long = System.currentTimeMillis(),
)
