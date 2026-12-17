package com.liftlog.app.data.backup

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.liftlog.app.data.db.LiftLogDatabase
import com.liftlog.app.data.db.dao.BackupDao
import com.liftlog.app.data.db.entity.BodyweightMeasurementEntity
import com.liftlog.app.data.db.entity.ExerciseEntity
import com.liftlog.app.data.db.entity.RoutineExerciseEntity
import com.liftlog.app.data.db.entity.SessionExerciseEntity
import com.liftlog.app.data.db.entity.SetEntryEntity
import com.liftlog.app.data.db.entity.WorkoutRoutineEntity
import com.liftlog.app.data.db.entity.WorkoutSessionEntity
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention

/**
 * Shared fixtures for backup instrumentation tests: entity builders, a full seven-table
 * dataset (custom + archived + built-in exercises, a routine with slots, a completed weight
 * session with warm-up sets, a DURATION session, several bodyweight rows, no unfinished
 * session), and an isolated preferences DataStore per test label.
 */
internal object BackupTestData {

    const val T0: Long = 1_796_428_800_000L

    fun customExercise(id: String, archived: Boolean = false) = ExerciseEntity(
        exerciseId = id,
        name = "Test Row $id",
        category = ExerciseCategory.CORE,
        equipment = null,
        exerciseType = ExerciseType.REP_ONLY,
        loadMode = LoadMode.NO_EXTERNAL_LOAD,
        measurementMode = MeasurementMode.REPS,
        weightConvention = WeightConvention.NONE,
        defaultRepMin = 8,
        defaultRepMax = 12,
        defaultDurationMinSeconds = null,
        defaultDurationMaxSeconds = null,
        isCustom = true,
        isArchived = archived,
        createdAt = T0,
        updatedAt = T0,
    )

    fun routine(id: String = "rt-1") = WorkoutRoutineEntity(
        routineId = id,
        name = "Backup routine",
        description = "slot coverage",
        createdAt = T0,
        updatedAt = T0,
    )

    fun routineSlot(id: String, order: Int, exerciseId: String) = RoutineExerciseEntity(
        routineExerciseId = id,
        routineId = "rt-1",
        exerciseId = exerciseId,
        exerciseOrder = order,
        targetSets = 3,
        defaultRepMin = 5,
        defaultRepMax = 8,
        defaultDurationMinSeconds = null,
        defaultDurationMaxSeconds = null,
        defaultRestSeconds = 90,
    )

    /** Completed by default; unfinished sessions are built separately for refusal tests. */
    fun session(
        id: String,
        name: String,
        completedAt: Long? = T0 + 3_600_000L,
        routineId: String? = "rt-1",
    ) = WorkoutSessionEntity(
        sessionId = id,
        routineId = routineId,
        routineNameSnapshot = if (routineId == null) null else "Backup routine",
        sessionName = name,
        startedAt = T0,
        completedAt = completedAt,
        notes = null,
        createdAt = T0,
        updatedAt = completedAt ?: T0,
    )

    fun sessionExercise(
        id: String,
        sessionId: String,
        exerciseId: String,
        order: Int = 1,
        measurementMode: MeasurementMode = MeasurementMode.REPS,
        loadMode: LoadMode = LoadMode.EXTERNAL_WEIGHT,
        convention: WeightConvention = WeightConvention.COMBINED_TOTAL,
        restSeconds: Int? = null,
    ) = SessionExerciseEntity(
        sessionExerciseId = id,
        sessionId = sessionId,
        exerciseId = exerciseId,
        exerciseOrder = order,
        notes = null,
        measurementMode = measurementMode,
        loadMode = loadMode,
        weightConvention = convention,
        restSeconds = restSeconds,
    )

