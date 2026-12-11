package com.liftlog.app.data.db

import android.database.Cursor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject

/**
 * Schema-contract test (Task 2, extended for Task 7's schema version 2). The contract is that
 * the database Room creates at runtime matches the committed exported schema
 * (`app/schemas/.../<current version>.json`, bundled into the test APK as an asset) and the approved design of
 * ARCHITECTURE.md §5.2/§5.3 (plus the §20.3 Task 7 columns):
 *
 * - all seven core tables exist,
 * - every approved index exists,
 * - the foreign-key graph is exactly CASCADE for owned children and RESTRICT for exercises,
 * - `workout_sessions.routine_id` is provenance-only: NO foreign key at all,
 * - the runtime schema version equals the exported schema version.
 *
 * From the first real schema change onward (Task 3+), every migration must also get a
 * MigrationTestHelper chain test (ARCHITECTURE.md §5.4); destructive fallback stays banned.
 */
@RunWith(AndroidJUnit4::class)
class RoomSchemaTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("schema")
        database = harness.factory().create()
    }

    @After
    fun tearDown() {
        database.close()
        harness.cleanup()
    }

    @Test
    fun runtimeSchemaVersionMatchesExportedSchema() {
        val exported = readExportedSchema()
        assertEquals(
            "Exported schema version must match the database version",
            LiftLogDatabase.CURRENT_VERSION,
            exported.getJSONObject("database").getInt("version"),
        )
        // Room tracks the live schema version in the SQLite user_version pragma.
        assertEquals(
            LiftLogDatabase.CURRENT_VERSION,
            database.openHelper.writableDatabase.version,
        )
    }

    @Test
    fun allCoreTablesExist() {
        val runtimeTables = queryTables()
        val exportedTables = readExportedSchema()
            .getJSONObject("database")
            .getJSONArray("entities")
            .let { entities -> (0 until entities.length()).map { entities.getJSONObject(it).getString("tableName") } }
            .toSet()

        assertEquals(
            setOf(
                "exercises",
                "workout_routines",
                "routine_exercises",
                "workout_sessions",
                "session_exercises",
                "set_entries",
                "bodyweight_measurements",
            ),
            runtimeTables,
        )
        // The committed schema JSON must describe exactly the runtime tables.
        assertEquals(runtimeTables, exportedTables)
    }

    @Test
    fun approvedIndexesExist() {
        val expected = mapOf(
            "exercises" to listOf("index_exercises_is_archived"),
            "routine_exercises" to listOf(
                "index_routine_exercises_routine_order",
                "index_routine_exercises_exercise_id",
            ),
            "workout_sessions" to listOf(
                "index_workout_sessions_started_at",
                "index_workout_sessions_completed_at",
            ),
            "session_exercises" to listOf(
                "index_session_exercises_session_id",
                "index_session_exercises_exercise_id",
            ),
            "set_entries" to listOf(
                "index_set_entries_session_exercise_id",
                "index_set_entries_completed_warmup",
            ),
            "bodyweight_measurements" to listOf("index_bodyweight_measurements_measured_at"),
        )
        for ((table, indexes) in expected) {
            val actual = queryIndexes(table)
            assertTrue("Table $table missing indexes: $indexes (has $actual)", actual.containsAll(indexes))
        }
    }

    @Test
    fun foreignKeysFollowApprovedCascadeAndRestrictPolicy() {
        // routine_exercises: routine CASCADE, exercise RESTRICT
        val routineFks = queryForeignKeys("routine_exercises")
        assertEquals(listOf("routine_id"), routineFks["routine_id"]!!.map { it.first })
        assertEquals("CASCADE", routineFks["routine_id"]!!.first().third)
        assertEquals(listOf("exercise_id"), routineFks["exercise_id"]!!.map { it.first })
        assertEquals("RESTRICT", routineFks["exercise_id"]!!.first().third)

        // session_exercises: session CASCADE, exercise RESTRICT
        val sessionExerciseFks = queryForeignKeys("session_exercises")
        assertEquals("CASCADE", sessionExerciseFks["session_id"]!!.first().third)
        assertEquals("RESTRICT", sessionExerciseFks["exercise_id"]!!.first().third)

        // set_entries: session_exercise CASCADE
        val setFks = queryForeignKeys("set_entries")
        assertEquals("CASCADE", setFks["session_exercise_id"]!!.first().third)
    }

    @Test
    fun sessionRoutineReferenceIsProvenanceOnlyWithNoForeignKey() {
        // ARCHITECTURE.md §5.2: workout_sessions.routine_id has NO FK enforcement — deleting
        // or renaming a routine must never affect a session.
        assertEquals(
            "workout_sessions must declare no foreign keys (routine_id is provenance-only)",
            emptyList<String>(),
            queryForeignKeys("workout_sessions").keys.toList(),
        )
        // The provenance columns themselves exist.
        val columns = queryColumns("workout_sessions")
        assertTrue(columns.contains("routine_id"))
        assertTrue(columns.contains("routine_name_snapshot"))
    }

    @Test
    fun task7ColumnsExistOnAllFourTables() {
        // Task 7 (plan §24A.4 / ARCHITECTURE.md §20.3): the 12 additive v2 columns.
        val exercises = queryColumns("exercises")
        assertTrue(exercises.containsAll(
            listOf("measurement_mode", "load_mode", "default_duration_min_seconds", "default_duration_max_seconds"),
        ))
        val routineExercises = queryColumns("routine_exercises")
        assertTrue(routineExercises.containsAll(
            listOf("default_duration_min_seconds", "default_duration_max_seconds"),
        ))
        val setEntries = queryColumns("set_entries")
        assertTrue(setEntries.containsAll(
            listOf("actual_duration_seconds", "target_duration_min_seconds", "target_duration_max_seconds"),
        ))
        val sessionExercises = queryColumns("session_exercises")
        assertTrue(sessionExercises.containsAll(
            listOf("measurement_mode", "load_mode", "weight_convention"),
        ))
    }

    private fun readExportedSchema(): JSONObject {
        // The committed schemas are bundled into the TEST APK as assets (app/build.gradle.kts
        // sourceSets config), so read them from the instrumentation context — not the app
        // under test.
        val context = InstrumentationRegistry.getInstrumentation().context
        return context.assets.open("$LIFTLOG_DATABASE_SCHEMA/$CURRENT_SCHEMA_VERSION.json")
            .bufferedReader()
            .use { JSONObject(it.readText()) }
    }

    /** User-facing tables only — excludes sqlite internals and Room's `room_master_table`. */
    private fun queryTables(): Set<String> =
        database.openHelper.writableDatabase
            .query(
                "SELECT name FROM sqlite_master WHERE type = 'table' " +
                    "AND name NOT LIKE 'sqlite_%' AND name != 'room_master_table'",
            )
            .use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) } }

    private fun queryColumns(table: String): Set<String> =
        database.openHelper.writableDatabase
            .query("PRAGMA table_info($table)")
            .use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getString(1)) } }

    private fun queryIndexes(table: String): Set<String> =
        database.openHelper.writableDatabase
            .query("PRAGMA index_list($table)")
            .use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getString(1)) } }

    /** table -> list of (childColumn, parentTable, onDelete action). */
    private fun queryForeignKeys(table: String): Map<String, List<Triple<String, String, String>>> {
        val cursor: Cursor = database.openHelper.writableDatabase
            .query("PRAGMA foreign_key_list($table)")
        return cursor.use {
            val result = mutableMapOf<String, MutableList<Triple<String, String, String>>>()
            while (it.moveToNext()) {
                val parentTable = it.getString(2) // "table"
                val from = it.getString(3) // "from" (child column)
                val onDelete = it.getString(6) // "on_delete"
                result.getOrPut(from) { mutableListOf() }.add(Triple(from, parentTable, onDelete))
            }
            result
        }
    }

    companion object {
        private const val LIFTLOG_DATABASE_SCHEMA = "com.liftlog.app.data.db.LiftLogDatabase"
        private const val CURRENT_SCHEMA_VERSION = LiftLogDatabase.CURRENT_VERSION.toString()
    }
}