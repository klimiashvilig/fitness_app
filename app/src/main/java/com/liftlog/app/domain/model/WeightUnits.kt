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
 * Re-renders typed weight text from [from] to [to] (the in-field unit selector's conversion):
 * when the text parses as a finite number it comes back converted through the same shared
 * helpers every screen uses — never ad hoc arithmetic; when it is empty or unparseable the
 * text is returned VERBATIM (a half-typed buffer survives a unit switch exactly as entered).
 */
fun convertWeightInputText(text: String, from: WeightUnit, to: WeightUnit): String {
    if (from == to) return text
    val value = text.trim().toDoubleOrNull()
    if (value == null || !value.isFinite()) return text
    return formatWeightInputValue(canonicalWeightValue(value, from), to)
}