    fun weightSet(
        id: String,
        sessionExerciseId: String,
        number: Int,
        weightKg: Double?,
        warmup: Boolean = false,
    ) = SetEntryEntity(
        setId = id,
        sessionExerciseId = sessionExerciseId,
        setNumber = number,
        weightKg = weightKg,
        actualReps = 8,
        targetRepMin = 5,
        targetRepMax = 8,
        actualDurationSeconds = null,
        targetDurationMinSeconds = null,
        targetDurationMaxSeconds = null,
        isWarmup = warmup,
        isCompleted = true,
        rir = 2,
        createdAt = T0,
        updatedAt = T0,
    )

    fun durationSet(id: String, sessionExerciseId: String, number: Int, seconds: Int) = SetEntryEntity(
        setId = id,
        sessionExerciseId = sessionExerciseId,
        setNumber = number,
        weightKg = null,
        actualReps = null,
        targetRepMin = null,
        targetRepMax = null,
        actualDurationSeconds = seconds,
        targetDurationMinSeconds = 30,
        targetDurationMaxSeconds = 120,
        isWarmup = false,
        isCompleted = true,
        rir = null,
        createdAt = T0,
        updatedAt = T0,
    )

    fun bodyweight(id: String, kg: Double) = BodyweightMeasurementEntity(
        measurementId = id,
        measuredAt = T0,
        weightKg = kg,
        notes = null,
        createdAt = T0,
        updatedAt = T0,
    )

    /**
     * Populates all seven tables with a consistent, fully VALID dataset: custom exercise,
     * archived custom exercise, one built-in catalog exercise, a routine with two slots, a
     * completed weight session (working + warm-up sets with rep targets), a completed DURATION
     * session, three bodyweight rows, and NO unfinished session.
     */
    suspend fun populateSevenTables(database: LiftLogDatabase) {
        val dao = database.backupDao()
        val builtIn = com.liftlog.app.data.db.SeedExercises.catalog.first()
        dao.insertExercises(
            listOf(customExercise("ex-custom"), customExercise("ex-archived", archived = true), builtIn),
        )
        dao.insertRoutines(listOf(routine()))
        dao.insertRoutineExercises(
            listOf(routineSlot("re-1", 1, "ex-custom"), routineSlot("re-2", 2, builtIn.exerciseId)),
        )
        dao.insertSessions(
            listOf(session("se-weight", "Weight day"), session("se-duration", "Plank day")),
        )
        dao.insertSessionExercises(
            listOf(
                sessionExercise("sx-w1", "se-weight", "ex-custom"),
                sessionExercise(
                    "sx-d1",
                    "se-duration",
                    "ex-archived",
                    measurementMode = MeasurementMode.DURATION,
                    loadMode = LoadMode.NO_EXTERNAL_LOAD,
                    convention = WeightConvention.NONE,
                ),
            ),
        )
        dao.insertSetEntries(
            listOf(
                weightSet("st-w1", "sx-w1", 1, 20.0, warmup = true),
                weightSet("st-w2", "sx-w1", 2, 60.5),
                durationSet("st-d1", "sx-d1", 1, 90),
            ),
        )
        dao.insertBodyweightMeasurements(
            listOf(bodyweight("bw-1", 82.5), bodyweight("bw-2", 82.3), bodyweight("bw-3", 82.1)),
        )
    }

    /**
     * An isolated preferences DataStore + settings port for one test label. [SettingsFixture.close]
     * cancels the DataStore scope and deletes the backing file, so the next fixture on the same
     * label never collides with a still-active DataStore (DataStore rejects two active stores
     * on one file).
     */
    fun settingsPort(context: Context, label: String): SettingsFixture {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val file = File(context.filesDir, "test_backup_settings_$label.preferences_pb")
        val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { file },
        )
        return SettingsFixture(DataStoreBackupSettings(dataStore), scope, file)
    }
}

/** A test-scoped settings port plus the cleanup that releases its DataStore file. */
class SettingsFixture internal constructor(
    val port: DataStoreBackupSettings,
    private val scope: CoroutineScope,
    private val file: File,
) {
    /** Cancels the DataStore scope and deletes the backing preferences file. */
    fun close() {
        scope.cancel()
        file.delete()
    }
}