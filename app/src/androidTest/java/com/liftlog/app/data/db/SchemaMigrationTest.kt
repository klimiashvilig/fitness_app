package com.liftlog.app.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Task 7 migration chain test (plan §24A.4 / ARCHITECTURE.md §20.3): the approved additive
 * Room v1 → v2 migration on a REAL legacy database, proven with [MigrationTestHelper] against
 * the committed exported schemas (bundled into the test APK as assets).
 *
 * The helper drives a plain (unencrypted) SQLite file — migration semantics are pure SQL over
 * the Room schema; SQLCipher wrapping is orthogonal and exercised by the production-factory
 * tests. Destructive fallbacks are not used anywhere.
 *
 * Coverage (the approved fixture list):
 * - all five legacy `ExerciseType` values, including a `BODYWEIGHT_ONLY` row and a seeded-style
 *   `TIMED` row with a completion-only session;
 * - a WEIGHTED + PER_ITEM exercise with a fully populated completed session (weights, reps,
 *   exact target ranges, warm-up and completion flags);
 * - an in-progress session (snapshots backfill like any other row; the session stays resumable);
 * - exact backfill assertions for the two exercise columns and all three session snapshots;
 * - data preservation: every stored set value, weight, convention, target, timestamp, and
 *   identity survives byte-identical, and no row count changes;
 * - failure behavior: an UNEXPECTED legacy enum value aborts the migration instead of silently
 *   assigning an incorrect configuration (the CASE has no ELSE → NULL against NOT NULL).
 */
@RunWith(AndroidJUnit4::class)
class SchemaMigrationTest {

