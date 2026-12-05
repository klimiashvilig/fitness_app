# LiftLog — Technical Architecture

## 0. Document status

| Field | Value |
|---|---|
| **Status** | `DRAFT — AWAITING USER APPROVAL` |
| **Implements** | `LIFTLOG_PROJECT_PLAN.md` (revision of 2026-12-04), Task 0 deliverable |
| **Created** | 2026-12-05 |
| **Approval** | Pending. Task 1 must not begin until the user approves this document. |

Verification legend used throughout:

- ✅ **VERIFIED** — checked against an authoritative source (Maven repository metadata, official docs, or official repository README) on 2026-12-05/06 from the development machine; source noted.
- ⚠️ **UNVERIFIED / ASSUMPTION** — not yet confirmed; must be confirmed during Task 1/2 setup before the corresponding code is written. Never treat as fact.
- ❌ **NOT RUN** — a check that could not be executed in the current environment; reason stated.

---

## 1. System overview and architecture principles

LiftLog is a local-first, offline Android strength-training tracker: Kotlin, Jetpack Compose + Material 3, Room/SQLite encrypted with SQLCipher, single-activity MVVM architecture.

Principles, in the plan's priority order:

1. **Data integrity** — every set is an immutable-record-friendly row; historical sessions never depend on mutable routines; destructive operations require confirmation; failed imports never touch live data.
2. **Fast logging** — write-through persistence on every field edit; no manual "save"; session recoverable after process death.
3. **Meaningful analytics** — target rep ranges are copied into each historical set row and drive chart series bucketing.
4. **Portability** — a passphrase-encrypted `.fitlog` file, independent of any device key, is the canonical migration/backup path.
5. **Security** — DB key generated locally, wrapped by an Android Keystore key; no secrets in logs; no cleartext network; no exported components.
6. **Visual quality** — token-based theme system supporting Modern (ship first) and Retro (Task 8) over one set of screens.
7. **Small dependency set** — every dependency below is justified by a requirement; nothing is added for fashion.

Additional operating constraints from the plan: no Internet permission for core functionality; no accounts, cloud sync, analytics, or advertising SDKs; minSdk 23 (Android 6.0); must run on the user's Android 12 device.

### Environment baseline (inspected 2026-12-05)

| Item | State |
|---|---|
| Git repository | ✅ Exists; branch `master`; baseline docs commit `95752d0`; pre-existing uncommitted documentation edits to the plan (preserved). |
| JDK | ❌ **Not installed.** Task 1 prerequisite: install JDK 17+ (AGP 9.5 requires min JDK 17 ✅). |
| Android SDK | ❌ **Not installed** (no `ANDROID_HOME`, no `~/Library/Android/sdk`). Task 1 prerequisite: cmdline-tools + platform + build-tools + emulator images. |
| Gradle | ❌ No system Gradle; the repository will ship a Gradle wrapper from Task 1. |
| Emulators/AVDs | ❌ None. See §17 device matrix and §18 risks (API 23 image availability on this host is an open question). |
| Network | ✅ Available (Maven Central and dl.google.com reachable; versions below verified against them). |

---

## 2. Toolchain and confirmed dependencies

All versions verified 2026-12-05 against `repo1.maven.org` / `dl.google.com` maven-metadata (latest **stable**, pre-releases excluded) and official documentation.

### 2.1 Build toolchain

| Component | Version | Source / evidence | Status |
|---|---|---|---|
| Android Gradle Plugin | **9.5.3** | Google Maven metadata (latest stable; `9.6.0-alpha*` excluded) | ✅ |
| Gradle (wrapper) | **9.6.0** | AGP 9.5 official release notes: min Gradle 9.6.0, default 9.6.0. (Current Gradle release is 9.9.3; 9.6.0 chosen as the AGP-blessed default.) | ✅ |
| JDK | **17** | AGP 9.5 release notes: min/default JDK 17 | ✅ |
| Kotlin | **2.5.0** | Maven Central metadata, latest stable | ✅ |
| KSP | **TBD — pair with Kotlin 2.5.0** | No `2.5.0-*` KSP release appears in Maven Central metadata as of 2026-12-05. Must be resolved from KSP GitHub releases at Task 1 setup; if none exists, pin Kotlin to the latest version that has a KSP pairing. | ⚠️ |
| compileSdk / targetSdk | **37** | AGP 9.5 release notes: "maximum API level that AGP 9.5 supports is API level 37". Confirm platform 37 installs cleanly in Task 1; fall back to 36 if unavailable as stable. minSdk stays **23** regardless. | ⚠️ (API level availability in SDK Manager) |
| SDK Build-Tools | **36.0.0** (AGP default) | AGP 9.5 release notes | ✅ |

### 2.2 Application dependencies

