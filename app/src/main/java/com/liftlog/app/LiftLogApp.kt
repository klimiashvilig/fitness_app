package com.liftlog.app

import android.app.Application
import android.content.Context
import com.liftlog.app.data.backup.BackupExporter
import com.liftlog.app.data.backup.BackupRestorer
import com.liftlog.app.data.backup.BackupSettingsPort
import com.liftlog.app.data.backup.DataStoreBackupSettings
import com.liftlog.app.data.crypto.DatabaseKeyProvider
import com.liftlog.app.data.db.LiftLogDatabase
import com.liftlog.app.data.db.LiftLogDatabaseFactory
import com.liftlog.app.data.prefs.SettingsRepository
import com.liftlog.app.data.prefs.settingsDataStore
import com.liftlog.app.data.repo.AnalyticsRepository
import com.liftlog.app.data.repo.BodyweightRepository
import com.liftlog.app.data.repo.ExerciseRepository
import com.liftlog.app.data.repo.RoutineRepository
import com.liftlog.app.data.repo.RoomAnalyticsRepository
import com.liftlog.app.data.repo.RoomBodyweightRepository
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.data.repo.RoomRoutineRepository
import com.liftlog.app.data.repo.RoomSessionRepository
import com.liftlog.app.data.repo.SessionRepository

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

    /**
     * Test-only seam: lets instrumentation UI tests swap in an [AppContainer] backed by an
     * isolated database + key material BEFORE the first activity launch (everything in the
     * container is lazy, so the production database is never opened). `internal` — reachable
     * from the androidTest friend compilation only; production code never calls this.
     */
    internal fun replaceContainerForTesting(replacement: AppContainer) {
        container = replacement
    }
}

/**
 * Manual service locator wiring the single-`:app`-module object graph
 * (ARCHITECTURE.md §3 boundary rules). UI code obtains dependencies here, never constructs
 * them; entities never leak past the repositories (§3).
 *
 * The encrypted database and its repositories are LAZY (Task 2): nothing opens the database
 * at startup, so a [com.liftlog.app.data.db.DatabaseUnusableException] (RecoveryRequired —
 * ARCHITECTURE.md §9.2) can never crash the app before a feature actually needs data.
 * Surfacing that state in the UI is a later task; Task 2 defines and verifies the contract.
 */
/**
 * @param databaseName overrides the database file name (test isolation only; production uses
 * the [LiftLogDatabaseFactory.DEFAULT_DATABASE_NAME] default).
 * @param keyProviderOverride replaces the production Keystore key provider (test isolation
 * only — instrumentation supplies its own unique key file + Keystore alias so UI tests never
 * touch production key material).
 */
class AppContainer(
    context: Context,
    private val databaseName: String = LiftLogDatabaseFactory.DEFAULT_DATABASE_NAME,
    private val keyProviderOverride: DatabaseKeyProvider? = null,
) {

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(context.settingsDataStore)
    }

    /**
     * The encrypted LiftLog database (SQLCipher + Keystore-wrapped key,
     * ARCHITECTURE.md §9). First access performs the key lifecycle: first launch generates
     * and wraps a fresh 32-byte key; restarts unwrap it. Key loss with an existing database
     * throws [com.liftlog.app.data.db.DatabaseUnusableException] — LiftLog never creates a
     * new database over inaccessible user data (§9.2).
     */
    val database: LiftLogDatabase by lazy {
        LiftLogDatabaseFactory(
            context = context,
            keyProvider = keyProviderOverride
                ?: DatabaseKeyProvider.production(context, databaseName),
            databaseName = databaseName,
        ).create()
    }

    val exerciseRepository: ExerciseRepository by lazy {
        RoomExerciseRepository(database.exerciseDao())
    }

    val routineRepository: RoutineRepository by lazy {
        RoomRoutineRepository(database, database.routineDao())
    }

    val sessionRepository: SessionRepository by lazy {
        RoomSessionRepository(database, database.sessionDao())
    }

    val bodyweightRepository: BodyweightRepository by lazy {
        RoomBodyweightRepository(database.bodyweightDao())
    }

    /** Analytics projections for charts/records (ARCHITECTURE.md §6/§8). */
    val analyticsRepository: AnalyticsRepository by lazy {
        RoomAnalyticsRepository(database.analyticsDao())
    }

    /** Backup/restore settings seam (portable preferences + last-backup timestamp; BACKUP.md). */
    val backupSettings: BackupSettingsPort by lazy {
        DataStoreBackupSettings(context.settingsDataStore)
    }

    val backupExporter: BackupExporter by lazy {
        BackupExporter(database, database.backupDao(), backupSettings, BuildConfig.VERSION_NAME)
    }

    val backupRestorer: BackupRestorer by lazy {
        BackupRestorer(database, database.backupDao(), backupSettings)
    }
}