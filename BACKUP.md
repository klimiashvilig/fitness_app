# LiftLog — Backup and Restore (BACKUP.md)

Status: **source of truth for backup/restore.** This document supersedes the earlier Task 8
design (encrypted `.fitlog` container, Argon2/Bouncy Castle, merge restore, disk-backed
indexes, app lock). The old sections remain in `ARCHITECTURE.md` (§10–§15) and
`LIFTLOG_PROJECT_PLAN.md` (§11–§12, §25) for history only; none of that design is authorized.

## Purpose

LiftLog's database is encrypted with a device-bound Keystore key and Android backup is
disabled (`allowBackup=false`, data-extraction rules exclude everything). If the user
uninstalls the app, loses the phone, or the Keystore key is lost, **all workout history is
gone**. This feature is the smallest reliable fix: export everything to a user-chosen JSON
file, and restore from such a file by replacing all local data.

## File format

A backup file is **plain, UNENCRYPTED JSON** (UTF-8, one JSON object):

- `formatVersion` (Int) — backup format version, currently `1`.
- `schemaVersion` (Int) — Room schema version the tables mirror, currently `2`.
- `appVersionName` (String) — app version that wrote the file.
- `exportedAtEpochMs` (Long) — export time, UTC epoch milliseconds.
- `tables` — seven arrays, one per database table (all columns of every row, lossless):
  `exercises`, `workout_routines`, `routine_exercises`, `workout_sessions`,
  `session_exercises`, `set_entries`, `bodyweight_measurements`. Enums are stored as their
  TEXT names, exactly as in the database.
- `preferences` — the portable user settings, and ONLY these DataStore keys:
  `weight_unit`, `appearance`, `visual_style`. The last-backup timestamp is deliberately
  NOT exported (it describes the source device, not the user's data).

Files with `formatVersion != 1` or `schemaVersion != 2` are rejected with a clear message
(newer file / older file).

### Input ceiling

The 32 MiB ceiling is counted from **actual bytes read** from the stream, chunk by chunk;
the stream's reported size is never trusted (it may be -1 or wrong). Reading past 32 MiB
fails immediately with `BackupTooLargeException`. The whole file is parsed in memory.

### Validation rules (structure only)

Restore validates STRUCTURE; it does not re-derive or repair business rules. The first
failure rejects the file with a typed `BackupValidationException`:

1. Primary keys unique within each table.
2. Foreign keys resolve inside the payload: `routine_exercises` → routines + exercises;
   `session_exercises` → sessions + exercises; `set_entries` → session exercises.
3. Enum-valued columns parse to the existing enum types (`MeasurementMode`, `LoadMode`,
   `WeightConvention`, `ExerciseCategory`, legacy `ExerciseType`).
4. Basic value sanity: weight ≥ 0, reps ≥ 0, rir 0..10, target min ≤ max, duration in
   1..86400 seconds. Snapshot-consistency checks are NOT applied: legacy "L1/L2 anomaly"
   row shapes that the shipped MIGRATION_1_2 can produce (rep targets on DURATION-snapshot
   sets; weight under a no-load snapshot) are **accepted verbatim**.
5. At most ONE unfinished session (`completed_at == null`).
6. All seven table keys must be present; every array may be empty.

Validation never touches the database.

## Export sequence

1. Inside ONE `withTransaction` (single consistent snapshot): read all seven tables and
   the portable preferences; build the payload; encode to bytes.
2. If the encoded size exceeds 32 MiB → `BackupTooLargeException`; nothing is written.
3. Write the bytes to the user-chosen destination (SAF `ACTION_CREATE_DOCUMENT`,
   suggested name `liftlog-backup-YYYY-MM-DD.json`).
4. VERIFY: re-open the destination through a second stream, read it with the bounded
   reader, compare SHA-256 against the written bytes, decode it, run the validator, and
   compare per-table row counts with the snapshot. Only if ALL match: record
   `lastBackupEpochMs` in DataStore and report success. Otherwise report **"written but
   NOT verified"** and do NOT update `lastBackupEpochMs`.

## Restore sequence (all steps strictly before the next)

1. Read the source file with the bounded reader (32 MiB counted ceiling). Reject above it.
2. Decode with the strict codec. Reject malformed/unsupported files.
3. Run the validator. Reject on the first failure. **At this point nothing has been
   written anywhere.**
4. Show the user a preview: per-table row counts, backup date, app version.
5. Local pre-check: if the live database has an unfinished session, refuse with
   "Finish or discard your active workout before restoring."
6. After explicit confirmation ("This replaces ALL data on this device"), apply inside ONE
   Room transaction: delete all rows in reverse-FK order (`set_entries`,
   `session_exercises`, `workout_sessions`, `routine_exercises`, `workout_routines`,
   `bodyweight_measurements`, `exercises`), then insert in FK order (`exercises`,
   `workout_routines`, `routine_exercises`, `workout_sessions`, `session_exercises`,
   `set_entries`, `bodyweight_measurements`).
7. Any exception inside the transaction → Room rolls back → typed
   `RestoreFailedException`. Live data is unchanged afterwards.
8. After the database commit, the portable preferences are applied in ONE DataStore edit.
   If that fails, the result reports **"data restored, settings could not be applied"**;
   the database is NOT rolled back.

Built-in exercises carry fixed UUIDs; restore inserts rows with their original identities,
so the idempotent `INSERT OR IGNORE` catalog seeding can never duplicate them, and a
backup exported from this app contains every built-in (active, archived, and custom) — the
payload's `exercises` table is the whole truth after restore.

## Failure and rollback behavior

Restore is all-or-nothing inside one Room transaction; any failure leaves the live dataset
unchanged. The 32 MiB check bounds the INPUT FILE only; it is not a guarantee about free
space for SQLite journal/WAL growth. A storage failure during the restore transaction rolls
back like any other failure. **Real disk-full (ENOSPC) behavior is covered only by Room's
transaction rollback and is not separately tested**; the atomicity test simulates a write
failure mid-transaction via an injectable hook, which is not the same as real ENOSPC.

## Unencrypted-file warning and threat note

Backup files are plain JSON. Anyone with the file can read the entire workout history,
bodyweight data, and routine structure. The app states this in the UI ("Backup files are
not encrypted. Anyone with the file can read your workouts. Store it somewhere you
trust."). Store backup files only somewhere you trust; treat them like an export of your
complete medical/training history.

## Recovery when the database is unusable

When the Keystore key is lost or the database file is unreadable, the app throws
`DatabaseUnusableException` and shows a recovery screen instead of crashing. Procedure:

1. Clear the app's data (Settings → Apps → LiftLog → Storage → Clear data), or uninstall.
2. Relaunch LiftLog (a fresh encrypted database is created).
3. Settings → Backup and restore → **Restore from backup**, and pick the JSON file.

This is a documented manual procedure — **manual, not covered by automated tests**.

## Manual verification checklist (for the owner)

Each item NOT RUN until actually performed:

- [ ] NOT RUN — Export a backup with non-empty data (history, bodyweight, a routine, lb
      weight unit); confirm the file is readable JSON on disk.
- [ ] NOT RUN — Uninstall the app, reinstall it, restore from that file.
- [ ] NOT RUN — Confirm workout history, charts/records, bodyweight measurements, routines,
      and the pounds weight-unit preference are all present after restore.
- [ ] NOT RUN — Confirm "Last backup:" shows the export date after an export.
- [ ] NOT RUN — Restore refusal while a workout is active; clear app data → relaunch →
      restore recovery path above.