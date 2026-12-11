# LiftLog — Architecture

Historical section numbers (§) cited in source comments refer to
`docs/archive/ARCHITECTURE_FULL.md`.

This note describes the code as it exists today. It is intentionally short; the archived
full document preserves the design history and is the only place those § numbers resolve.

## Layering and data flow

Single `:app` module, package root `com.liftlog.app`, three layers:

- `ui/` — Compose screens and ViewModels, one package per feature (`home`, `train`,
  `workout`, `history`, `exerciselibrary`, `progress`, `bodyweight`, `settings`), plus
  `nav/` (type-safe navigation-compose routes), `components/` (shared UI + Vico chart
  adapters), `theme/` (colors, shapes, appearance resolution).
- `domain/` — pure Kotlin: `model/` (domain types and enum helpers) and `analytics/`
  (records, 1RM estimates, chart aggregation, date-range filtering). No Android imports.
- `data/` — `db/` (Room database, entities, DAOs, seed catalog), `repo/` (repository
  interfaces + Room implementations), `crypto/` (SQLCipher key lifecycle), `prefs/`
  (DataStore), `backup/` (export/restore).

Data flow is unidirectional: screens render ViewModel state, user actions call ViewModel
methods, ViewModels call suspend repository functions, repositories are the only code that
touches DAOs, and entities never leak past the repository boundary.

Dependencies are wired by `AppContainer` (in `LiftLogApp.kt`): a manual service locator,
no DI framework. Everything in the container is `by lazy`, so the encrypted database is only
opened when a feature first needs it. ViewModels are `AndroidViewModel`s and reach the
container through the Application: `(application as LiftLogApp).container.<repo>` — there is
no constructor injection. `LiftLogApp.replaceContainerForTesting` is an internal seam that
lets instrumentation tests swap in an isolated container before launch.

## Data model

Seven tables (verified against `app/schemas/com.liftlog.app.data.db.LiftLogDatabase/2.json`,
database version 2):

- `exercises` — the exercise catalog: predefined seeds plus user-created rows; name,
  category, equipment, legacy type, measurement/load mode, weight convention, archive flag.
- `workout_routines` — routine name/description.
- `routine_exercises` — ordered routine slots: target set count, target rep/duration ranges,
  optional rest seconds. FK → `workout_routines` (CASCADE), FK → `exercises` (RESTRICT).
- `workout_sessions` — a workout: `routine_id` (intentionally NO foreign key) and
  `routine_name_snapshot`, so routine edits/deletes never rewrite history.
- `session_exercises` — an exercise within a session; snapshots `measurement_mode`,
  `load_mode`, `weight_convention` at creation. FK → `workout_sessions` (CASCADE),
  FK → `exercises` (RESTRICT).
- `set_entries` — individual sets: weight_kg, actual reps, target rep/duration ranges
  (copied at set creation), duration seconds, warm-up and completion flags, RIR.
  FK → `session_exercises` (CASCADE).
- `bodyweight_measurements` — timestamped bodyweight entries.

Key modelling decisions (each verified in code):

- **Weights are stored canonically in kilograms** (`weight_kg` columns). The kg/lb display
  preference converts only at the UI boundary; stored values are never rewritten.
- **Session exercises snapshot their configuration** (measurement mode, load mode, weight
  convention) so later edits to the exercise library cannot rewrite logged history.
- **Set targets are copied at creation** — target rep/duration ranges live on the set row,
  never re-derived from the routine or exercise later.
- **PRs and 1RM estimates are computed from set rows, never stored.** There are no record
  tables; analytics queries raw sets and computes on the fly.

## Migrations policy

- Room schema export is on via the KSP arg `room.schemaLocation`; every exported schema under
  `app/schemas/com.liftlog.app.data.db.LiftLogDatabase/` (`1.json`, `2.json`) is committed, and schemas are bundled into the
  instrumentation-test APK as assets for contract checks.
- There is deliberately **no `fallbackToDestructiveMigration`** anywhere
  (`LiftLogDatabaseFactory`, `LiftLogDatabase`). A schema mismatch must fail loudly, never
  destroy data.
- A migration is tested with `MigrationTestHelper` against the committed schemas by
  `SchemaMigrationTest` (androidTest), which builds a real legacy v1 database, migrates it,
  and asserts byte-identical data preservation plus exact snapshot backfill.

## Security and persistence