| Dependency | Coordinate | Version | minSdk evidence | Status |
|---|---|---|---|---|
| Compose BOM | `androidx.compose:compose-bom` | **2026.12.00** | Google Maven metadata; Compose baseline is API 21+ | ✅ version / ✅ minSdk (baseline) |
| Material 3 | `androidx.compose.material3:material3` (via BOM) | BOM-managed; latest stable standalone is 1.5.0 | Same Compose baseline | ✅ |
| Navigation Compose | `androidx.navigation:navigation-compose` | **2.10.2** | Google Maven metadata (stable) | ✅ version / ⚠️ minSdk not separately checked (AndroidX baseline 21/23) |
| Lifecycle (ViewModel, runtime-compose) | `androidx.lifecycle:lifecycle-viewmodel-compose`, `lifecycle-runtime-compose` | **2.11.1** | Google Maven metadata (stable) | ✅ version / ⚠️ minSdk not separately checked |
| Room | `androidx.room:room-runtime`, `room-ktx`, `room-compiler` (KSP) | **2.8.5** | Google Maven metadata (stable) | ✅ version / ⚠️ exact SQLCipher driver API for 2.8.x confirmed in Task 2 |
| androidx.sqlite | `androidx.sqlite:sqlite` | **2.7.1** | Google Maven metadata (stable); SQLCipher README pairs `sqlite:2.7.0` with its Room-2 integration | ✅ |
| SQLCipher for Android | `net.zetetic:sqlcipher-android` | **4.21.0** | Official README: **API 23+**, ABIs armeabi-v7a/x86/x86_64/arm64-v8a; Room 2 integration via `SupportOpenHelperFactory` (`.openHelperFactory(...)`) | ✅ (README, github.com/sqlcipher/sqlcipher-android) |
| DataStore Preferences | `androidx.datastore:datastore-preferences` | **1.3.0** | Google Maven metadata (stable) | ✅ version / ⚠️ minSdk not separately checked |
| Biometric | `androidx.biometric:biometric` | **1.4.0** | Google Maven metadata (stable) | ✅ version / ⚠️ minSdk not separately checked (androidx.biometric historically 21+; confirm in Task 7) |
| Charts | `com.patrykandpatrick.vico:compose-m3` (Vico) | **3.4.0** (new `com.patrykandpatrick.vico` group; old `com.patrykandpatryk.vico` group topped out at 2.2.0) | Maven Central metadata | ✅ version / ⚠️ **minSdk NOT verified** — confirm via AAR manifest inspection or repo config in Task 6 |
| Serialization | `org.jetbrains.kotlinx:kotlinx-serialization-json` | **1.13.0** | Maven Central metadata (stable); pure-Kotlin/JVM, runs on Android | ✅ version / ⚠️ API-23 runtime check in Task 2 smoke test |
| Coroutines | `org.jetbrains.kotlinx:kotlinx-coroutines-android` | **1.11.0** | Maven Central metadata (stable) | ✅ version |
| Crypto (Argon2id KDF) | `org.bouncycastle:bcprov-jdk18on` | **1.87** | Maven Central metadata (stable); pure-Java provider, provides `Argon2BytesGenerator` (Argon2id). AES-256-GCM itself uses the **platform** `javax.crypto` (available since API 19), not Bouncy Castle. | ✅ version / ⚠️ API-23 runtime behavior of BC 1.87 to be smoke-tested in Task 7 |
| Coroutines test / JUnit / Turbine / MockK | test-only | resolve at Task 2 | — | ⚠️ |

Explicitly **rejected**:

| Candidate | Why rejected |
|---|---|
| `net.zetetic:android-database-sqlcipher` (legacy) | **Officially deprecated** — superseded by `sqlcipher-android`; legacy library will not receive 16KB-page-size support (github.com/sqlcipher/android-database-sqlcipher, fetched 2026-12-05). |
| `com.pinterest:phaser` (Argon2id) | **Not published on Maven Central** (404 on `com/pinterest/phaser/` and no matching search result, 2026-12-05); distribution channel unfindable → cannot verify maintenance or availability. Bouncy Castle chosen instead. |
| MPAndroidChart / AndroidPlot | View-based (not Compose-native); would need `AndroidView` interop and diverge from the Compose-only UI. Vico is Compose-native and multiplatform. |
| WorkManager | Not required by any core feature (rest timer is in-app). Added only if a future requirement genuinely needs it. |
| Hilt/Koin DI | Single-module app; manual DI via an `AppContainer`/`ServiceLocator` keeps the dependency set small (plan: "prefer a small, maintainable dependency set", "avoid unnecessary architecture complexity"). |

### 2.3 MinSdk compatibility gate

`minSdk = 23`. Before any dependency is added in Tasks 1–7, its AAR manifest `minSdkVersion` must be inspected (or documented officially) and recorded here. The only dependency with native code is `sqlcipher-android` (minSdk 23 ✅ per official README). Everything else is pure Kotlin/Java/AndroidX.

---

## 3. Module and package structure

**Decision: single `:app` module.** The app is one product surface with one database; multi-module gradle builds would add build complexity without isolation benefits at this scale (plan: keep boundaries pragmatic, avoid overengineering). Package structure enforces the boundaries instead.

```
fitness_app/
├── ARCHITECTURE.md
├── LIFTLOG_PROJECT_PLAN.md
├── README.md                  (created/updated in Task 1 with verified commands)
├── settings.gradle.kts
├── build.gradle.kts
├── gradle/libs.versions.toml  (version catalog; every version sourced from §2)
└── app/
    ├── build.gradle.kts
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── res/            (icons, backupRules.xml, dataExtractionRules.xml)
        │   └── java/com/liftlog/app/
        │       ├── LiftLogApp.kt            (Application; AppContainer init)
        │       ├── MainActivity.kt          (single activity; setContent)
        │       ├── data/
        │       │   ├── db/                  (LiftLogDatabase, entities, DAOs, Converters, Migrations)
        │       │   ├── repo/                (repository implementations)
        │       │   ├── prefs/               (SettingsDataStore: appearance, style, units, lock flag)
        │       │   ├── crypto/              (KeystoreKeyManager, WrappedDbKeyStore)
        │       │   ├── backup/              (FitlogFormat, BackupWriter, BackupReader, RestoreEngine, models)
        │       │   └── export/              (JsonExporter, CsvExporter)
        │       ├── domain/
        │       │   ├── model/               (enums: ExerciseType, WeightConvention, ...; domain value types)
        │       │   └── analytics/           (ChartAggregator, RecordsAnalyzer, BodyweightAnalytics — pure Kotlin)
        │       └── ui/
        │           ├── theme/               (LiftLogTheme, tokens, ModernPalette, RetroPalette, Type, Spacing, Shapes)
        │           ├── nav/                 (LiftLogNavHost, routes, bottom bar)
        │           ├── components/          (shared composables: set row, value stepper, chart card, ...)
        │           ├── home/  train/  progress/  history/  settings/   (screen + ViewModel per feature)
        │           └── lock/                (app-lock gate overlay)
        ├── test/            (JVM unit tests: analytics, backup format, export, merge policy)
        └── androidTest/     (instrumentation: Room/SQLCipher, migrations, key lifecycle, recovery, UI)
```

`applicationId`: `com.liftlog.app` ⚠️ (provisional; user may specify a different id before Task 1 — it becomes permanent once installed).

Boundary rules:

- `ui` depends on `data.repo` interfaces and `domain`; never touches DAOs/entities directly.
- `data.repo` implements interfaces defined alongside `domain` usage; entities do not leak past repositories (mappers to domain models).
- `domain.analytics` is **pure Kotlin** (no Android imports) so aggregation/record math is unit-testable on the JVM.
- `data.backup`/`data.export` depend only on repository-read APIs + domain models — they never own data access logic themselves.

---

## 4. UI architecture, navigation, and theme tokens

### 4.1 Architecture pattern

