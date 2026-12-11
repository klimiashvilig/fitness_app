package com.liftlog.app.data.db

import androidx.room.TypeConverter
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit

/**
 * Room type converters for the domain enums (ARCHITECTURE.md §5.1): enums are stored as
 * TEXT names — never ordinals — so enum renumbering can never corrupt stored data and
 * backups/exports stay human-readable.
 *
 * Unknown stored values fail loudly (IllegalArgumentException from valueOf) rather than
 * being silently coerced: corrupt enum data must surface, not masquerade as a default.
 */
class LiftLogConverters {

    @TypeConverter
    fun fromExerciseType(value: ExerciseType): String = value.name

    @TypeConverter
    fun toExerciseType(value: String): ExerciseType = ExerciseType.valueOf(value)

    @TypeConverter
    fun fromMeasurementMode(value: MeasurementMode): String = value.name

    @TypeConverter
    fun toMeasurementMode(value: String): MeasurementMode = MeasurementMode.valueOf(value)

    @TypeConverter
    fun fromLoadMode(value: LoadMode): String = value.name

    @TypeConverter
    fun toLoadMode(value: String): LoadMode = LoadMode.valueOf(value)

    @TypeConverter
    fun fromWeightConvention(value: WeightConvention): String = value.name

    @TypeConverter
    fun toWeightConvention(value: String): WeightConvention = WeightConvention.valueOf(value)

    @TypeConverter
    fun fromExerciseCategory(value: ExerciseCategory): String = value.name

    @TypeConverter
    fun toExerciseCategory(value: String): ExerciseCategory = ExerciseCategory.valueOf(value)

    @TypeConverter
    fun fromWeightUnit(value: WeightUnit): String = value.name

    @TypeConverter
    fun toWeightUnit(value: String): WeightUnit = WeightUnit.valueOf(value)
}