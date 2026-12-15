package com.liftlog.app.domain.model

/**
 * The user's weight-unit preference (plan §5.5 "Weight units (kg / lb)", resolves KI-8).
 * Stored as the TEXT enum name in DataStore — never an ordinal (ARCHITECTURE.md §5.1).
 *
 * This is a **display/input-preference only** enum: the canonical storage unit is always
 * kilograms, unrounded (ARCHITECTURE.md §5.1). Switching units never rewrites a stored value.
 */
enum class WeightUnit {
    /** Kilograms — the canonical storage unit and the default preference. */
    KG,

    /** Pounds — converted for display and input at the UI boundary only. */
    LB,
}

/**
 * The exact conversion factor already fixed by the project architecture
 * (ARCHITECTURE.md §5.1: `kg × 2.2046226218`, display rounding only). One shared,
 * pure-Kotlin implementation — every screen converts through these functions; there are no
 * ad hoc multiplications in UI code.
 */
const val POUNDS_PER_KILOGRAM: Double = 2.2046226218

/** Canonical kilograms → display value in [unit] (full precision; rounding is display-only). */
fun displayWeightValue(kg: Double, unit: WeightUnit): Double = when (unit) {
    WeightUnit.KG -> kg
    WeightUnit.LB -> kg * POUNDS_PER_KILOGRAM
}

/** A value entered in [unit] → canonical kilograms (full precision; stored unrounded). */
fun canonicalWeightValue(value: Double, unit: WeightUnit): Double = when (unit) {
    WeightUnit.KG -> value
    WeightUnit.LB -> value / POUNDS_PER_KILOGRAM
}

/** Short unit label used in field labels, legends, and axis titles ("kg" / "lb"). */
fun weightUnitLabel(unit: WeightUnit): String = when (unit) {
    WeightUnit.KG -> "kg"
    WeightUnit.LB -> "lb"
}

/**
 * Maps a stored DataStore value to the preference, defaulting to **kilograms** when the key is
 * absent or corrupt (existing installations with no stored unit key keep kilograms — the
 * Task 5 behavior). Pure so the default rule is JVM-unit-testable and unit-testable without
 * DataStore.
 */
fun weightUnitOrDefault(storedName: String?): WeightUnit =
    storedName?.let { name -> runCatching { WeightUnit.valueOf(name) }.getOrNull() }
        ?: WeightUnit.KG

/**
 * Display rounding for a stored kilogram value: convert, then round to one decimal and drop a
 * trailing ".0" — the same visual policy `formatKg` used for kilograms in Task 5, now unit
 * aware. **Display only**: the stored value keeps full precision (ARCHITECTURE.md §5.1).
 */
fun formatWeight(kg: Double, unit: WeightUnit): String {
    val rounded = Math.round(displayWeightValue(kg, unit) * 10) / 10.0
    val magnitude = if (rounded % 1.0 == 0.0) rounded.toLong().toString() else rounded.toString()
    return "$magnitude ${weightUnitLabel(unit)}"
}

/**
 * The visible label of the contextual "copy previous set's weight" action: "Copy 40 lb".
 * [formatWeight] already carries the unit, so the unit appears EXACTLY ONCE — the single
 * source for every rendering of this action's text.
 */
fun copyPreviousWeightLabel(kg: Double, unit: WeightUnit): String = "Copy ${formatWeight(kg, unit)}"

/**
 * The accessibility description of the copy-previous-weight action; the unit appears
 * exactly once (the same rule as [copyPreviousWeightLabel]).
 */
fun copyPreviousWeightDescription(kg: Double, unit: WeightUnit): String =
    "Copy previous set's weight, ${formatWeight(kg, unit)}"

/**
 * Input-field rendering of a stored kilogram value in [unit]: convert, round to the
 * app's established two-decimal input precision, no unit suffix, no trailing ".0" (mirrors the
 * Task 5 `formatWeightForInput` policy). Stored values stay unrounded — this never writes back.
 */
fun formatWeightInputValue(kg: Double, unit: WeightUnit): String {
    val rounded = Math.round(displayWeightValue(kg, unit) * 100) / 100.0
    return if (Math.abs(rounded - Math.round(rounded)) < 1e-9) {
        Math.round(rounded).toString()
    } else {
        rounded.toString()
    }
}

/** Signed one-decimal delta in the display unit: "+0.4 kg" / "-1.2 lb" (plan §8.3 semantics). */
fun formatWeightDelta(kgDelta: Double, unit: WeightUnit): String {
    val rounded = Math.round(displayWeightValue(kgDelta, unit) * 10) / 10.0
    return String.format(java.util.Locale.ROOT, "%+.1f ${weightUnitLabel(unit)}", rounded)
}

/**
 * The display unit for a single logged value: the unit IT was entered in, or — for legacy
 * rows with a null entered unit — the global unit preference. Every screen renders lone
 * values through this rule so "110 lb" always reads back as exactly what was typed.
 */
fun displayUnitFor(entryUnit: WeightUnit?, globalUnit: WeightUnit): WeightUnit =
    entryUnit ?: globalUnit

/**
 * Parses typed weight text as a number IN [unit] and converts it to canonical kilograms.
 * The unit declares the number's unit — it never re-renders the digits. Returns null for
 * empty, unparseable, non-finite, or negative text (the caller treats null as "nothing
 * typed yet" or an invalid buffer, never as zero).
 */
fun typedWeightToCanonicalKg(text: String, unit: WeightUnit): Double? {
    val value = text.trim().toDoubleOrNull() ?: return null
    if (!value.isFinite() || value < 0.0) return null
    return canonicalWeightValue(value, unit)
}

/**
 * Renders canonical kilograms for display in an entry's OWN entered unit (falling back to
 * the global unit for legacy null-unit rows): one decimal, trailing ".0" dropped — "110 lb"
 * entered as 110 lb reads back as exactly "110 lb", never a rounded reinterpretation.
 * Display only: the stored value keeps full precision.
 */
fun formatEntryWeight(kg: Double?, entryUnit: WeightUnit?, globalUnit: WeightUnit): String? =
    kg?.let { formatWeight(it, displayUnitFor(entryUnit, globalUnit)) }

/**
 * Input-field rendering of canonical kilograms in an entry's OWN entered unit (legacy null
 * rows fall back to the global unit): two-decimal precision, no unit suffix, no trailing
 * ".0" — a stored 110 lb round-trips back as exactly "110". Never writes back.
 */
fun formatEntryWeightForInput(kg: Double?, entryUnit: WeightUnit?, globalUnit: WeightUnit): String? =
    kg?.let { formatWeightInputValue(it, displayUnitFor(entryUnit, globalUnit)) }
