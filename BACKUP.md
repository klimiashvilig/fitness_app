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
- `schemaVersion` (Int) — Room schema version the tables mirror, currently `4`.
- `appVersionName` (String) — app version that wrote the file.
- `exportedAtEpochMs` (Long) — export time, UTC epoch milliseconds.
- `tables` — seven arrays, one per database table (all columns of every row, lossless):
  `exercises`, `workout_routines`, `routine_exercises`, `workout_sessions`,
  `session_exercises`, `set_entries`, `bodyweight_measurements`. Enums are stored as their
  TEXT names, exactly as in the database.
- `preferences` — the portable user settings, and ONLY these DataStore keys:
  `weight_unit`, `appearance`, `visual_style`. The last-backup timestamp is deliberately
  NOT exported (it describes the source device, not the user's data).

Files with `formatVersion != 1` are rejected with a clear message (newer file / older
file). Restoring accepts `schemaVersion` **2, 3 and 4**:

- A **v4** file carries every current column, including `session_exercises.restSeconds`
  (rest between sets in seconds, stored only — the app never runs a timer from it). The
  validator accepts `null` or a whole number in **0..86,400**; anything else fails with a
  readable message.
- A **v3** file carries every current column except the v4 rest key (`set_entries.weightUnit`,
  `bodyweight_measurements.weightUnit` (`"KG"`/`"LB"`/null — the unit the entry was
  entered in) and `routine_exercises.noWeights` (boolean)); its session exercises decode
  with a NULL rest.
- A **v2** file predates those keys; the additive fields decode to their neutral
  defaults (null unit / `false` / null rest) and everything else restores verbatim. The
  codec stays strict otherwise — unknown or mis-typed keys still fail.
- Files older than schema version 2 are rejected.

The export always writes schemaVersion 4 with all keys present. A committed
schemaVersion 3 fixture (`app/src/androidTest/assets/legacy/backup_v3_fixture.json`)
proves the v3 → v4 restore path: every stored value survives, and the rest column takes
its neutral NULL default.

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
   `WeightConvention`, `ExerciseCategory`, legacy `ExerciseType`), plus the per-entry
   `weight_unit` (`KG`/`LB`/null on `set_entries` and `bodyweight_measurements`).
   `no_weights` is a JSON boolean enforced by the strict codec.
4. Basic value sanity: weight ≥ 0, reps ≥ 0, rir 0..10, target min ≤ max, duration in
   1..86400 seconds. Snapshot-consistency checks are NOT applied: legacy "L1/L2 anomaly"
   row shapes that the shipped MIGRATION_1_2 can produce (rep targets on DURATION-snapshot
   sets; weight under a no-load snapshot) are **accepted verbatim**.
5. At most ONE unfinished session (`completed_at == null`).
6. All seven table keys must be present; every array may be empty.
7. Portable preferences must parse to the app's stored types: `weight_unit` is one of
   `KG`/`LB`, `appearance` one of `SYSTEM`/`LIGHT`/`DARK`, `visual_style` one of
   `MODERN`/`RETRO`. A missing (or null) preference key is accepted — the app default
   applies after restore — so a hand-edited file can never write arbitrary strings into
   DataStore.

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
   `RestoreFailedException`. Live data is unchanged afterwards. Coroutine **cancellation**
   inside the transaction also rolls back, but propagates as cancellation — it is NOT
   wrapped into `RestoreFailedException` and the job ends cancelled.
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
back like any other failure.

Automated rollback coverage is a **SIMULATED write failure** via a staged fault-injection
hook inside the transaction (`RestoreAtomicityTest`, instrumentation): the restore of a
valid, deliberately DIFFERENT backup is made to fail at each stage in turn — `after_deletes`,
`after_insert:exercises`, `after_insert:set_entries`, and
`after_insert:bodyweight_measurements` (the last insert, just before commit) — and for every
stage the test asserts `RestoreFailedException`, that all seven tables equal the pre-restore
snapshot row for row, and that the DataStore preferences were not touched. A control run
with no injected failure proves the restore really replaces the data, so the rollback
assertions cannot pass vacuously. A second test cancels the restore job from the hook
mid-transaction and asserts the transaction rolled back, the job ends cancelled, and the
cancellation is not wrapped. **Real disk-full (ENOSPC) behavior is covered only by Room's
transaction rollback and is not separately tested**; the staged hook is not the same as real
ENOSPC.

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

## Automated verification results

Performed 2026-12-10 on two headless ARM64 emulators (Android Studio AVDs backed by the
Homebrew command-line-tools SDK): `liftlog_api24` (API 24, serial `emulator-5556`) and
`liftlog_api31` (API 31, serial `emulator-5554`).

- **JVM unit tests** (`:app:testDebugUnitTest`): 193/193 pass (was 186; +5 validator
  preference tests, +2 stream-helper tests).
- **Instrumentation suite** (`:app:connectedDebugAndroidTest`): 212/212 pass on the API 24
  emulator AND 212/212 on the API 31 emulator (201 pre-existing tests + 11 backup tests:
  `BackupRoundTripTest`, `BackupSchemaCoverageTest`, `ExportVerificationTest`,
  `RestoreAtomicityTest`, `RestoreRejectsActiveWorkoutTest`, `SettingsBackupUiTest`).
- **Flaky check**: the six backup test classes (11 tests) were re-run 3× on the API 24
  emulator; every run 11/11 — no non-determinism observed.
- **Production-wiring smoke**: debug APK installed and `MainActivity` launched on both
  emulators; no `FATAL EXCEPTION` in logcat after launch.
- **Lint** (`:app:lintDebug`): 0 errors, 2 warnings (both pre-existing dependency-version
  notes).

## Owner manual verification on a real phone

Each item below is NOT RUN — it requires a real phone and the owner's hands:

- [ ] Install the debug build; log a workout; add a bodyweight entry; change weight unit to lb.
- [ ] **Export a backup BEFORE installing the new (schema 4) build**, then restore that OLD
      (schemaVersion 2 or 3) file after the upgrade — it must restore with entry units
      defaulting to the global preference, no "No weights" flags set, and no rest plan.
- [ ] Settings → Export backup → save to Downloads. Confirm "Last backup" updates.
- [ ] Copy the .json OFF the phone (cloud drive or computer). The file is unencrypted.
- [ ] Uninstall the app, reinstall, Settings → Restore from backup → pick the file.
- [ ] Check: History, Progress charts, bodyweight chart, routines, weight unit, appearance.
- [ ] Confirm restore is refused while a workout is in progress.
- [ ] NOT RUN — Recovery path above: clear app data → relaunch → restore from the file.