package com.liftlog.app.data.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.liftlog.app.data.db.entity.BodyweightMeasurementEntity
import com.liftlog.app.data.db.entity.ExerciseEntity
import com.liftlog.app.data.db.entity.RoutineExerciseEntity
import com.liftlog.app.data.db.entity.SessionExerciseEntity
import com.liftlog.app.data.db.entity.SetEntryEntity
import com.liftlog.app.data.db.entity.WorkoutRoutineEntity
import com.liftlog.app.data.db.entity.WorkoutSessionEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Schema-coverage contract for the backup format: every column of every table in the bundled
 * Room schema `2.json` must be represented in the backup DTO (column `default_rep_min` ↔ DTO
 * property `defaultRepMin`), in BOTH directions — a column missing from a DTO, or a DTO
 * property with no column, fails this test. Adding a column to the schema without extending
 * the DTOs and mappers breaks the build's test suite here (BACKUP.md — lossless mapping).
 */
@RunWith(AndroidJUnit4::class)
class BackupSchemaCoverageTest {

    @Test
    fun everySchemaColumnIsRepresentedInTheBackupDtos() {
        // The exported Room schemas are bundled into the INSTRUMENTATION apk as assets, so
        // the schema must be read through the instrumentation context, not the app's context.
        val context = InstrumentationRegistry.getInstrumentation().context
        val schema = context.assets
            .open("com.liftlog.app.data.db.LiftLogDatabase/2.json")
            .bufferedReader()
            .use { it.readText() }
        val database = JSONObject(schema).getJSONObject("database")
        assertEquals(2, database.getInt("version"))

        val entities = database.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            val dtoClass = dtoFor(table)
            // Skip compiler-generated members (kotlinx.serialization adds a `$stable` flag and
            // a `Companion` holder); only the DTO's own properties count as covered columns.
            val dtoFields = dtoClass.declaredFields
                .filter { !it.isSynthetic && !it.name.startsWith("$") && it.name != "Companion" }
                .map { it.name }.toSet()
            val columns = entity.getJSONArray("fields")
            for (j in 0 until columns.length()) {
                val column = columns.getJSONObject(j).getString("columnName")
                val property = column.toCamelCase()
                assertTrue(
                    "Column $table.$column is missing from ${dtoClass.simpleName} as '$property'",
                    property in dtoFields,
                )
            }
            val columnProperties = (0 until columns.length())
                .map { columns.getJSONObject(it).getString("columnName").toCamelCase() }
                .toSet()
            assertEquals(
                "Table $table and ${dtoClass.simpleName} disagree on covered columns",
                columnProperties,
                dtoFields,
            )
        }
    }

    private fun dtoFor(table: String): Class<*> = when (table) {
        "exercises" -> ExerciseDto::class.java
        "workout_routines" -> RoutineDto::class.java
        "routine_exercises" -> RoutineExerciseDto::class.java
        "workout_sessions" -> SessionDto::class.java
        "session_exercises" -> SessionExerciseDto::class.java
        "set_entries" -> SetEntryDto::class.java
        "bodyweight_measurements" -> BodyweightDto::class.java
        else -> error("Unknown table in schema: $table")
    }

    /** `default_rep_min` → `defaultRepMin` — the documented DTO naming convention. */
    private fun String.toCamelCase(): String {
        val parts = split("_")
        return parts.first() + parts.drop(1).joinToString("") { it.replaceFirstChar(Char::uppercase) }
    }

    // Compile-time anchor: the DTOs map to the entity classes listed here; if an entity is
    // renamed or removed, the mappers stop compiling and this test's table stops matching.
    @Suppress("unused")
    private val entityAnchors = listOf(
        ExerciseEntity::class,
        WorkoutRoutineEntity::class,
        RoutineExerciseEntity::class,
        WorkoutSessionEntity::class,
        SessionExerciseEntity::class,
        SetEntryEntity::class,
        BodyweightMeasurementEntity::class,
    )
}