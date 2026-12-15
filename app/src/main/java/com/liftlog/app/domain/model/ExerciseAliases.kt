package com.liftlog.app.domain.model

/**
 * Common gym abbreviations and synonyms for BUILT-IN exercises, keyed by the FROZEN seed
 * UUID (the catalog's fixed identity — a rename can never break the table). Custom exercises
 * have no aliases. Aliases are display/search sugar only: they never rename or replace an
 * exercise, and search still finds an exercise by its real name with the existing rules.
 *
 * Only well-established abbreviations are listed, and only for exercises that actually exist
 * in the seeded catalog (`com.liftlog.app.data.db.SeedExercises`): a target-less abbreviation
 * (e.g. "SLDL" — no stiff-leg deadlift in the catalog) is deliberately absent.
 */
internal val ALIASES_BY_SEED_ID: Map<String, List<String>> = mapOf(
    // Romanian Deadlift
    "99aae7c4-622c-4e4f-86c2-19dbf7016bff" to listOf("RDL"),
    // Shoulder Press (barbell overhead press)
    "72e6fe27-dacb-4d80-8b13-c2a702f2fc9c" to listOf("OHP", "Military Press", "Overhead Press", "Strict Press"),
    // Bulgarian Split Squat
    "32bea05e-0650-43a5-953d-069f61bb1d6e" to listOf("BSS"),
    // Close-Grip Bench Press
    "ea0a1f04-90f8-49ec-be07-ba4623e680b1" to listOf("CGBP"),
    // Pull-ups (chin-up is the supinated-grip synonym)
    "97a418b6-0152-49dc-b1e7-c6366e1b2adc" to listOf("Chin-Up", "Pull Up"),
    // Lat Pulldown
    "d2e180bc-6bd1-4d48-8e5f-b5f11bf2c4a9" to listOf("Pulldown"),
    // Overhead Triceps Extension (skull crusher)
    "8d96d0f0-35b4-4743-bdb1-52bff97129d3" to listOf("Skull Crusher"),
    // Lateral Raises (side raise synonym)
    "e27eae0d-29f4-4073-94a8-0af57ef64a0c" to listOf("Side Raises"),
)

/** The shortest normalized query that may alias-match (a 1-char query must not drag in everything). */
internal const val MIN_ALIAS_QUERY_CHARS = 2

/**
 * The aliases of [exercise]: empty for custom exercises and for any id outside the frozen
 * table (unknown or renamed ids simply have no aliases).
 */
fun aliasesFor(exercise: Exercise): List<String> =
    if (exercise.isCustom) emptyList() else ALIASES_BY_SEED_ID[exercise.exerciseId].orEmpty()

/**
 * The match form of an alias or query: lowercase with spaces, dots, hyphens and other
 * punctuation dropped, so "rdl", "RDL", "r.d.l." and "R D L" all compare equal.
 */
internal fun normalizeAlias(raw: String): String = raw.lowercase().filter { it.isLetterOrDigit() }

/**
 * The alias rank of [compactQuery] (a normalized, spaceless query) against [aliases]:
 * 0 = the query equals a whole alias, 1 = the query is a prefix of an alias ("rd" matches
 * "RDL"), null = no alias match. Queries shorter than [MIN_ALIAS_QUERY_CHARS] never match.
 */
internal fun aliasRank(aliases: List<String>, compactQuery: String): Int? {
    if (compactQuery.length < MIN_ALIAS_QUERY_CHARS) return null
    var rank: Int? = null
    for (alias in aliases) {
        val normalized = normalizeAlias(alias)
        if (normalized == compactQuery) return 0
        if (normalized.startsWith(compactQuery) && rank != 0) rank = 1
    }
    return rank
}

/** True when [compactQuery] alias-matches any of [aliases] (whole alias or alias prefix). */
internal fun matchesExerciseAlias(aliases: List<String>, compactQuery: String): Boolean =
    aliasRank(aliases, compactQuery) != null