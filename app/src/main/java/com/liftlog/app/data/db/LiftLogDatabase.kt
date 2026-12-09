package com.liftlog.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.liftlog.app.data.db.dao.AnalyticsDao
import com.liftlog.app.data.db.dao.BodyweightDao
import com.liftlog.app.data.db.dao.ExerciseDao
import com.liftlog.app.data.db.dao.RoutineDao
import com.liftlog.app.data.db.dao.SessionDao
import com.liftlog.app.data.db.entity.BodyweightMeasurementEntity
import com.liftlog.app.data.db.entity.ExerciseEntity
import com.liftlog.app.data.db.entity.RoutineExerciseEntity
import com.liftlog.app.data.db.entity.SessionExerciseEntity
import com.liftlog.app.data.db.entity.SetEntryEntity
import com.liftlog.app.data.db.entity.WorkoutRoutineEntity
import com.liftlog.app.data.db.entity.WorkoutSessionEntity

/**
 * The LiftLog persistence database (ARCHITECTURE.md §5).
 *
 * Versioning rules (plan §10, ARCHITECTURE.md §5.4):
 * - Schema is exported to `app/schemas/` (committed) via the KSP `room.schemaLocation` arg.
 * - Every schema change ships an explicit, non-destructive Room migration plus a
 *   MigrationTestHelper instrumentation test.
 * - `fallbackToDestructiveMigration` is NEVER used in production builds — it would silently
 *   discard user data on any version mismatch.
 *
 * Encryption is applied by [LiftLogDatabaseFactory] via SQLCipher's SupportOpenHelperFactory;
 * this class is agnostic of the open-helper wiring (ARCHITECTURE.md §9).
 */
@Database(
    entities = [
        ExerciseEntity::class,
        WorkoutRoutineEntity::class,
        RoutineExerciseEntity::class,
        WorkoutSessionEntity::class,
        SessionExerciseEntity::class,
        SetEntryEntity::class,
        BodyweightMeasurementEntity::class,
    ],
    version = LiftLogDatabase.CURRENT_VERSION,
    exportSchema = true,
)
@TypeConverters(LiftLogConverters::class)
abstract class LiftLogDatabase : RoomDatabase() {

    abstract fun exerciseDao(): ExerciseDao

    abstract fun routineDao(): RoutineDao

    abstract fun sessionDao(): SessionDao

    abstract fun bodyweightDao(): BodyweightDao

    /** Task 6 — read-only analytics projections (charts/records); no schema impact (§8). */
    abstract fun analyticsDao(): AnalyticsDao

    companion object {
        /**
         * Current schema version. Bump ONLY together with an explicit migration and a
         * MigrationTestHelper test (ARCHITECTURE.md §5.4).
         *
         * Predefined-exercise seeding (§5.4/§5.5; catalog frozen in Task 3) deliberately
         * does NOT bump this version: seeding is an idempotent `INSERT OR IGNORE` path
         * ([com.liftlog.app.data.repo.ExerciseRepository.ensureCatalogSeeded] over
         * [SeedExercises.catalog] with fixed UUIDs), which also populates an already-created
         * version-1 database. See [SeedExercises] for the full seeding lifecycle.
         */
        const val CURRENT_VERSION = 1
    }
}