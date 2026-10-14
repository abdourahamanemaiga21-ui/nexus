package com.nexus.assistant

import android.app.Application

/**
 * Point d'entrée de l'application : installe le récupérateur de plantage.
 *
 * Un plantage au démarrage doit être diagnosticable même si l'application ne
 * peut plus rien afficher : la trace est déposée dans Download (voir
 * [CrashLog]), puis l'application s'arrête normalement.
 */
class NexusApp : Application() {

    override fun onCreate() {
        super.onCreate()
        CrashLog.startSession(this)
        CrashLog.mark(this, "NexusApp.onCreate")

        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { CrashLog.write(this, error) }
            previous?.uncaughtException(thread, error)
        }
    }
}
