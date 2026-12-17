# LiftLog — Architecture

Historical section numbers (§) cited in source comments refer to
`docs/archive/ARCHITECTURE_FULL.md`. This note describes the code as it exists today and is
intentionally short; the archived full document preserves the design history and the only place
those § numbers resolve.

## Layering and data flow

Single `:app` module, package root `com.liftlog.app`, three layers:

- `ui/` — Compose screens and ViewModels, one package per feature (`home`, `train`, `workout`,
  `history`, `exerciselibrary`, `progress`, `bodyweight`, `settings`), plus `nav/` (type-safe
  navigation-compose routes), `components/` (shared UI + Vico chart adapters), `theme/`
  (colors, shapes, appearance resolution).
- `domain/` — pure Kotlin: `model/` (domain types and enum helpers) and `analytics/`
  (records, 1RM estimates, chart aggregation, date-range filtering). No Android imports.
- `data/` — `db/` (Room database, entities, DAOs, seed catalog), `repo/` (repository
  interfaces + Room implementations), `crypto/` (SQLCipher key lifecycle), `prefs/`
  (DataStore), `backup/` (export/restore).

Data flow is unidirectional: screens render ViewModel state, user actions call ViewModel
methods, ViewModels call suspend repository functions, repositories are the only code that
touches DAOs, and entities never leak past the repository boundary.

Dependencies are wired by `AppContainer` (in `LiftLogApp.kt`): a manual service locator, no DI
framework; everything in it is `by lazy`, so the encrypted database opens only when a feature
first needs it. ViewModels are `AndroidViewModel`s reaching the container through the
Application (`(application as LiftLogApp).container.<repo>`, no constructor injection);
`LiftLogApp.replaceContainerForTesting` is the internal seam letting instrumentation tests
swap in an isolated container before launch.

## Data model

Seven tables (verified against `app/schemas/com.liftlog.app.data.db.LiftLogDatabase/4.json`,
database version 4):

- `exercises` — the exercise catalog: predefined seeds plus user-created rows; name,
  category, equipment, legacy type, measurement/load mode, weight convention, archive flag.
- `workout_routines` — routine name/description.
- `routine_exercises` — ordered routine slots: target set count, target rep/duration ranges,
  optional rest seconds, the slot's `no_weights` flag. FK → `workout_routines` (CASCADE), `exercises` (RESTRICT).
- `workout_sessions` — a workout: `routine_id` (intentionally NO foreign key) and
  `routine_name_snapshot`, so routine edits/deletes never rewrite history.
- `session_exercises` — an exercise within a session; snapshots `measurement_mode`, `load_mode`,
  `weight_convention` at creation, plus the stored-only `rest_seconds` (no timer). FK → `workout_sessions` (CASCADE), `exercises` (RESTRICT).
- `set_entries` — individual sets: weight_kg, the entered `weight_unit` (NULL for rows predating
  per-entry units), actual reps, target rep/duration ranges (copied at creation), duration
  seconds, warm-up flag, the DERIVED `is_completed` flag, RIR. FK → `session_exercises` (CASCADE).
- `bodyweight_measurements` — timestamped bodyweight entries with the entered `weight_unit`
  (NULL for legacy rows).

Key modelling decisions (each verified in code):

- **Weights are stored canonically in kilograms** (`weight_kg` columns). Each weight entry
  also stores the unit its digits were typed in (`weight_unit`; NULL on legacy rows). The
  in-field kg/lb selector DECLARES that unit and never converts digits; single values render in
  their own unit, charts/records/aggregates and NULL-unit rows use the app-wide preference.
- **Set completion is DERIVED** (`is_completed`): the repository computes it from what was
  logged against the session exercise's snapshot (required channels filled), never from a manual
  control. Reporting additionally derives an outcome — a logged working set FAILED if any logged
  channel is below its target minimum, else COMPLETED (`domain/model/SetRules.kt`); warm-ups use
  the same logging rule but are excluded from working-set counts.