- **Single activity** (`MainActivity`) + Compose `NavHost`.
- **MVVM**: one ViewModel per screen; state exposed as `StateFlow<UiState>`; UI events as functions; unidirectional flow (view → ViewModel → repository → Flow → StateFlow → view).
- **Suspense repositories** returning `Flow`/suspend results; coroutines scoped to ViewModel (`viewModelScope`) and UI (`LaunchedEffect`).
- No global state store; cross-screen state lives in the database/DataStore as the single source of truth.

### 4.2 Navigation

`androidx.navigation:navigation-compose` 2.10.2 with **type-safe routes** (kotlinx-serialization-based route objects, supported since Navigation 2.8 ✅). Bottom navigation bar with five destinations:

`home` → `train` → `progress` → `history` → `settings`

Sub-destinations (nested NavHostGraphs per feature): routine editor, exercise picker, active workout, session detail, exercise detail/charts, bodyweight detail, backup/restore, exports, exercise library management, about.

State saving: navigation state is retained across configuration changes; **active-workout recovery does not depend on saved state** — it is reconstructed from the database (§7.3), so process death is safe.

### 4.3 Theme-token architecture (Modern + Retro, System/Light/Dark)

Two **independent** preferences persisted in DataStore:

- `visualStyle`: `MODERN` | `RETRO`
- `appearance`: `SYSTEM` | `LIGHT` | `DARK`

Token layers (all exposed via `CompositionLocal`s consumed by shared components — screens never hardcode colors):

```
LiftLogTheme(content)
 ├── LiftLogColors        (interface: background, surface, surfaceAlt, textPrimary,
 │                          textSecondary, accent, accentAlt, divider, series palette…)
 │     ├── ModernColors.light / .dark    (§3.2 plan tokens; dark = charcoal/green-tinted, no pure black)
 │     └── RetroColors.light  / .dark    (§3.3 plan tokens; dark variant to be designed in Task 8)
 ├── LiftLogTypography    (Roboto-based; numeric styles use fontFeatureSettings = "tnum"
 │                          for tabular numerals on weights/reps/dates)
 ├── LiftLogSpacing       (4dp-based scale: 4/8/12/16/24/32)
 └── LiftLogShapes        (Modern: 8–12dp radii; Retro: 4–8dp; neither uses pill-everything)
```

- `SYSTEM` resolves via `isSystemInDarkTheme()`; `LIGHT`/`DARK` force via `lightColorScheme`/`darkColorScheme` selection inside the theme.
- Chart series colors come from the token set, so series identity is style-consistent; series are **always** also labeled (legend + tooltip text) — never color-alone (plan §3.5).
- Retro ships in Task 8; the token interface is fixed now so no screen changes are needed then.
- Material 3 components are themed through `material3` `ColorScheme`/`Typography`/`Shapes` derived from the same tokens (Material 3 is the component base, LiftLog tokens own the visual identity).

---

## 5. Data architecture

### 5.1 Canonical conventions

| Concern | Decision | Rationale |
|---|---|---|
| IDs | `UUID` v4, stored as `TEXT` (canonical 36-char string) | Stable, portable record identity; merge/backup key by UUID (plan §10). |
| Timestamps | `INTEGER` UTC epoch **milliseconds**; converted to local time only for display/input | Plan §10; consistent across sessions/measurement times; DST-safe storage. |
| Weight | `REAL` kilograms, stored **unrounded**; lb conversion (`kg × 2.2046226218`, display rounding only) at the UI boundary | Plan §10 canonical-unit rule; never rewrite stored values on unit switch. |
| Reps/sets | `INTEGER`, nullable where the exercise type allows | Timed/reps-only exercises. |
| Text notes | `TEXT`, nullable | — |
| Enums | stored as `TEXT` names via Room `@TypeConverter` (not ordinals) | Surviving enum renumbering; readable backups/exports. |

### 5.2 ER diagram

```mermaid
erDiagram
    EXERCISE ||--o{ ROUTINE_EXERCISE : ""
    EXERCISE ||--o{ SESSION_EXERCISE : ""
    WORKOUT_ROUTINE ||--o{ ROUTINE_EXERCISE : ""
    WORKOUT_SESSION ||--o{ SESSION_EXERCISE : ""
    SESSION_EXERCISE ||--o{ SET_ENTRY : ""
    WORKOUT_ROUTINE |o--o| WORKOUT_SESSION : "provenance only (nullable)"

    EXERCISE {
        TEXT exercise_id PK "UUID"
        TEXT name
        TEXT category "enum-ish text: CHEST..OTHER"
        TEXT equipment "nullable"
        TEXT exercise_type "WEIGHTED | BODYWEIGHT_PLUS_LOAD | BODYWEIGHT_ONLY | REP_ONLY | TIMED"
        TEXT weight_convention "NONE | PER_ITEM | COMBINED_TOTAL"
        INTEGER default_rep_min "nullable — exercise-level target (plan §7.2)"
        INTEGER default_rep_max "nullable"
        INTEGER is_custom "0/1"
        INTEGER is_archived "0/1"
        INTEGER created_at "UTC ms"
        INTEGER updated_at "UTC ms"
    }
    WORKOUT_ROUTINE {
        TEXT routine_id PK
        TEXT name
        TEXT description "nullable"
        INTEGER created_at
        INTEGER updated_at
    }
    ROUTINE_EXERCISE {
        TEXT routine_exercise_id PK
        TEXT routine_id FK "->WORKOUT_ROUTINE (CASCADE)"
        TEXT exercise_id FK "->EXERCISE (RESTRICT)"
        INTEGER exercise_order
        INTEGER target_sets
        INTEGER default_rep_min "nullable"
        INTEGER default_rep_max "nullable"
        INTEGER default_rest_seconds "nullable"
    }
    WORKOUT_SESSION {
        TEXT session_id PK
        TEXT routine_id "nullable — provenance only, NO FK cascade semantics"
        TEXT routine_name_snapshot "nullable — frozen at start"
        TEXT session_name
        INTEGER started_at "UTC ms"
        INTEGER completed_at "nullable UTC ms"
        TEXT notes "nullable"
        INTEGER created_at
        INTEGER updated_at
    }
    SESSION_EXERCISE {
        TEXT session_exercise_id PK
        TEXT session_id FK "->WORKOUT_SESSION (CASCADE)"
        TEXT exercise_id FK "->EXERCISE (RESTRICT)"
        INTEGER exercise_order
        TEXT notes "nullable"
    }
    SET_ENTRY {
        TEXT set_id PK
        TEXT session_exercise_id FK "->SESSION_EXERCISE (CASCADE)"
        INTEGER set_number
        REAL weight_kg "nullable"
        INTEGER actual_reps "nullable"
        INTEGER target_rep_min "nullable — COPIED at creation, never inferred later"
        INTEGER target_rep_max "nullable"
        INTEGER is_warmup "0/1"
        INTEGER is_completed "0/1"
        INTEGER rir "nullable"
        INTEGER created_at
        INTEGER updated_at
    }
    BODYWEIGHT_MEASUREMENT {
        TEXT measurement_id PK
        INTEGER measured_at "UTC ms — actual measurement time"
        REAL weight_kg
        TEXT notes "nullable"
        INTEGER created_at
        INTEGER updated_at
    }
```

