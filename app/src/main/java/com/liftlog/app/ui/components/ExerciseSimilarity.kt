package com.liftlog.app.ui.components

import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.aliasRank
import com.liftlog.app.domain.model.aliasesFor

/**
 * Duplicate-aware suggestions for the exercise picker's custom-exercise form: as the user
 * types a name, up to [limit] SIMILAR existing exercises are offered so a duplicate is
 * recognized before it is created ("you may have missed that it already exists").
 *
 * Matching rules (pure, JVM-tested):
 * - case-insensitive; punctuation, hyphens and extra whitespace are ignored;
 * - token and prefix matching ("lat" matches "Lat Pulldown");
 * - spaceless matches compare the compacted forms ("benchpress" → "Bench Press",
 *   "pullup" → "Pull-Up");
 * - tokens of 4+ characters tolerate small typos (edit distance 1, or 2 for tokens of 8+);
 * - a common abbreviation of a built-in exercise also matches: an exact alias ranks with the
 *   name's exact match, an alias prefix ranks just below it ("rdl" → Romanian Deadlift);
 * - exact and prefix matches rank before fuzzy ones; ordering is stable (score, then the
 *   caller's list order);
 * - queries shorter than 2 normalized characters return nothing.
 *
 * Archived exercises are already omitted by the caller.
 */
fun similarExercises(
    query: String,
    exercises: List<Exercise>,
    limit: Int = 5,
): List<Exercise> {
    val normalizedQuery = normalizeName(query)
    if (normalizedQuery.length < 2) return emptyList()
    val queryTokens = normalizedQuery.split(' ').filter { it.isNotEmpty() }
    val queryCompact = queryTokens.joinToString("")

    data class Scored(val exercise: Exercise, val score: Int, val order: Int)

    val matched = exercises.mapIndexedNotNull { index, exercise ->
        val name = normalizeName(exercise.name)
        val tokens = name.split(' ').filter { it.isNotEmpty() }
        val compact = tokens.joinToString("")
        val alias = aliasRank(aliasesFor(exercise), queryCompact)
        val score = when {
            name == normalizedQuery -> 0
            alias == 0 -> 0
            compact == queryCompact -> 1
            alias == 1 -> 1
            queryTokens.all { qt -> tokens.any { it.matchesQueryToken(qt) } } -> 2
            queryTokens.all { qt -> tokens.any { it.matchesQueryTokenTolerant(qt) } } -> 3
            name.startsWith(normalizedQuery) || compact.startsWith(queryCompact) -> 4
            name.contains(normalizedQuery) || compact.contains(queryCompact) -> 5
            else -> return@mapIndexedNotNull null
        }
        Scored(exercise, score, index)
    }
    return matched
        .sortedWith(compareBy({ it.score }, { it.order }))
        .take(limit)
        .map { it.exercise }
}

/** Lowercase, punctuation/hyphens dropped, whitespace collapsed — the shared match form. */
internal fun normalizeName(raw: String): String =
    raw.lowercase()
        .filter { it.isLetterOrDigit() || it == ' ' }
        .split(' ')
        .filter { it.isNotEmpty() }
        .joinToString(" ")

/** Exact or prefix match of one query token against one name token. */
private fun String.matchesQueryToken(queryToken: String): Boolean =
    this == queryToken || startsWith(queryToken)

/**
 * Prefix/exact match plus small-typo tolerance: tokens of 4–7 characters allow edit distance
 * 1, tokens of 8+ allow 2 ("romainian" still matches "romanian").
 */
private fun String.matchesQueryTokenTolerant(queryToken: String): Boolean {
    if (matchesQueryToken(queryToken)) return true
    val tolerance = when {
        minOf(length, queryToken.length) >= 8 -> 2
        minOf(length, queryToken.length) >= 4 -> 1
        else -> 0
    }
    return tolerance > 0 && editDistance(this, queryToken) <= tolerance
}

/** Classic Levenshtein distance between two strings. */
internal fun editDistance(a: String, b: String): Int {
    var previous = (0..b.length).toList()
    var current = IntArray(b.length + 1)
    for (i in 1..a.length) {
        current[0] = i
        for (j in 1..b.length) {
            val substitution = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
            val deletion = previous[j] + 1
            val insertion = current[j - 1] + 1
            current[j] = minOf(substitution, deletion, insertion)
        }
        previous = current.toList()
    }
    return previous[b.length]
}