- **"No weights"** is a per-routine-slot flag and a per-exercise in-workout toggle. It drops
  external weight from the effective load mode (bodyweight movements stay BODYWEIGHT_ONLY);
  turning it on for an exercise clears that exercise's stored weights.
- **Session exercises snapshot their configuration** (measurement mode, load mode, weight
  convention) so later edits to the exercise library cannot rewrite logged history.
- **Set targets are copied at creation** — target rep/duration ranges live on the set row,
  never re-derived from the routine or exercise later.
- **PRs and 1RM estimates are computed from set rows, never stored.** There are no record
  tables; analytics queries raw sets and computes on the fly.

## Migrations policy

- Room schema export is on via the KSP arg `room.schemaLocation`; every exported schema under
  `app/schemas/com.liftlog.app.data.db.LiftLogDatabase/` (`1.json`–`4.json`) is committed and
  bundled into the instrumentation-test APK as assets for contract checks.
- There is deliberately **no `fallbackToDestructiveMigration`** anywhere (`LiftLogDatabaseFactory`,
  `LiftLogDatabase`): a schema mismatch must fail loudly, never destroy data. `SchemaMigrationTest`
  (androidTest) builds real legacy v1/v2 databases with `MigrationTestHelper`, migrates them
  against the committed schemas, and asserts byte-identical data preservation plus exact snapshot
  backfill; v3/v4 add nullable columns (legacy rows land on NULL / `false` / null rest).

## Security and persistence

- The Room database is SQLCipher-encrypted. The 32-byte key is generated on first launch,
  wrapped with a non-exportable AES-GCM key from the Android Keystore (`KeystoreKeyManager`),
  and the wrapped blob is stored app-private by `WrappedDbKeyStore`. Biometric enrollment
  changes deliberately do NOT invalidate the key, so workout continuity never needs biometrics.
- If the wrapped key is missing/unusable or the database file cannot be opened with the
  available key, the app throws `DatabaseUnusableException` (`KEY_LOST` / `DB_UNREADABLE`);
  LiftLog never creates a new database over inaccessible data — recovery is restoring a backup.
- Android auto backup is disabled (`android:allowBackup="false"`; `data_extraction_rules` and
  `backup_rules` exclude everything). The only data egress is the manual JSON export (BACKUP.md).

## Workout session lifecycle

High level (details in `SessionRepository` and `ActiveWorkoutViewModel`):

- **Start**: three transactional flows — from a routine, empty, or repeating a previous
  session (with opt-in prefill). Every start path checks `getInProgressSession()` inside one
  serialized transaction, so **at most one active session exists**; a concurrent loser gets
  `ActiveSessionConflictException` carrying the existing session (the UI offers resume).
- **Autosave**: every mutation is written to the database as it happens — no "save" button, no
  in-memory-only state; the screen is reconstructed from the database after process death (the
  route carries only the session id).
- **Field buffers follow storage**: a set's typed text buffer is preserved across a reload only
  while the user has an uncommitted edit in that field (`ui/workout/TextBufferMerge.kt`);
  otherwise text re-renders from the stored value in the row's own unit, so programmatic changes
  (prefill from previous, no-weights toggle, copy previous weight) show immediately.
- **Finish** stamps `completed_at`; **discard** deletes the session rows (CASCADE); nothing is
  ever abandoned or auto-deleted silently.
- **Set-weight shortcuts** (`domain/model/SetRules.kt`, pure): "Add set" prefills the previous
  WORKING set's stored weight and unit (warm-ups are never a source; a prefilled weight alone
  never logs the set — reps are still required). An empty weight row whose previous set is the
  SAME KIND with a stored weight offers a contextual "Copy 40 kg"-style tonal button (unit
  stated once), copying weight AND the entered unit through the normal save path so derived
  completion applies. No-weights exercises show neither nor a prefill.