- The Room database is SQLCipher-encrypted. The 32-byte database key is generated on first
  launch, wrapped with a non-exportable AES-GCM key from the Android Keystore
  (`KeystoreKeyManager`), and the wrapped blob is stored app-private by `WrappedDbKeyStore`.
  Biometric enrollment changes deliberately do NOT invalidate the key, so workout continuity
  never requires biometrics.
- If the wrapped key is missing/unusable while a database file exists — or the file cannot be
  opened with the available key — the app throws `DatabaseUnusableException`
  (`KEY_LOST` / `DB_UNREADABLE`). LiftLog never creates a new database over inaccessible
  data; recovery is restoring a backup.
- Android auto backup is disabled: `android:allowBackup="false"` in the manifest, and both
  `data_extraction_rules` and `backup_rules` exclude everything. The only data egress is the
  manual JSON export (BACKUP.md).

## Workout session lifecycle

High level (details in `SessionRepository` and `ActiveWorkoutViewModel`):

- **Start**: three transactional flows — from a routine, empty, or repeating a previous
  session (with opt-in prefill of previous performance). Every start path checks
  `getInProgressSession()` inside one serialized transaction, so **at most one active
  session exists**; a concurrent loser gets `ActiveSessionConflictException` carrying the
  existing session (the UI offers resume instead).
- **Autosave**: the active workout writes every mutation to the database as it happens —
  there is no "save" button and no in-memory-only state. The screen is reconstructed from the
  database after process death (the route carries only the session id).
- **Finish** stamps `completed_at`; **discard** deletes the session rows (CASCADE). Nothing
  is ever abandoned or auto-deleted silently.

## Analytics

All computed in `domain/analytics/` from completed-session set rows; nothing is persisted:

- `RecordsAnalyzer` — best set per exact rep-range bucket and per rep count; Epley estimate
  `1RM ≈ weight × (1 + reps / 30)` (`epleyEstimateKg`). Sets with missing/invalid rep data
  are skipped; an estimate is never invented.
- `ChartAggregator` — turns eligible sets (completed, non-warm-up, non-null weight) into
  chart series keyed by exact `(target_rep_min, target_rep_max)` bucket; `(null, null)` is
  its own "Unspecified" series. The chart plots logged weight as logged (bodyweight is never
  added).
- `DurationAnalytics` — the duration channel for timed exercises.
- `BodyweightAnalytics` — bodyweight chart series.
- `DateRangeFilter` — calendar-correct date-window boundaries from one captured reference
  instant.

## Backup and restore

See **BACKUP.md** — it is the source of truth. In short: Settings → Export backup writes a
plain UNENCRYPTED JSON file (format version 1, schema version 2, all seven tables losslessly
plus three portable preferences). Restore reads, validates, previews row counts, then applies
in ONE all-or-nothing Room transaction: delete-all in reverse-FK order, insert in FK order;
any exception rolls the whole restore back. Restore is replace-all — there is no merge — and
it is refused while a workout is in progress.

## Testing strategy

- **JVM unit tests** (`app/src/test`, `:app:testDebugUnitTest`): pure logic — analytics,
  validation rules, backup codec/validator, theme resolution, domain models — with
  hand-written fakes (no mocking framework).
- **Instrumentation tests** (`app/src/androidTest`, `:app:connectedDebugAndroidTest`):
  Room/SQLCipher behavior, repositories, migrations, backup round-trip, and Compose UI
  tests. UI tests swap in an isolated `AppContainer`
  (`LiftLogApp.replaceContainerForTesting`) backed by `TestDatabaseHarness`, so production
  data and key material are never touched. Most ViewModel logic is verified on-device because
  ViewModels reach dependencies through the Application container rather than constructors.
- Last verified run (per BACKUP.md, 2026-12-10): **193/193 JVM unit tests**;
  **212/212 instrumentation tests** on both an API 24 and an API 31 emulator;
  lint clean (0 errors). These counts move as tests are added — treat them as "last verified",
  not current truth.

## Known limitations and technical debt

- `ActiveWorkoutViewModel` is 1805 lines and `ActiveWorkoutScreen` is 1291 lines — by far
  the largest files; candidate for splitting.
- ViewModels use `(application as LiftLogApp).container` instead of constructor injection,
  which is why most ViewModel behavior can only be tested on-device.
- Source comments still cite section numbers from the archived architecture document
  (224 references); resolving them is future work.
- No CI configuration exists; all verification runs are local.
- The release build is unsigned and unminified (`isMinifyEnabled = false`, no signing
  config); only debug builds are produced today.