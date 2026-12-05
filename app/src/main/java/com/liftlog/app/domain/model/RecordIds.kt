package com.liftlog.app.domain.model

import java.util.UUID

/**
 * Stable record identity (plan §10): UUID v4 stored as the canonical 36-char TEXT string.
 * These IDs are the merge/backup identity for `.fitlog` portability (ARCHITECTURE.md §5.1).
 */
fun newRecordId(): String = UUID.randomUUID().toString()