- **Exercise-level entry** (`ui/workout/ExerciseSummaryRules.kt`, pure; row in
  `ExerciseSummaryRow.kt`): uniform channels open COLLAPSED with one summary field per channel;
  typing broadcasts through the EXISTING per-set handlers (`ExerciseSummaryBroadcast.kt`);
  mixed channels show a "Mixed" placeholder; warm-ups never join. The card's ONE aggregate line
  is the status line, in BOTH modes; summary mode has no buttons. The adjust icon opens
  `ExerciseAdjustSheet.kt` (rules: `ExerciseAdjustRules.kt`): count, targets, no-weights and the
  stored-only rest field apply as ONE atomic `applyExerciseAdjustments` after buffers flush —
  increases append common values, decreases drop the LAST working sets (confirm when they hold data).

## Navigation and editors

- **Editors return where they came from.** The routine and exercise editors are navigation
  routes, not dialogs: saving closes the editor route (back stack pop), landing the user on
  the screen that opened it (Train, Routines, the exercise library). The confirmation
  ("Routine created" / "Routine saved" / "Exercise saved" / "Exercise archived") is a one-shot
  event delivered by a SHELL-level snackbar host in `LiftLogAppShell`, never inside the popped
  editor.
- **Unsaved changes are guarded.** Both editors compare the live form against a pure draft
  snapshot (`ui/common/UnsavedChanges.kt` — JVM-tested dirty checks); a dirty exit (top-bar
  back, in-app back, system back, or a BOTTOM-BAR TAB tap) asks "Discard changes?" with
  "Keep editing" / "Discard". Tab taps are gated at shell level: each editor registers its
  dirtiness while composed (`ui/common/UnsavedEditorGate.kt`); "Discard" pops the editor entry
  first, then navigates. Saving moves the dirty baseline, so the post-save pop never prompts.
- **Bottom sheets with scrolling content never dismiss on drag.** Every sheet hosting a list
  (exercise picker, exercise setup, routine slot defaults, bodyweight editor) sets
  `sheetGesturesEnabled = false` and offers an explicit Close (X); dismissal paths are the X, a
  scrim tap, or system back. Non-scrolling sheets keep the default drag behaviour.

## Input conventions

### Exercise picker create flow

The shared `ExercisePickerSheet` (routine editor + active workout; the Progress screen reuses
it read-only) can offer an inline custom-exercise creation (`allowCreateCustom`). Its first row
is always "＋ Custom exercise"; the form collects name, category, measures, load, and weight
convention (weighted loads only) and saves through `ExerciseRepository.saveExercise` — the same
validation boundary the library editor uses, with the legacy type column written as the load
mode's frozen alias. As the name is typed, `similarExercises` (pure: normalized token, prefix,
compact spaceless, and small-typo matching) offers up to five similar existing exercises.
Both also match built-in exercises by COMMON ABBREVIATIONS (`domain/model/ExerciseAliases.kt`,
frozen seed UUIDs; whole-alias or alias-prefix matches of ≥ 2 normalized characters, ignoring
spaces/dots/hyphens — "RDL" finds Romanian Deadlift); a normalized duplicate name is rejected
with an explicit error before the repository is touched.
The created exercise is delivered to the picker's `onPick` exactly like choosing an existing one.

In the ACTIVE WORKOUT, every pick (existing or newly created) then opens the shared
"Set up exercise" sheet (`ui/components/ExerciseSetupSheet.kt`): a set-count dropdown (1–10,
default 3) and target rep min/max (dropdown, from the reps-options helper) or typed duration
min/max, prefilled from the exercise's defaults. Confirming calls
`SessionRepository.addExerciseWithSets`, creating the exercise row and all N sets WITH their
targets in ONE transaction; cancelling adds nothing. The sheet's range validators are shared
with the routine editor's slot sheet (`ui/components/TargetRangeValidation.kt`).

- Weight and duration are **typed** fields; reps are **chosen from a dropdown** (0–100 plus
  any stored value outside that range, and a "—" choice that clears the value).
- A compact **kg/lb selector sits inside every weight field** (workout sets, bodyweight
  sheet). It DECLARES the typed number's unit and stores it with the entry (`weight_unit`);
  it never converts the digits and never writes the app-wide preference. Legacy NULL-unit
  rows re-render when the app-wide preference changes; rows with a stored unit never do.