Notes on the schema:

- `WORKOUT_SESSION.routine_id` has **no foreign-key enforcement**: it is provenance metadata only. Deleting/renaming a routine must never affect a session (plan §6.3, §10). `routine_name_snapshot` freezes the name shown in history.
- `EXERCISE` rows are **never deleted** — only archived (`is_archived`). Both FKs to `exercise_id` use `RESTRICT` as a belt-and-braces guarantee; archive-only is the product rule (plan §10).
- **Historical independence from routines**: starting a session *copies* routine defaults (order, target sets, target rep range, rest) into `SESSION_EXERCISE`/`SET_ENTRY` rows. Later routine edits cannot mutate history.
- **Exercise-level target defaults**: `default_rep_min/max` on `EXERCISE` implement plan §7.2 ("configure a target range at exercise level and override per set"). At set creation the effective range is resolved (manual override > session-exercise value > exercise default) and **copied into the set row**. Analytics never infer ranges from actual reps.
- Exercise display metadata (name/category) is joined **live** for history views: because exercises are never deleted, references remain valid, and a deliberate library rename propagates to history displays. This is the documented answer to plan §10's "decide how exercise-name changes affect historical display". Archived exercises remain joinable and show an "archived" marker. If the user later requires frozen per-session names, a `name_snapshot` column can be added by migration — recorded as a deferred option, not built now.
- Dumbbell conventions: `weight_convention` ∈ {`NONE` (non-weighted), `PER_ITEM` (one dumbbell), `COMBINED_TOTAL` (both)}. Convention is stored per exercise and **copied conceptually into analytics**: charts/records never mix conventions (plan §6.2, §8.1).

### 5.3 Indexes and constraints

- Indexes: `session_exercises(session_id)`, `set_entries(session_exercise_id)`, `set_entries(is_completed, is_warmup)` (chart queries), `workout_sessions(started_at)`, `workout_sessions(completed_at)`, `bodyweight_measurements(measured_at)`, `routine_exercises(routine_id, exercise_order)`, `exercises(is_archived)`.
- `UNIQUE(routine_id, exercise_order)` is intentionally **not** enforced (reordering writes create transient duplicates inside a transaction); ordering is normalized on read. Set order likewise uses `set_number` normalized within a transaction.
- `CHECK` constraints where cheap: `weight_kg >= 0 OR weight_kg IS NULL`, `actual_reps >= 0 OR NULL`, `target_rep_min <= target_rep_max OR NULLs`, `rir` within 0..10.
- Multi-row operations (session start, reordering, restore, merge) run inside Room `@Transaction` methods.

### 5.4 Migration strategy

- Room versioned migrations from **version 1** (schema + predefined-exercise seed in the same migration or a `RoomDatabase.Callback` seed guarded to first creation — decision: seed inside Migration v1 as explicit `INSERT`s with fixed seed UUIDs so merges/dedup are deterministic).
- `exportSchema = true`; schema JSON committed to the repo; every migration has an instrumentation test (`MigrationTestHelper`) plus a `autoMigrations`-free explicit path. **Never** `fallbackToDestructiveMigration` in production builds (plan §10).
- Predefined seed exercises use fixed, well-known UUIDs (documented in a `SeedExercises.kt` constant table) so a `.fitlog` merge can match them by UUID.

### 5.5 Predefined library

Seeded from the plan §6.1 list (Bench Press, Incline Bench Press, Dumbbell Fly, Pull-ups, Lat Pulldown, Seated Row, Shoulder Press, Lateral Raises, Barbell Curl, Hammer Curl, Triceps Pushdown, Squat, Leg Press, Leg Extension, Leg Curl, Hip Thrust, Romanian Deadlift, Plank, Crunches, Hanging Leg Raise, plus a small number of obvious siblings per category), `is_custom = 0`, archived-capable, editable-name allowed (library-level rename; propagates to history per §5.2). Final list frozen in Task 3.

---

## 6. Repository / domain boundaries

Interfaces (defined in `data.repo` API position, implemented against DAOs):

```kotlin
interface ExerciseRepository      // browse/search/CRUD/archive; seeded + custom
interface RoutineRepository       // routine CRUD, duplicate, reorder, exercise membership
interface SessionRepository       // start(from routine|empty|previous), resume, finish,
                                  // add/move/remove exercise, add/edit/remove/complete set,
                                  // notes; in-flight session query (completed_at IS NULL)
interface BodyweightRepository    // measurement CRUD, latest, delta, range query
interface AnalyticsRepository     // read-only aggregated queries for charts/records
                                  // (SQL-level grouping where efficient; see §8)
interface SettingsRepository      // DataStore-backed: units, appearance, style, lock flag
interface BackupRepository        // createFitlog(uri), inspectFitlog(uri) -> summary,
                                  // restoreFull(uri), mergeImport(uri) -> MergeReport
interface ExportRepository        // jsonExport(uri), csvSets/Bodyweight/Exercises/Routines(uri)
```

Use-case-like logic that is **not** a repository:

- `domain/analytics/ChartAggregator` — pure function over set rows (§8.1).
- `domain/analytics/RecordsAnalyzer` — PR/1RM rules (§8.2).
- `domain/analytics/BodyweightAnalytics` — deltas, rolling average (§8.3).
- `data/backup/RestoreEngine` — validate → stage → transaction (§11.4).

ViewModels compose repositories; they never contain business math (keeps math JVM-unit-testable).