    private fun helper(): MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        LiftLogDatabase::class.java,
    )

    @Test
    fun migratesV1ToV2PreservingEverythingAndBackfillingExactly() {
        val helper = helper()
        val db = helper.createDatabase(DB_NAME, 1)
        seedLegacyV1Data(db)
        db.close()

        // The migration runs and the result validates against the committed 2.json.
        helper.runMigrationsAndValidate(DB_NAME, 2, true, LiftLogDatabase.MIGRATION_1_2)

        // Reopening the (still version-2) file through the production schema requires the
        // registered migration chain to carry it to the current version.
        val migrated = androidx.room.Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            LiftLogDatabase::class.java,
            DB_NAME,
        ).addMigrations(
            LiftLogDatabase.MIGRATION_1_2,
            LiftLogDatabase.MIGRATION_2_3,
            LiftLogDatabase.MIGRATION_3_4,
        ).build()
        val raw = migrated.openHelper.writableDatabase
        raw.use { database ->
            // ---- Exercise-level backfills (§24A.3 mapping table) ----
            // WEIGHTED + PER_ITEM
            assertExercise(
                database, EXERCISE_WEIGHTED,
                expectedMeasurement = "REPS",
                expectedLoad = "EXTERNAL_WEIGHT",
                expectedConvention = "PER_ITEM", // never rewritten
                expectedLegacyType = "WEIGHTED",
            )
            assertExercise(
                database, EXERCISE_BW_PLUS,
                "REPS", "BODYWEIGHT_PLUS_LOAD", "COMBINED_TOTAL", "BODYWEIGHT_PLUS_LOAD",
            )
            // The BODYWEIGHT_ONLY fixture — completing coverage of all five legacy values.
            assertExercise(
                database, EXERCISE_BW_ONLY,
                "REPS", "BODYWEIGHT_ONLY", "NONE", "BODYWEIGHT_ONLY",
            )
            assertExercise(
                database, EXERCISE_REP_ONLY,
                "REPS", "NO_EXTERNAL_LOAD", "NONE", "REP_ONLY",
            )
            // TIMED → DURATION / NO_EXTERNAL_LOAD (D-T7-4: existing TIMED rows become
            // duration-loggable through the mapping; exercise_type is never rewritten).
            assertExercise(
                database, EXERCISE_TIMED,
                "DURATION", "NO_EXTERNAL_LOAD", "NONE", "TIMED",
            )

            // ---- Session-exercise snapshots (backfills 3–5), all three columns ----
            assertSnapshot(
                database, SESSION_EXERCISE_WEIGHTED,
                "REPS", "EXTERNAL_WEIGHT", "PER_ITEM",
            )
            assertSnapshot(
                database, SESSION_EXERCISE_BW_PLUS,
                "REPS", "BODYWEIGHT_PLUS_LOAD", "COMBINED_TOTAL",
            )
            assertSnapshot(database, SESSION_EXERCISE_BW_ONLY, "REPS", "BODYWEIGHT_ONLY", "NONE")
            assertSnapshot(
                database, SESSION_EXERCISE_REP_ONLY,
                "REPS", "NO_EXTERNAL_LOAD", "NONE",
            )
            // The seeded-style TIMED session snapshots DURATION / NO_EXTERNAL_LOAD / NONE.
            assertSnapshot(
                database, SESSION_EXERCISE_TIMED,
                "DURATION", "NO_EXTERNAL_LOAD", "NONE",
            )
            assertSnapshot(
                database, SESSION_EXERCISE_IN_PROGRESS,
                "REPS", "BODYWEIGHT_PLUS_LOAD", "COMBINED_TOTAL",
            )

            // ---- Data preservation: the populated completed session survives identically ----
            raw.query(
                "SELECT set_id, set_number, weight_kg, actual_reps, target_rep_min, " +
                    "target_rep_max, is_warmup, is_completed, rir, created_at, updated_at, " +
                    "actual_duration_seconds, target_duration_min_seconds, " +
                    "target_duration_max_seconds FROM set_entries WHERE set_id = ?",
                arrayOf<Any?>(SET_WEIGHTED),
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(1)) // set_number
                assertEquals(70.25, cursor.getDouble(2), 0.0) // weight_kg untouched
                assertEquals(6, cursor.getInt(3)) // actual_reps untouched
                assertEquals(4, cursor.getInt(4)) // target_rep_min untouched
                assertEquals(6, cursor.getInt(5)) // target_rep_max untouched
                assertEquals(1, cursor.getInt(6)) // warm-up flag untouched
                assertEquals(1, cursor.getInt(7)) // completion untouched
                assertEquals(2, cursor.getInt(8)) // RIR untouched
                assertEquals(LEGACY_TS, cursor.getLong(9)) // created_at untouched
                assertEquals(LEGACY_TS + 5, cursor.getLong(10)) // updated_at untouched
                // Every duration column on a pre-existing row is NULL — no synthesized values.
                assertTrue(cursor.isNull(11))
                assertTrue(cursor.isNull(12))
                assertTrue(cursor.isNull(13))
            }

            // Session identity and lifecycle timestamps untouched; the in-progress session
            // stays unfinished (resumable).
            raw.query(
                "SELECT completed_at, routine_name_snapshot FROM workout_sessions " +
                    "WHERE session_id = ?",
                arrayOf<Any?>(SESSION_DONE),
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(LEGACY_TS + 99, cursor.getLong(0))
                assertEquals("Legacy Push Day", cursor.getString(1))
            }
            raw.query(
                "SELECT completed_at FROM workout_sessions WHERE session_id = ?",
                arrayOf<Any?>(SESSION_ACTIVE),
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertTrue(cursor.isNull(0)) // still in progress → resumable
            }

            // Row counts unchanged everywhere; no duration value was invented anywhere.
            assertEquals(5, count(database, "exercises"))
            assertEquals(1, count(database, "workout_routines"))
            assertEquals(1, count(database, "routine_exercises"))
            assertEquals(2, count(database, "workout_sessions"))
            assertEquals(6, count(database, "session_exercises"))
            assertEquals(5, count(database, "set_entries"))
            assertEquals(
                0,
                count(
                    database,
                    "set_entries WHERE actual_duration_seconds IS NOT NULL " +
                        "OR target_duration_min_seconds IS NOT NULL " +
                        "OR target_duration_max_seconds IS NOT NULL",
                ),
            )
            assertEquals(
                0,
                count(
                    database,
                    "exercises WHERE default_duration_min_seconds IS NOT NULL " +
                        "OR default_duration_max_seconds IS NOT NULL",
                ),
            )
            // Routine-slot duration defaults stay NULL on pre-existing rows.
            assertEquals(
                0,
                count(
                    database,
                    "routine_exercises WHERE default_duration_min_seconds IS NOT NULL " +
                        "OR default_duration_max_seconds IS NOT NULL",
                ),
            )
        }
    }

    // ---- v2 → v3 migration (entry units + no-weights flag) ----

    @Test
    fun migratesV2ToV3PreservingEverythingAndDefaultingNewColumns() {
        val helper = helper()
        val db = helper.createDatabase(V3_DB_NAME, 2)
        seedV2Data(db)
        db.close()

        // The full v1 → v2 → v3 chain runs; the result validates against the committed 3.json.
        helper.runMigrationsAndValidate(
            V3_DB_NAME,
            3,
            true,
            LiftLogDatabase.MIGRATION_1_2,
            LiftLogDatabase.MIGRATION_2_3,
        )

        val migrated = androidx.room.Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            LiftLogDatabase::class.java,
            V3_DB_NAME,
        ).addMigrations(LiftLogDatabase.MIGRATION_3_4).build()
        val raw = migrated.openHelper.writableDatabase
        raw.use { database ->
            // Every stored value survives byte-identical.
            raw.query(
                "SELECT set_number, weight_kg, actual_reps, target_rep_min, target_rep_max, " +
                    "is_warmup, is_completed, rir, created_at, updated_at, " +
                    "actual_duration_seconds FROM set_entries WHERE set_id = ?",
                arrayOf<Any?>("set-a"),
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(70.25, cursor.getDouble(1), 0.0)
                assertEquals(6, cursor.getInt(2))
                assertEquals(1, cursor.getInt(5)) // warm-up flag untouched
                assertEquals(1, cursor.getInt(6)) // completion untouched
                assertEquals(LEGACY_TS, cursor.getLong(8))
                assertEquals(LEGACY_TS + 5, cursor.getLong(9))
                assertEquals(90, cursor.getInt(10)) // duration untouched
            }
            // The new columns exist and default exactly as specified: NULL units on every
            // pre-existing row, 0 for the routine-slot flag — nothing was backfilled or guessed.
            assertEquals(
                0,
                count(
                    database,
                    "set_entries WHERE weight_unit IS NOT NULL",
                ),
            )
            assertEquals(
                0,
                count(
                    database,
                    "bodyweight_measurements WHERE weight_unit IS NOT NULL",
                ),
            )
            assertEquals(
                0,
                count(
                    database,
                    "routine_exercises WHERE no_weights <> 0",
                ),
            )
            // Identity and timestamps untouched everywhere.
            raw.query(
                "SELECT session_name, completed_at FROM workout_sessions WHERE session_id = ?",
                arrayOf<Any?>("session-a"),
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("V2 session", cursor.getString(0))
                assertEquals(LEGACY_TS + 99, cursor.getLong(1))
            }
        }
    }

    /** Seeds a minimal but complete v3 database (raw SQL against the committed 3.json). */
    private fun seedV3Data(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT INTO exercises (exercise_id, name, category, equipment, exercise_type, " +
                "weight_convention, default_rep_min, default_rep_max, measurement_mode, " +
                "load_mode, default_duration_min_seconds, default_duration_max_seconds, " +
                "is_custom, is_archived, created_at, updated_at) " +
                "VALUES ('ex-a', 'Bench Press', 'CHEST', 'Barbell', 'WEIGHTED', " +
                "'COMBINED_TOTAL', 4, 6, 'REPS', 'EXTERNAL_WEIGHT', NULL, NULL, 0, 0, ?, ?)",
            arrayOf<Any?>(LEGACY_TS, LEGACY_TS),
        )
        db.execSQL(
            "INSERT INTO workout_sessions (session_id, routine_id, routine_name_snapshot, " +
                "session_name, started_at, completed_at, notes, created_at, updated_at) " +
                "VALUES ('session-a', NULL, NULL, 'V3 session', ?, NULL, NULL, ?, ?)",
            arrayOf<Any?>(LEGACY_TS, LEGACY_TS, LEGACY_TS + 99),
        )
        db.execSQL(
            "INSERT INTO session_exercises (session_exercise_id, session_id, exercise_id, " +
                "exercise_order, notes, measurement_mode, load_mode, weight_convention) " +
                "VALUES ('se-a', 'session-a', 'ex-a', 1, NULL, 'REPS', 'EXTERNAL_WEIGHT', " +
                "'COMBINED_TOTAL')",
        )
        db.execSQL(
            "INSERT INTO set_entries (set_id, session_exercise_id, set_number, weight_kg, " +
                "weight_unit, actual_reps, target_rep_min, target_rep_max, is_warmup, " +
                "is_completed, rir, actual_duration_seconds, target_duration_min_seconds, " +
                "target_duration_max_seconds, created_at, updated_at) " +
                "VALUES ('set-a', 'se-a', 1, 70.25, 'KG', 6, 4, 6, 0, 0, NULL, NULL, NULL, " +
                "NULL, ?, ?)",
            arrayOf<Any?>(LEGACY_TS, LEGACY_TS + 5),
        )
    }

    @Test
    fun migratesV3ToV4AddingRestSecondsAsNull() {
        val helper = helper()
        val db = helper.createDatabase(V4_DB_NAME, 3)
        seedV3Data(db)
        db.close()

        // The full v1 → v2 → v3 → v4 chain runs; the result validates against 4.json.
        helper.runMigrationsAndValidate(
            V4_DB_NAME,
            4,
            true,
            LiftLogDatabase.MIGRATION_1_2,
            LiftLogDatabase.MIGRATION_2_3,
            LiftLogDatabase.MIGRATION_3_4,
        )

        val migrated = androidx.room.Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            LiftLogDatabase::class.java,
            V4_DB_NAME,
        ).build()
        val raw = migrated.openHelper.writableDatabase
        raw.use { database ->
            // The new column exists and is NULL on every pre-existing row — nothing was
            // backfilled or guessed.
            assertEquals(
                0,
                count(database, "session_exercises WHERE rest_seconds IS NOT NULL"),
            )
            // Stored values survive byte-identical; identity and timestamps untouched.
            database.query(
                "SELECT weight_kg, weight_unit, actual_reps, created_at, updated_at " +
                    "FROM set_entries WHERE set_id = ?",
                arrayOf<Any?>("set-a"),
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(70.25, cursor.getDouble(0), 0.0)
                assertEquals("KG", cursor.getString(1))
                assertEquals(6, cursor.getInt(2))
                assertEquals(LEGACY_TS, cursor.getLong(3))
                assertEquals(LEGACY_TS + 5, cursor.getLong(4))
            }
            database.query(
                "SELECT session_exercise_id, measurement_mode, load_mode, weight_convention " +
                    "FROM session_exercises WHERE session_exercise_id = ?",
                arrayOf<Any?>("se-a"),
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("REPS", cursor.getString(1))
                assertEquals("EXTERNAL_WEIGHT", cursor.getString(2))
                assertEquals("COMBINED_TOTAL", cursor.getString(3))
            }
        }
    }

    /** Seeds a minimal but complete v2 database (raw SQL against the committed 2.json). */
    private fun seedV2Data(db: SupportSQLiteDatabase) {
        db.beginTransaction()
        try {
            db.execSQL(
                "INSERT INTO exercises (exercise_id, name, category, equipment, exercise_type, " +
                    "weight_convention, default_rep_min, default_rep_max, measurement_mode, " +
                    "load_mode, default_duration_min_seconds, default_duration_max_seconds, " +
                    "is_custom, is_archived, created_at, updated_at) " +
                    "VALUES ('ex-a', 'Bench Press', 'CHEST', 'Barbell', 'WEIGHTED', " +
                    "'COMBINED_TOTAL', 4, 6, 'REPS', 'EXTERNAL_WEIGHT', NULL, NULL, 0, 0, ?, ?)",
                arrayOf<Any?>(LEGACY_TS, LEGACY_TS),
            )
            db.execSQL(
                "INSERT INTO workout_routines (routine_id, name, description, created_at, " +
                    "updated_at) VALUES ('routine-a', 'Push day', NULL, ?, ?)",
                arrayOf<Any?>(LEGACY_TS, LEGACY_TS),
            )
            db.execSQL(
                "INSERT INTO routine_exercises (routine_exercise_id, routine_id, exercise_id, " +
                    "exercise_order, target_sets, default_rep_min, default_rep_max, " +
                    "default_duration_min_seconds, default_duration_max_seconds, " +
                    "default_rest_seconds) VALUES ('slot-a', 'routine-a', 'ex-a', 1, 3, 4, 6, " +
                    "NULL, NULL, 90)",
            )
            db.execSQL(
                "INSERT INTO workout_sessions (session_id, routine_id, routine_name_snapshot, " +
                    "session_name, started_at, completed_at, notes, created_at, updated_at) " +
                    "VALUES ('session-a', 'routine-a', 'Push day', 'V2 session', ?, ?, NULL, " +
                    "?, ?)",
                arrayOf<Any?>(LEGACY_TS, LEGACY_TS + 99, LEGACY_TS, LEGACY_TS + 99),
            )
            db.execSQL(
                "INSERT INTO session_exercises (session_exercise_id, session_id, exercise_id, " +
                    "exercise_order, notes, measurement_mode, load_mode, weight_convention) " +
                    "VALUES ('se-a', 'session-a', 'ex-a', 1, NULL, 'REPS', " +
                    "'EXTERNAL_WEIGHT', 'COMBINED_TOTAL')",
            )
            db.execSQL(
                "INSERT INTO set_entries (set_id, session_exercise_id, set_number, weight_kg, " +
                    "actual_reps, target_rep_min, target_rep_max, actual_duration_seconds, " +
                    "target_duration_min_seconds, target_duration_max_seconds, is_warmup, " +
                    "is_completed, rir, created_at, updated_at) " +
                    "VALUES ('set-a', 'se-a', 1, 70.25, 6, 4, 6, 90, NULL, NULL, 1, 1, 2, ?, ?)",
                arrayOf<Any?>(LEGACY_TS, LEGACY_TS + 5),
            )
            db.execSQL(
                "INSERT INTO bodyweight_measurements (measurement_id, measured_at, weight_kg, " +
                    "notes, created_at, updated_at) VALUES ('bw-a', ?, 82.5, NULL, ?, ?)",
                arrayOf<Any?>(LEGACY_TS, LEGACY_TS, LEGACY_TS),
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Test
    fun unexpectedLegacyExerciseTypeAbortsTheMigrationInsteadOfGuessing() {
        // The approved backfill CASE deliberately has no ELSE branch: an unknown legacy value
        // resolves to NULL against the NOT NULL column, so the migration FAILS LOUDLY rather
        // than silently assigning an incorrect configuration.
        val helper = helper()
        val db = helper.createDatabase(BAD_DB_NAME, 1)
        db.beginTransaction()
        try {
            insertExercise(db, EXERCISE_WEIGHTED, "WEIGHTED", "PER_ITEM")
            insertExercise(db, "ex-unknown", "WEIGHTED_EXTRA", "NONE")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        db.close()

        try {
            helper.runMigrationsAndValidate(
                BAD_DB_NAME,
                2,
                true,
                LiftLogDatabase.MIGRATION_1_2,
            )
            fail("An unexpected legacy exercise_type must abort the migration, not guess")
        } catch (expected: Exception) {
            // The migration aborted — the failure surfaced instead of a wrong backfill.
            assertNotNull(expected.message ?: expected.toString())
        }
    }

    // ---- assertions ----

    private fun assertExercise(
        db: SupportSQLiteDatabase,
        exerciseId: String,
        expectedMeasurement: String,
        expectedLoad: String,
        expectedConvention: String,
        expectedLegacyType: String,
    ) {
        db.query(
            "SELECT measurement_mode, load_mode, weight_convention, exercise_type " +
                "FROM exercises WHERE exercise_id = ?",
            arrayOf<Any?>(exerciseId),
        ).use { cursor ->
            assertTrue("Exercise $exerciseId missing", cursor.moveToFirst())
            assertEquals(expectedMeasurement, cursor.getString(0))
            assertEquals(expectedLoad, cursor.getString(1))
            assertEquals(expectedConvention, cursor.getString(2))
            assertEquals(expectedLegacyType, cursor.getString(3)) // never rewritten
        }
    }

    private fun assertSnapshot(
        db: SupportSQLiteDatabase,
        sessionExerciseId: String,
        expectedMeasurement: String,
        expectedLoad: String,
        expectedConvention: String,
    ) {
        db.query(
            "SELECT measurement_mode, load_mode, weight_convention FROM session_exercises " +
                "WHERE session_exercise_id = ?",
            arrayOf<Any?>(sessionExerciseId),
        ).use { cursor ->
            assertTrue("Session exercise $sessionExerciseId missing", cursor.moveToFirst())
            assertEquals(expectedMeasurement, cursor.getString(0))
            assertEquals(expectedLoad, cursor.getString(1))
            assertEquals(expectedConvention, cursor.getString(2))
        }
    }

    private fun count(db: SupportSQLiteDatabase, table: String): Int {
        db.query("SELECT COUNT(*) FROM $table").use { cursor ->
            cursor.moveToFirst()
            return cursor.getInt(0)
        }
    }

    // ---- legacy v1 fixture seeding (raw SQL against the 1.json schema) ----

    private fun seedLegacyV1Data(db: SupportSQLiteDatabase) {
        db.beginTransaction()
        try {
            insertExercise(db, EXERCISE_WEIGHTED, "WEIGHTED", "PER_ITEM")
            insertExercise(db, EXERCISE_BW_PLUS, "BODYWEIGHT_PLUS_LOAD", "COMBINED_TOTAL")
            insertExercise(db, EXERCISE_BW_ONLY, "BODYWEIGHT_ONLY", "NONE")
            insertExercise(db, EXERCISE_REP_ONLY, "REP_ONLY", "NONE")
            insertExercise(db, EXERCISE_TIMED, "TIMED", "NONE")

            db.execSQL(
                "INSERT INTO workout_routines (routine_id, name, description, created_at, " +
                    "updated_at) VALUES (?, ?, NULL, ?, ?)",
                arrayOf<Any?>(ROUTINE, "Legacy Push Day", LEGACY_TS, LEGACY_TS),
            )
            db.execSQL(
                "INSERT INTO routine_exercises (routine_exercise_id, routine_id, exercise_id, " +
                    "exercise_order, target_sets, default_rep_min, default_rep_max, " +
                    "default_rest_seconds) VALUES (?, ?, ?, 1, 3, 4, 6, 90)",
                arrayOf<Any?>(SLOT, ROUTINE, EXERCISE_WEIGHTED),
            )

            // Completed session with one exercise + populated set per legacy type.
            db.execSQL(
                "INSERT INTO workout_sessions (session_id, routine_id, routine_name_snapshot, " +
                    "session_name, started_at, completed_at, notes, created_at, updated_at) " +
                    "VALUES (?, ?, ?, ?, ?, ?, NULL, ?, ?)",
                arrayOf<Any?>(SESSION_DONE, ROUTINE, "Legacy Push Day", "Legacy session", LEGACY_TS, LEGACY_TS + 99, LEGACY_TS, LEGACY_TS + 99),
            )
            insertSessionExercise(db, SESSION_EXERCISE_WEIGHTED, SESSION_DONE, EXERCISE_WEIGHTED, 1)
            insertSessionExercise(db, SESSION_EXERCISE_BW_PLUS, SESSION_DONE, EXERCISE_BW_PLUS, 2)
            insertSessionExercise(db, SESSION_EXERCISE_BW_ONLY, SESSION_DONE, EXERCISE_BW_ONLY, 3)
            insertSessionExercise(db, SESSION_EXERCISE_REP_ONLY, SESSION_DONE, EXERCISE_REP_ONLY, 4)
            // The TIMED session's sets are completion-only (exactly the v1 KI-9 state).
            insertSessionExercise(db, SESSION_EXERCISE_TIMED, SESSION_DONE, EXERCISE_TIMED, 5)

            // The populated WEIGHTED set — the preservation assertion target.
            db.execSQL(
                "INSERT INTO set_entries (set_id, session_exercise_id, set_number, weight_kg, " +
                    "actual_reps, target_rep_min, target_rep_max, is_warmup, is_completed, rir, " +
                    "created_at, updated_at) VALUES (?, ?, 1, ?, 6, 4, 6, 1, 1, 2, ?, ?)",
                arrayOf<Any?>(SET_WEIGHTED, SESSION_EXERCISE_WEIGHTED, 70.25, LEGACY_TS, LEGACY_TS + 5),
            )
            // A plain completed rep set, a warm-up set, and the completion-only TIMED set.
            insertSet(db, SET_BW_PLUS, SESSION_EXERCISE_BW_PLUS, 10.0, 12, 0)
            insertSet(db, SET_BW_ONLY, SESSION_EXERCISE_BW_ONLY, null, 20, 0)
            insertSet(db, SET_TIMED, SESSION_EXERCISE_TIMED, null, null, 0)

            // An in-progress session (resume target) with its own exercise + empty set.
            db.execSQL(
                "INSERT INTO workout_sessions (session_id, routine_id, routine_name_snapshot, " +
                    "session_name, started_at, completed_at, notes, created_at, updated_at) " +
                    "VALUES (?, NULL, NULL, ?, ?, NULL, NULL, ?, ?)",
                arrayOf<Any?>(SESSION_ACTIVE, "Legacy unfinished", LEGACY_TS + 200, LEGACY_TS + 200, LEGACY_TS + 200),
            )
            insertSessionExercise(db, SESSION_EXERCISE_IN_PROGRESS, SESSION_ACTIVE, EXERCISE_BW_PLUS, 1)
            insertSet(db, SET_IN_PROGRESS, SESSION_EXERCISE_IN_PROGRESS, null, null, 0)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun insertExercise(
        db: SupportSQLiteDatabase,
        exerciseId: String,
        exerciseType: String,
        convention: String,
    ) {
        val custom = if (exerciseId == EXERCISE_REP_ONLY) 1 else 0
        db.execSQL(
            "INSERT INTO exercises (exercise_id, name, category, equipment, exercise_type, " +
                "weight_convention, default_rep_min, default_rep_max, is_custom, is_archived, " +
                "created_at, updated_at) VALUES (?, ?, 'CHEST', NULL, ?, ?, NULL, NULL, ?, 0, ?, ?)",
            arrayOf<Any?>(exerciseId, "Legacy $exerciseType", exerciseType, convention, custom, LEGACY_TS, LEGACY_TS),
        )
    }

    private fun insertSessionExercise(
        db: SupportSQLiteDatabase,
        sessionExerciseId: String,
        sessionId: String,
        exerciseId: String,
        order: Int,
    ) {
        db.execSQL(
            "INSERT INTO session_exercises (session_exercise_id, session_id, exercise_id, " +
                "exercise_order, notes) VALUES (?, ?, ?, ?, NULL)",
            arrayOf<Any?>(sessionExerciseId, sessionId, exerciseId, order),
        )
    }

    private fun insertSet(
        db: SupportSQLiteDatabase,
        setId: String,
        sessionExerciseId: String,
        weightKg: Double?,
        actualReps: Int?,
        completed: Int,
    ) {
        db.execSQL(
            "INSERT INTO set_entries (set_id, session_exercise_id, set_number, weight_kg, " +
                "actual_reps, target_rep_min, target_rep_max, is_warmup, is_completed, rir, " +
                "created_at, updated_at) VALUES (?, ?, 1, ?, ?, NULL, NULL, 0, ?, NULL, ?, ?)",
            arrayOf<Any?>(setId, sessionExerciseId, weightKg, actualReps, completed, LEGACY_TS, LEGACY_TS),
        )
    }

    private companion object {
        const val DB_NAME = "liftlog-migration-test.db"
        const val V3_DB_NAME = "liftlog-migration-v3-test.db"
        const val V4_DB_NAME = "liftlog-migration-v4-test.db"
        const val BAD_DB_NAME = "liftlog-migration-bad.db"
        const val LEGACY_TS = 1_796_000_000_000L

        const val EXERCISE_WEIGHTED = "ex-weighted"
        const val EXERCISE_BW_PLUS = "ex-bw-plus"
        const val EXERCISE_BW_ONLY = "ex-bw-only"
        const val EXERCISE_REP_ONLY = "ex-rep-only"
        const val EXERCISE_TIMED = "ex-timed"

        const val ROUTINE = "routine-1"
        const val SLOT = "slot-1"

        const val SESSION_DONE = "session-done"
        const val SESSION_ACTIVE = "session-active"

        const val SESSION_EXERCISE_WEIGHTED = "se-weighted"
        const val SESSION_EXERCISE_BW_PLUS = "se-bw-plus"
        const val SESSION_EXERCISE_BW_ONLY = "se-bw-only"
        const val SESSION_EXERCISE_REP_ONLY = "se-rep-only"
        const val SESSION_EXERCISE_TIMED = "se-timed"
        const val SESSION_EXERCISE_IN_PROGRESS = "se-in-progress"

        const val SET_WEIGHTED = "set-weighted"
        const val SET_BW_PLUS = "set-bw-plus"
        const val SET_BW_ONLY = "set-bw-only"
        const val SET_TIMED = "set-timed"
        const val SET_IN_PROGRESS = "set-in-progress"
    }
}