- The bodyweight date is three **year/month/day dropdowns** (day clamps when the month
  shrinks, e.g. Mar 31 → Feb 28/29); the time stays a typed `HH:mm` field.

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

### Charts

All progress charts render through `ui/components/charts/LiftLogChart.kt` (Vico). The chart
receives ALL points for its series and windows them itself: for a 1M–1Y range chip it shows one
calendar-length window (`ChartWindowMath`, built on `DateRangeFilter`'s month arithmetic) with
the newest data at the right edge; a horizontal drag or the ◀ ▶ buttons move the window one
step, and ALL shows the full history without scrolling. This own-window-state approach was chosen
over Vico-native scrolling because Vico 3.4.0 exposes no pixel↔data mapping of the visible x
range, so the y axis could not re-fit while scrolling natively. The y axis is fitted to the
points inside the visible window by `chartYBounds` (padded ~12.5% per side, rounded outward to
nice tick steps, never anchored at 0) via a fixed Y `CartesianLayerRangeProvider`; the X range
stays intrinsic — pinning epoch-millis x bounds makes Vico's axis-step GCD collapse and hang. Every logged point is drawn as a filled circle marker, and a `chart_range_summary`
text line under each chart reports the visible dates and y range for accessibility and tests.
The y axis is styled explicitly: `chartYAxis` (in `ChartYBounds.kt`) derives a nice step
(4–6 short numeric labels) from the visible window, and the axis renders theme-aware tick
labels, tick marks, and divider-coloured guidelines (`LiftLogChart.kt`) — Vico's defaults are
magnitude-based (too coarse) and NOT theme-aware (invisible in dark mode); tick labels are bare
numbers, the unit stated once in the summary line.

## Backup and restore

See **BACKUP.md** — it is the source of truth. In short: Export writes a plain UNENCRYPTED JSON
file (format version 1, schema version 4, all seven tables losslessly plus three portable
preferences). Restore reads, validates, previews row counts, then applies in ONE all-or-nothing
Room transaction (delete-all in reverse-FK order, insert in FK order; any exception rolls the
whole restore back); it accepts backup schema versions 2, 3 and 4 (older refused; missing
unit/no-weights/rest fields default to NULL / `false`; `restSeconds` must be null or 0..86,400)
and, being replace-all with no merge, is refused while a workout is in progress.

## Testing strategy

- **JVM unit tests** (`app/src/test`, `:app:testDebugUnitTest`): pure logic — analytics,
  validation rules, backup codec/validator, theme resolution, domain models — hand-written
  fakes, no mocking framework.
- **Instrumentation tests** (`app/src/androidTest`, `:app:connectedDebugAndroidTest`):
  Room/SQLCipher behavior, repositories, migrations, backup round-trip, and Compose UI tests.
  UI tests swap in an isolated `AppContainer` (`LiftLogApp.replaceContainerForTesting`) backed
  by `TestDatabaseHarness`, so production data and key material are never touched. Most
  ViewModel logic is verified on-device because ViewModels reach dependencies through the
  Application container rather than constructors.
- Last verified (2026-12-16): **352/352 JVM unit tests**; **320/320 instrumentation tests**
  on both an API 24 and an API 31 emulator; lint clean (0 errors). Counts move as tests are
  added — treat them as "last verified", not current truth.

## Known limitations and technical debt

- `ActiveWorkoutViewModel` is 1631 lines and `ActiveWorkoutScreen` is 1326 lines — by far
  the largest files; candidate for splitting.
- ViewModels use `(application as LiftLogApp).container` instead of constructor injection,
  which is why most ViewModel behavior can only be tested on-device.
- Source comments still cite § numbers from the archived document (224 references) — resolving is future work.
- No CI configuration exists; all verification runs are local.
- The release build is unsigned and unminified (`isMinifyEnabled = false`, no signing
  config); only debug builds are produced today.