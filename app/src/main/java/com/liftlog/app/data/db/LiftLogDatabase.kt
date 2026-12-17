package com.liftlog.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.liftlog.app.data.db.dao.AnalyticsDao
import com.liftlog.app.data.db.dao.BackupDao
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

    /** Whole-table export/restore access (BACKUP.md); adding a DAO does not change the schema. */
    abstract fun backupDao(): BackupDao

    companion object {
        /**
         * Current schema version. Bump ONLY together with an explicit migration and a
         * MigrationTestHelper test (ARCHITECTURE.md §5.4).
         *
         * Version 2 (Task 7, plan §24A.4 / ARCHITECTURE.md §20.3): the additive timed-exercise
         * migration — 12 `ALTER TABLE` columns + 5 backfill `UPDATE`s. Never destructive.
         * Version 3: the entry-unit and no-weights migration — 3 additive `ALTER TABLE`
         * columns (`set_entries.weight_unit`, `bodyweight_measurements.weight_unit` TEXT NULL;
         * `routine_exercises.no_weights` INTEGER NOT NULL DEFAULT 0). Never destructive.
         *
         * Predefined-exercise seeding (§5.4/§5.5; catalog frozen in Task 3) deliberately
         * does NOT bump this version: seeding is an idempotent `INSERT OR IGNORE` path
         * ([com.liftlog.app.data.repo.ExerciseRepository.ensureCatalogSeeded] over
         * [SeedExercises.catalog] with fixed UUIDs), which also populates an already-created
         * version-1 database. See [SeedExercises] for the full seeding lifecycle.
         */
        const val CURRENT_VERSION = 4

        /**
         * The additive v3 → v4 migration: one nullable INTEGER column on `session_exercises`
         * — the rest-between-sets seconds the session records (stored only, no timer). 
         * Pre-existing rows keep NULL; nothing is rewritten or reinterpreted.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE session_exercises ADD COLUMN rest_seconds INTEGER")
            }
        }

        /**
         * The additive v2 → v3 migration: one nullable TEXT column per weight-carrying table
         * (the unit each entry was entered in — never a conversion of the canonical kilograms)
         * and one defaulted flag per routine slot. Pre-existing rows keep NULL / 0; nothing is
         * rewritten or reinterpreted.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE set_entries ADD COLUMN weight_unit TEXT")
                db.execSQL(
                    "ALTER TABLE bodyweight_measurements ADD COLUMN weight_unit TEXT",
                )
                db.execSQL(
                    "ALTER TABLE routine_exercises ADD COLUMN " +
                        "no_weights INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        /**
         * The approved additive v1 → v2 migration (plan §24A.4 / ARCHITECTURE.md §20.3):
         * 12 new columns (4 exercises, 2 routine_exercises, 3 set_entries, 3 session_exercises
         * configuration snapshots) + 5 backfill UPDATEs. The exercise-level backfills run
         * BEFORE the three session-snapshot backfills, which copy the (already backfilled)
         * exercise configuration verbatim into every existing session exercise.
         *
         * Data preservation: every new column is nullable or defaulted; no existing value —
         * including `exercise_type` and `weight_convention` — is rewritten or reinterpreted.
         * The backfills only declare what v1 validation already guaranteed for every row
         * (plan §24A.3 mapping table).
         *
         * Unexpected legacy enum values: the `CASE` below has deliberately NO `ELSE` branch —
         * an unknown `exercise_type` yields NULL against a NOT NULL column, so the migration
         * FAILS LOUDLY instead of silently assigning an incorrect configuration.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // exercises: measurement mode, load mode, duration target defaults.
                db.execSQL(
                    "ALTER TABLE exercises ADD COLUMN measurement_mode TEXT NOT NULL DEFAULT 'REPS'",
                )
                db.execSQL(
                    "ALTER TABLE exercises ADD COLUMN load_mode TEXT NOT NULL DEFAULT 'NO_EXTERNAL_LOAD'",
                )
                db.execSQL("ALTER TABLE exercises ADD COLUMN default_duration_min_seconds INTEGER")
                db.execSQL("ALTER TABLE exercises ADD COLUMN default_duration_max_seconds INTEGER")
                // routine_exercises: duration target defaults.
                db.execSQL(
                    "ALTER TABLE routine_exercises ADD COLUMN default_duration_min_seconds INTEGER",
                )
                db.execSQL(
                    "ALTER TABLE routine_exercises ADD COLUMN default_duration_max_seconds INTEGER",
                )
                // set_entries: the atomic duration record.
                db.execSQL("ALTER TABLE set_entries ADD COLUMN actual_duration_seconds INTEGER")
                db.execSQL(
                    "ALTER TABLE set_entries ADD COLUMN target_duration_min_seconds INTEGER",
                )
                db.execSQL(
                    "ALTER TABLE set_entries ADD COLUMN target_duration_max_seconds INTEGER",
                )
                // session_exercises: the historical measurement/load-configuration snapshots.
                db.execSQL(
                    "ALTER TABLE session_exercises ADD COLUMN measurement_mode " +
                        "TEXT NOT NULL DEFAULT 'REPS'",
                )
                db.execSQL(
                    "ALTER TABLE session_exercises ADD COLUMN load_mode " +
                        "TEXT NOT NULL DEFAULT 'NO_EXTERNAL_LOAD'",
                )
                db.execSQL(
                    "ALTER TABLE session_exercises ADD COLUMN weight_convention " +
                        "TEXT NOT NULL DEFAULT 'NONE'",
                )
                // Backfill 1 — measurement mode from the legacy classification.
                db.execSQL(
                    "UPDATE exercises SET measurement_mode = 'DURATION' " +
                        "WHERE exercise_type = 'TIMED'",
                )
                // Backfill 2 — load mode from the legacy classification (no ELSE: unknown
                // legacy values fail the NOT NULL constraint rather than guessing).
                db.execSQL(
                    "UPDATE exercises SET load_mode = CASE exercise_type " +
                        "WHEN 'WEIGHTED' THEN 'EXTERNAL_WEIGHT' " +
                        "WHEN 'BODYWEIGHT_PLUS_LOAD' THEN 'BODYWEIGHT_PLUS_LOAD' " +
                        "WHEN 'BODYWEIGHT_ONLY' THEN 'BODYWEIGHT_ONLY' " +
                        "WHEN 'REP_ONLY' THEN 'NO_EXTERNAL_LOAD' " +
                        "WHEN 'TIMED' THEN 'NO_EXTERNAL_LOAD' END",
                )
                // Backfills 3–5 — session snapshots from the already-backfilled exercise rows.
                db.execSQL(
                    "UPDATE session_exercises SET measurement_mode = " +
                        "(SELECT e.measurement_mode FROM exercises e " +
                        "WHERE e.exercise_id = session_exercises.exercise_id)",
                )
                db.execSQL(
                    "UPDATE session_exercises SET load_mode = " +
                        "(SELECT e.load_mode FROM exercises e " +
                        "WHERE e.exercise_id = session_exercises.exercise_id)",
                )
                db.execSQL(
                    "UPDATE session_exercises SET weight_convention = " +
                        "(SELECT e.weight_convention FROM exercises e " +
                        "WHERE e.exercise_id = session_exercises.exercise_id)",
                )
            }
        }
    }
}