---

## 7. Workout session lifecycle, autosave, and recovery

### 7.1 Lifecycle states

`IN_PROGRESS` (`completed_at IS NULL`) → `COMPLETED` (`completed_at` set, duration = completed_at − started_at). Completed sessions remain fully editable (plan §7.4); editing never reopens the session.

### 7.2 Start flows

| Flow | Behavior |
|---|---|
| From routine | Copy routine exercises (order, target sets, default rep range, rest) into session rows; resolve each set's target range at creation; record `routine_id` + `routine_name_snapshot`. |
| Empty | Session with zero exercises; user adds from library. |
| From previous session | Copy exercises/sets of a chosen completed session (weights/reps as *suggested values*, completion flags reset, target ranges copied). |
| Resume | Query `WHERE completed_at IS NULL ORDER BY started_at DESC` — at most one in-progress session is offered; starting a new one while one exists prompts explicit user choice (never silent). |

Runtime add/remove/reorder inside a session touches only session rows — **never** the source routine (plan §7.1).

### 7.3 Autosave and process-death recovery

- **Write-through**: every field edit (weight, reps, target range, warm-up, completion, notes, order) persists immediately via a repository suspend call inside a transaction; UI debounces *input* (e.g., text commit) but state is durable before navigation away. There is no per-set "save" button (plan §7.3).
- Set completion is an explicit user action — entering values never marks a set complete.
- **Recovery**: because all state lives in the DB, after process death the app simply re-queries the in-progress session (§7.2). No SavedStateHandle dependency for workout state; ViewModel rehydration is a pure DB read. Instrumentation test kills the process mid-workout and asserts full recovery (Task 4 acceptance).

### 7.4 Finish

Sets `completed_at`; computes duration; shows summary (exercises, sets, new records detected via `RecordsAnalyzer`); optional final note.

---

## 8. Chart aggregation and analytics rules (exact)

### 8.1 Exercise progression chart — primary algorithm

Implemented in pure Kotlin (`ChartAggregator`) over rows loaded by an indexed SQL query, so it is unit-testable against fixtures (Task 6 fixture list is mandated by the plan).

**Input filter** (SQL): sets of one exercise, joined through completed sessions, where
`is_completed = 1 AND is_warmup = 0 AND weight_kg IS NOT NULL` (weight-bearing exercises; for `BODYWEIGHT_ONLY`/`REP_ONLY`/`BODYWEIGHT_PLUS_LOAD` the plotted value is total load = bodyweight-context handled per exercise type — for v1 the primary chart plots `weight_kg` as logged; bodyweight-exercise plotting rules are finalized in Task 6 and recorded there).

**Bucketing**: bucket key = `(target_rep_min, target_rep_max)` with `(NULL, NULL)` = the explicit **Unspecified** series (never merged with a defined range, plan §8.1). Ranges are compared as exact pairs; `(4,6)` and `(4,8)` are different buckets.

**Grouping**: `(bucket, localDate)` where `localDate` = the date component of the session's `started_at` in the device's current time zone at query time. ⚠️ Documented limitation: traveling/changing time zone can shift a point's bucket day; storage stays UTC.

**Value**: `max(weight_kg)` within the group (plan §8.1 aggregation rule).

**Deterministic representative set for the tooltip** (required because ties are possible): among tied max-weight sets, choose **the one with the greatest `updated_at`; tie-break by `set_id` lexicographic ascending**. Documented + unit-tested. Tooltip shows: date, weight + current unit, bucket label (e.g., "4–6 reps" or "Unspecified"), actual reps of the representative set, and a "(+N tied sets)" note when ties exist.

**Series colors**: fixed mapping per bucket within an exercise chart, derived from the token palette in a stable order (sorted by (min,max)); Unspecified gets a neutral gray. Colors persist across app restarts for the same bucket set (order is deterministic). Legend is always visible with text labels; hide/show series via legend taps if Vico supports it without custom work (Task 6 verification item).

**Time filters**: 1M/3M/6M/1Y/ALL over `started_at`.

### 8.2 Personal records & 1RM (secondary)

- **PR**: highest `weight_kg` among completed working sets, per (exercise, weight_convention, bucket) and per (exercise, actual_reps) variant.
- **Estimated 1RM**: Epley `1RM ≈ w × (1 + reps/30)` on the best set per bucket; UI **must** label it "estimate". Never replaces the actual-weight chart (plan §8.2).
- Records are recalculated on demand; source sets are authoritative.

### 8.3 Bodyweight analytics

- Latest = max `measured_at`; delta vs previous measurement; period change = last − first within filter.
- Optional **7-day rolling average**: for each plotted day, mean of measurements with `measured_at` in `[day−6d, day]` (calendar days, device-local); days without data break the line rather than interpolating falsely.
- Measurement timestamps preserve actual time-of-day (plan §8.3); no same-time assumption anywhere.

---

## 9. Database encryption and Android Keystore key lifecycle

### 9.1 Design

