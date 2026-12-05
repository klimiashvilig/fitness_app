package com.liftlog.app

import android.app.Application
import android.content.Context
import com.liftlog.app.data.prefs.SettingsRepository
import com.liftlog.app.data.prefs.settingsDataStore

/**
 * Application entry point. Initializes the [AppContainer] (manual dependency injection —
 * no Hilt/Koin, ARCHITECTURE.md §2.2 rejected-candidates table).
 */
class LiftLogApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/**
 * Manual service locator wiring the single-`:app`-module object graph
 * (ARCHITECTURE.md §3 boundary rules). Repositories are exposed through their
 * constructor-injected DataStore; UI code obtains them here, never constructs them.
 */
class AppContainer(context: Context) {

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(context.settingsDataStore)
    }
}