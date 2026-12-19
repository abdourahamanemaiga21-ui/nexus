package com.nexus.assistant.core.tools

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Décide COMMENT un rappel est réellement programmé sur Android.
 *
 * Android ne propose que deux outils natifs à une heure précise :
 *  - `AlarmClock.ACTION_SET_ALARM` (HH:MM, occurrence la plus proche) ;
 *  - `AlarmClock.ACTION_SET_TIMER` (durée relative).
 * Aucun des deux ne sait viser une date au-delà de 24 h. Pour ne pas inventer
 * une capacité inexistante, la règle est donc explicite :
 *
 *  - rappel à moins de 24 h → **alarme de l'application Horloge** : vraie
 *    sonnerie du téléphone, survit à la fermeture de Nexus ;
 *  - rappel plus lointain → **événement de calendrier avec rappel Android** :
 *    la notification est émise par l'agenda à l'heure dite ;
 *  - horloge et calendrier indisponibles → notification locale de Nexus,
 *    annoncée pour ce qu'elle est.
 *
 * 100 % pur Kotlin : testable en JVM, aucune dépendance Android.
 */
object ReminderPlanner {

    /** Fenêtre dans laquelle une alarme Horloge peut viser l'instant demandé. */
    const val CLOCK_WINDOW_MILLIS: Long = 24L * 60 * 60 * 1000

    /** Durée par défaut d'un événement de calendrier utilisé comme rappel. */
    private const val CALENDAR_SLOT_MILLIS: Long = 15L * 60 * 1000

    /** Comment programmer le rappel [task] prévu à [targetMillis]. */
    sealed interface Plan {
        /** Alarme native dans Horloge (vraie sonnerie). */
        data class ClockAlarm(val hour: Int, val minute: Int, val label: String) : Plan

        /** Événement de calendrier avec rappel à l'heure dite. */
        data class CalendarEvent(
            val startMillis: Long,
            val endMillis: Long,
            val title: String,
        ) : Plan

        /** Repli : notification locale de Nexus à [atMillis]. */
        data class AppNotification(val atMillis: Long, val title: String, val body: String) : Plan
    }

    /**
     * Choisit le plan pour un rappel futur. [nowMillis] est injecté :
     * le calcul est déterministe en test.
     */
    fun plan(
        targetMillis: Long,
        task: String,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Plan {
        val label = "Rappel : ${task.ifBlank { "rappel" }}"
        val target = LocalDateTime.ofInstant(Instant.ofEpochMilli(targetMillis), zone)
        val delay = targetMillis - nowMillis
        return if (delay in 1..CLOCK_WINDOW_MILLIS) {
            // Moins de 24 h : l'occurrence suivante de HH:MM est exactement
            // l'instant demandé — l'alarme Horloge est donc fidèle.
            Plan.ClockAlarm(target.hour, target.minute, label)
        } else {
            Plan.CalendarEvent(targetMillis, targetMillis + CALENDAR_SLOT_MILLIS, label)
        }
    }

    /**
     * Message honnête une fois le rappel programmé : il dit OÙ le rappel vit
     * (Horloge, agenda, ou Nexus) et ce que l'utilisateur entendra.
     */
    fun announce(plan: Plan, described: String, fr: Boolean = true): String = when (plan) {
        is Plan.ClockAlarm -> if (fr) {
            "C'est noté. Alarme programmée dans Horloge à ${clockLabel(plan.hour, plan.minute)} " +
                "($described), avec la vraie sonnerie du téléphone."
        } else {
            "Noted. Alarm set in Clock at ${clockLabel(plan.hour, plan.minute)} ($described) " +
                "with the phone's real ringtone."
        }
        is Plan.CalendarEvent -> if (fr) {
            "C'est noté. J'ai créé un événement dans ton calendrier avec un rappel pour $described " +
                "(Android ne programme une alarme Horloge que sur les prochaines 24 h)."
        } else {
            "Noted. I created a calendar event with a reminder for $described " +
                "(Android only schedules a Clock alarm within the next 24 hours)."
        }
        is Plan.AppNotification -> if (fr) {
            "C'est noté : je te préviens moi-même $described (Horloge et calendrier indisponibles pour ce rappel)."
        } else {
            "Noted: I'll notify you myself $described (Clock and calendar unavailable for this reminder)."
        }
    }

    private fun clockLabel(hour: Int, minute: Int): String =
        "${hour.toString().padStart(2, '0')}h${minute.toString().padStart(2, '0')}"
}