- DB file: private app storage (`databases/liftlog.db`), opened through SQLCipher (`net.zetetic:sqlcipher-android` 4.21.0) via Room's `SupportOpenHelperFactory` (`.openHelperFactory(...)`) — the officially documented Room integration ✅. `System.loadLibrary("sqlcipher")` at startup.
- **DB key**: 32 bytes from `SecureRandom`, generated once on first launch.
- **Wrapping**: an AES-256-GCM key inside the **Android Keystore** (alias `liftlog_db_wrap_key`, `KeyGenParameterSpec`: AES/GCM/NoPadding, 256-bit, `setUserAuthenticationRequired(false)` — workout continuity must not require biometrics; `setInvalidatedByBiometricEnrollment(true)` is NOT set, so enrollment changes don't destroy the DB key).
- **Storage of wrapped key**: `files/db_key.enc` (wrapped key bytes + 12-byte GCM IV + version byte), app-private storage. The plaintext DB key exists only in process memory. It is never logged, never written to DataStore/plaintext, never included in Android auto-backup (§14).
- Open flow: `KeystoreKeyManager.unwrap()` → `byte[]` → `SupportOpenHelperFactory(key, clearPassphrase = false)`. (Kept for the process lifetime; SQLCipher re-keys per operation internally.)

### 9.2 Lifecycle behaviors (the hard cases the plan demands)

| Event | Behavior |
|---|---|
| First launch | Generate key → wrap → store → create DB. |
| Normal restart | Unwrap from Keystore → open. Transparent. |
| Keystore key invalid/missing **and DB file exists** (reinstall, credential reset, Keystore corruption) | **Never** silently create a new DB. App enters `RecoveryRequired` state: explain data is inaccessible; offer (a) restore from `.fitlog` backup (destructive, confirmed), (b) keep trying later. This is the documented recovery story — portable backups are the user-controlled recovery path (plan §12.1). |
| Keystore key invalid and **no DB file** | Treat as first launch (fresh generate). |
| Biometric enrollment change | Does not invalidate the wrap key (not set at generation); app lock (§10) re-enrollment is handled separately and never gates the DB key. |
| Device migration | Android auto-backup is disabled (§14), so no device-bound key is ever copied. Migration path = `.fitlog` restore on the new device, where a fresh DB key is generated. |
| SQLCipher open failure with valid key (corrupt file) | Same `RecoveryRequired` flow + integrity message; no destructive retry. |

### 9.3 Verification obligations (Task 2)

- Prove encryption is actually active: open the raw DB file and assert the first 16 bytes are **not** `SQLite format 3\0` (plaintext-header check) — an instrumentation test, not an assumption.
- Prove the wrap key round-trips and that `db_key.enc` contains no plaintext key.
- Prove `RecoveryRequired` triggers correctly under a simulated key loss (test-only Keystore alias deletion).

---

## 10. App lock / biometrics (optional feature)

- Preference `appLockEnabled` (DataStore). When enabled, the UI is gated by an opaque lock screen on cold start and on resume-after-background-beyond-threshold.
- **Authentication order** (androidx.biometric 1.4.0):
  1. `BiometricPrompt` with `BIOMETRIC_CLASS_STRONG_BIOMETRIC_ONLY | DEVICE_CREDENTIAL` allowed fallback where the platform supports it (API 28+ behavior);
  2. API 23–27 / devices without biometric hardware: `KeyguardManager.confirmDeviceCredential` (device PIN/pattern/password, API 23+) as the primary gate;
  3. Devices with **neither** biometrics nor a device credential: the lock option is disabled with an explanation (no custom PIN fallback — a custom PIN would be a weaker secret than the platform credential and adds lockout risk).
- ⚠️ `androidx.biometric` minSdk and exact fallback matrix to be confirmed in Task 7 against official docs; API-23 emulator test mandatory.
- Optional `FLAG_SECURE` while locked (blurs recents preview of sensitive data; plan §12.6). Biometrics are access control, not encryption — never presented as a data-recovery mechanism.

---

## 11. Portable `.fitlog` backup format — specification v1

Design goals (plan §11.2): device-independent (passphrase-only), cross-platform implementable **without** reading our source, versioned, authenticated, validated before use.

### 11.1 Container layout (all integers little-endian)

```
Offset  Size  Field
0       6     Magic: ASCII "LFTLOG"
6       1     formatVersion   = 0x01
7       1     kdfId           = 0x01  (Argon2id)
8       1     cipherId        = 0x01  (AES-256-GCM)
9       16    salt            (cryptographically random per backup)
25      1     argon2Iterations = 0x03
26      3     argon2MemoryKiB  = 0x010000 (65536 KiB = 64 MiB)
29      1     argon2Parallelism = 0x01
30      12    nonce           (96-bit, cryptographically random per backup)
40      ...   ciphertext ‖ GCM tag (16 bytes, appended; JCE convention)
```

- The **40-byte header is the GCM AAD** — header tampering fails authentication.
- **KDF**: `Argon2id(passphrase=UTF-8 bytes, salt, t=3, m=64 MiB, p=1) → 32-byte key`. Parameters are explicit in the header so a future upgrade (e.g., m=128 MiB) is a new `kdfId`/parameter row, not a silent change; readers accept every documented (kdfId, params) combination and reject unknown ones.
- **Cipher**: AES-256-GCM, 12-byte nonce, 128-bit tag, via platform `javax.crypto` (API 19+ ✅). Fresh salt+nonce per backup from `SecureRandom`. No custom crypto anywhere.
- **Payload**: UTF-8 JSON (kotlinx-serialization), schema `liftlog-backup-v1` (§11.2). JSON — not binary — so an independent desktop importer can be written from this document alone (plan requirement).

Parameter rationale: 64 MiB / t=3 / p=1 is a deliberately conservative, mobile-friendly Argon2id setting (well above interactive-guessing cost, below desktop-hard parameters); documented here so the choice is explicit and revisable via versioning.

### 11.2 Payload schema (`liftlog-backup-v1`)

```json
{
  "formatVersion": 1,
  "app": { "name": "LiftLog", "versionName": "...", "versionCode": 0 },
  "createdAt": "2026-12-05T12:00:00Z",
  "data": {
    "exercises":            [ { "exerciseId", "name", "category", "equipment?", "exerciseType",
                                "weightConvention", "defaultRepMin?", "defaultRepMax?",
                                "isCustom", "isArchived", "createdAt", "updatedAt" } ],
    "routines":             [ { "routineId", "name", "description?", "createdAt", "updatedAt" } ],
    "routineExercises":     [ { "routineExerciseId", "routineId", "exerciseId", "exerciseOrder",
                                "targetSets", "defaultRepMin?", "defaultRepMax?", "defaultRestSeconds?" } ],
    "sessions":             [ { "sessionId", "routineId?", "routineNameSnapshot?", "sessionName",
                                "startedAt", "completedAt?", "notes?", "createdAt", "updatedAt" } ],
    "sessionExercises":     [ { "sessionExerciseId", "sessionId", "exerciseId", "exerciseOrder", "notes?" } ],
    "sets":                 [ { "setId", "sessionExerciseId", "setNumber", "weightKg?", "actualReps?",
                                "targetRepMin?", "targetRepMax?", "isWarmup", "isCompleted", "rir?",
                                "createdAt", "updatedAt" } ],
    "bodyweightMeasurements":[ { "measurementId", "measuredAt", "weightKg", "notes?", "createdAt", "updatedAt" } ],
    "preferences":          { "weightUnit", "appearance", "visualStyle" }
  }
}
```

- Timestamps: ISO-8601 UTC strings in JSON (human-auditable); converted to epoch-ms on import.
- Enum values: exact TEXT names from §5.2 (no ordinals).
- Nothing device-bound is included (no keys, no Keystore material) — by construction the file restores anywhere.

### 11.3 Writer flow

`BackupRepository.createFitlog(uri)`: snapshot all tables in one read transaction → serialize → derive key from user passphrase (Argon2id, fresh salt) → encrypt → write header+ciphertext via SAF `OutputStream` → verify by re-reading and authenticating the written file before reporting success.

### 11.4 Reader / validation / restore (import safety, plan §11.3, §12.5)

Strict pipeline; **any** failure ⇒ live data untouched, specific error shown:

1. Size guard (reject > 200 MB before parsing).
2. Magic + version: reject unknown/newer-than-supported `formatVersion`; support listed older versions via explicit upgraders (none for v1 yet).
3. KDF/cipher ids must be known; extract salt/nonce/params.
4. Derive key, decrypt+authenticate **whole payload** (GCM tag verifies header AAD too).
5. Parse JSON; reject unknown `formatVersion`; validate **every record**: UUID shape/format, enum membership, numeric ranges (weight ≥ 0, reps ≥ 0, rir ≤ 10, target_min ≤ target_max), timestamp sanity (no future-dated `started_at` beyond a small skew, `completed_at ≥ started_at`), duplicate-ID detection within the file, and full FK closure (every `sessionExerciseId` resolves, every `exerciseId`/`routineId` resolves, ordering ints ≥ 1).
6. **Pre-restore summary** shown to user: backup date, session count, set count, exercise count, bodyweight count (plan §11.3).
7. Apply in ONE DB transaction:
   - **Full restore**: confirm-warned delete-all (FK-safe order) then insert-all.
   - **Merge**: per-record upsert by UUID. Conflicts (same UUID, differing content) are collected into a `MergeReport`; default policy = **keep existing**; user chooses per conflict or in batch: keep-existing / use-incoming / skip. Non-conflicting new UUIDs insert. FK order respected; a single unresolved-conflict mode can abort the whole merge transactionally.
8. Commit only if everything succeeded; rollback leaves the previous dataset bit-identical.

### 11.5 Cross-platform implementability

The format above (magic, fixed offsets, KDF params, GCM AAD convention, JSON schema) is fully specified without reference to our code — sufficient for an independent Windows/macOS importer (future desktop tooling is out of scope for the app, plan §14, but the format must not block it).

---

## 12. JSON / CSV export design (plan §11.4)

- **JSON export**: the same `liftlog-backup-v1` payload **schema** (minus encryption) — one documented schema serves both backup and plain export; versioned by the same `formatVersion`. Unencrypted-export warning dialog is mandatory.
- **CSV exports** (UTF-8 **with BOM** for spreadsheet compatibility; RFC 4180 quoting; ISO-8601 dates; canonical kg values plus a `weight_unit` column; display-unit conversion never rewrites data):
  - `liftlog_sets.csv` — one row per set: `session_id, session_name, session_date, exercise_id, exercise_name, exercise_type, weight_convention, set_number, target_rep_min, target_rep_max, weight_kg, actual_reps, is_warmup, is_completed, rir, notes`.
  - `liftlog_bodyweight.csv` — `measurement_id, measured_at, weight_kg, notes`.
  - `liftlog_exercises.csv`, `liftlog_routines.csv` (+ routine-exercise rows with a `routine_exercises` section file if needed — finalized in Task 7 against real data).
- All exports go through SAF (§13); temp files are avoided entirely (stream to the user-chosen URI).

---

## 13. Android backup / data-extraction policy (plan §12.3)

**Decision: `android:allowBackup="false"`** plus explicit `dataExtractionRules`/`backupRules` XML that exclude everything (belt-and-braces for OEM tools that honor D2D rules even when auto-backup is off).

Rationale: the DB is encrypted with a **device-bound** Keystore-wrapped key. Copying it via cloud backup or device-to-device transfer to a new phone produces an unusable file (key never travels) — exactly the trap the plan warns about. Excluding everything makes behavior deterministic: **the only supported migration path is a verified `.fitlog` restore.**

Documented limitation: third-party OEM clone tools that image `/data` without honoring backup rules are outside app control; the onboarding/settings data-loss warning (plan §11.6) covers this. No sensitive data is placed in auto-backup-eligible locations anyway (DB excluded; DataStore prefs contain no secrets — the wrapped key lives in `files/`, excluded).

Verification obligation (Task 7): manifest + rules XML reviewed against official auto-backup/D2D docs for targetSdk behavior; AGP 9.5 ships experimental automated backup/restore testing (noted in release notes ✅) — evaluate in Task 7, optional.

---

## 14. Storage Access Framework flows

- **Create backup / export**: `ACTION_CREATE_DOCUMENT` with mime `application/octet-stream` (`.fitlog`) / `text/csv` / `application/json`; user picks location (local folder, USB via system provider). Stream writes; no `MANAGE_EXTERNAL_STORAGE`, no broad permissions.
- **Open backup / import**: `ACTION_OPEN_DOCUMENT` + `takePersistableUriPermission` only if re-opening is needed (it isn't — each import re-prompts; simpler and safer).
- Persisted URIs: none required. No file is written outside the user-chosen document or app-private storage.
- Permissions requested by the app: **none** beyond default (no INTERNATION... no `INTERNET` permission at all — core app is offline by construction; ⚠️ confirm no transitive dependency forces it, checked in Task 1 manifest review).

---

## 15. Error handling, logging, privacy, component security

- **Logging**: release builds use a logging wrapper that redacts/omits anything DB-, workout-, key-, or passphrase-related; no `Log.*` of sensitive content anywhere (plan §12.6). Debug builds still avoid keys/passphrases.
- **Exceptions**: user-facing operations surface typed, actionable errors ("Backup corrupted", "Wrong passphrase", "Storage unavailable"); crash loops never auto-delete data.
- **Manifest**: no exported components except the launcher `MainActivity` (`exported="true"` required, `launchMode` default); no services/providers/receivers. No permissions (§14). `android:usesCleartextTraffic="false"` (default, stated explicitly). No network security config needed (no network usage).
- **Release hygiene**: `isMinifyEnabled` + resource shrinking for release with keep rules verified; no debug interfaces; no secrets in repo (the DB key is generated at runtime, never committed).
- **Import safety**: enforced by the §11.4 pipeline (size, schema, FK, ranges, no arbitrary SQL construction — imports insert via Room DAOs only; no archive/container formats used, so no path-traversal surface).

---

## 16. Testing strategy

### 16.1 Layers

| Layer | Scope | Tools |
|---|---|---|
| JVM unit tests (`app/src/test`) | `ChartAggregator` (all Task 6 fixtures: multi-range same-date, warm-up heavier than working, incomplete sets, unspecified range, tied maxima), `RecordsAnalyzer`, `BodyweightAnalytics`, `.fitlog` writer/reader round-trip + tamper/truncate/wrong-passphrase/future-version cases against **fixed test vectors**, JSON/CSV schema output, merge conflict policy, unit conversion math | JUnit, kotlinx-coroutines-test, Turbine |
| Instrumentation (`app/src/androidTest`) | Room CRUD/FK/transactions; migration chain tests (`MigrationTestHelper`); SQLCipher-active proof (raw file header check); key wrap/unwrap + `RecoveryRequired` simulation; process-death workout recovery; SAF backup→restore on a **second app installation** (test APK with different applicationId suffix) and ideally a second emulator | androidx.test, Room testing, Compose UI test |
| UI tests | Core flows: start routine workout → log sets → complete → appears in history with correct sets; theme switch persists | Compose UI test |
| Manual/device | API 23 emulator + Android 12 device/emulator smoke per task | — |

### 16.2 Device/emulator matrix

| Target | Purpose | Status |
|---|---|---|
| Android 12 (API 31/32) emulator or the user's physical Android 12 device | Primary real-world target (plan §4.1) | ⚠️ Not yet available — must be provisioned before Task 4 |
| API 23 emulator (minSdk) | Minimum-compatibility proof | ⚠️ **Risk**: no official ARM64 API-23 system image exists; on Apple-Silicon hosts this may require an x86_64 emulator (Intel host/CI) or a physical API-23 device. To be resolved in Task 1; if impossible, API 23 verification is reported as **NOT RUN** with reason, per plan rules — minSdk is still *set* to 23 and dependency-level compatibility is verified statically. |

### 16.3 Commands (to be created with the wrapper in Task 1; all currently ❌ NOT RUN — no project/JDK/SDK exists yet)

```
./gradlew assembleDebug              # debug build + APK
./gradlew testDebugUnitTest          # JVM unit tests
./gradlew connectedDebugAndroidTest  # instrumentation (device/emulator required)
./gradlew lint                       # static analysis
./gradlew assembleRelease            # release build (Task 8 gate)
```

README.md will be created in Task 1 containing **only** commands verified in this environment.

---

## 17. Task dependency map

| Task | Depends on | Key architecture artifacts consumed |
|---|---|---|
| 0 (this doc) | — | — |
| 1 Foundation + design system | Task 0 approval | §2 toolchain, §3 structure, §4 theme/nav |
| 2 Database + persistence | Task 1 | §5 schema, §9 encryption/key lifecycle |
| 3 Library + routines | Task 2 | §5.2/§5.5 seeding, §6 repos |
| 4 Active workout + set logging | Task 3 | §7 lifecycle/autosave/recovery |
| 5 History + bodyweight | Task 4 | §5 entities, §8.3 |
| 6 Analytics + charts | Task 5 | §8 aggregation rules, §2 Vico |
| 7 Backup/restore/security/exports | Approved §11–§13 + Tasks 2–6 | §9–§15 |
| 8 Refinement + QA + Retro | Tasks 1–7 | §4 Retro tokens, §16 matrix |

### Risks register

| # | Risk | Impact | Mitigation |
|---|---|---|---|
| R1 | KSP release compatible with Kotlin 2.5.0 not yet identifiable (§2.1) | Task 1 build setup blocked | Resolve from KSP GitHub releases at Task 1; fallback: pin Kotlin to latest KSP-paired version |
| R2 | AGP 9.x / Gradle 9.x toolchain churn (new major line; built-in-Kotlin and DSL changes possible) | Build setup friction | Use AGP-blessed defaults (Gradle 9.6.0, JDK 17); fall back to latest AGP 8.x line if 9.x blocks the Compose setup — decision recorded before Task 1 code |
| R3 | `sqlcipher-android` 4.21.0 is young (small community) | Encryption instability | Task 2 verifies with the §9.3 tests before any feature builds on it; legacy library is deprecated so no drop-in alternative exists — if it fails, escalate to user with options |
| R4 | Bouncy Castle 1.87 on API 23 (Java-8+ bytecode, provider registration) | Backup KDF unavailable on minSdk | Task 7 smoke test on API 23 emulator; if broken, evaluate BC older line or bundled-`bcprov` shrink; **no** silent KDF downgrade (plan §11.2) |
| R5 | Vico minSdk unverified | Chart library may demand > 23 | Inspect AAR manifest in Task 6; alternative: AndroidView-wrapped maintained View chart lib, or custom Compose Canvas chart (aggregation math is ours either way) |
| R6 | API 23 emulator unavailable on this host (§16.2) | Min-SDK runtime proof limited | Report as NOT RUN with reason per plan; static dependency verification + physical-device option |
| R7 | No JDK/Android SDK installed yet | Nothing builds until Task 1 provisioning | Explicit Task 1 prerequisite list in README; install steps documented there |
| R8 | compileSdk/targetSdk 37 availability | Build config | Verified as AGP-9.5-supported; confirm platform install in Task 1, fallback 36 |

---

## 18. Open items requiring user input before/within Task 1

1. **Approve this architecture** (gate for Task 1).
2. `applicationId` — `com.liftlog.app` proposed; confirm or supply your own (permanent once installed).
3. Backup KDF parameters (64 MiB / t=3 / p=1) — confirm, or request stronger (slower) settings.
4. App-lock absence fallback: on devices with neither biometrics nor a device credential, the lock option will be disabled (no custom PIN). Confirm acceptable.

Everything else in this document is an engineering decision recorded here with rationale; none requires user input unless it later conflicts with a product requirement (then the plan wins and the conflict is escalated, per plan §15).

---

## 19. Change history

| Date | Change |
|---|---|
| 2026-12-05 | Initial DRAFT created for Task 0. Dependency versions verified against Maven repository metadata and official docs; environment inspected (no JDK/Android SDK installed); open items listed in §18. |