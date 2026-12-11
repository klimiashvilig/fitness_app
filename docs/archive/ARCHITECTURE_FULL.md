> ARCHIVED design history. Not current. See /README.md, /ARCHITECTURE.md and /BACKUP.md for the current docs. Section numbers (§) cited in source comments refer to the full architecture file.
# LiftLog — Technical Architecture

## 0. Document status

| Field | Value |
|---|---|
| **Status** | `APPROVED` |
| **Implements** | `LIFTLOG_PROJECT_PLAN.md` (revision of 2026-12-04), Task 0 deliverable |
| **Created** | 2026-12-05 |
| **Reviewed** | Full re-verification audit per `LIFTLOG_ARCHITECTURE_REVIEW_PROMPT.md`, conducted 2026-12-05 02:51–04:30 UTC (= 2026-12-04 18:51–20:30 US Pacific, the user's local timezone). All dependency claims re-checked against primary sources, including direct AAR manifest inspection. Corrections applied in place; see §19 change history. |
| **Approval** | **APPROVED by the product owner 2026-12-05** per `LIFTLOG_APPROVAL_AND_TASK1_PROMPT.md`. Decisions D1–D5 approved exactly as specified there: **D1 = Option A (minSdk 24)**, **D2 = architecture approved** (this corrected, reviewed version), **D3 = `com.liftlog.app`**, **D4 = Argon2id t=3 / m=64 MiB / p=1 with reader ceilings (m ≤ 256 MiB, t ≤ 10, p ≤ 4)**, **D5 = device-authentication-only app lock (no LiftLog PIN)**. Task 1 is authorized; Task 2 and later remain gated. Approval does not mean every dependency combination has been proven by a successful build — unverified items (⚠️) remain and must be build-verified in Task 1/2. |

Verification legend used throughout:

> **Current status of the timed-exercise addendum (updated 2026-12-10 — Task 8 design-correction final pass):** §20 contains the timed-exercise architecture (measurement/load measurement model, Room schema v1 → v2 migration, session measurement/load-configuration snapshots, historical semantics, analytics, backup compatibility policy). It was approved 2026-12-10 (product-owner decisions D-T7-1, D-T7-2, D-T7-3 (DEFER), D-T7-4, and D-T7-6 — plan §28), then **IMPLEMENTED AND VERIFIED the same day and formally accepted by the product owner** (plan §24A/§24A.10; the two corrective passes are recorded in §7.15/§7.15.1). The implemented schema is **version 2** (`LiftLogDatabase.MIGRATION_1_2`; `app/schemas/.../2.json` committed). What remains a proposal is only the `.fitlog` payload compatibility policy (§11.2/§20.6) — **D-T7-5 is OPEN, a Task 8 decision** — and Task 8 / Task 9 implementation is not authorized.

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
6. **Visual quality** — token-based theme system supporting Modern (ship first) and Retro (Task 9, renumbered 2026-12-10 — formerly "Task 8") over one set of screens.
7. **Small dependency set** — every dependency below is justified by a requirement; nothing is added for fashion.

Additional operating constraints: no Internet permission for core functionality; no accounts, cloud sync, analytics, or advertising SDKs; **minSdk 24 (Android 7.0) per approved decision D1 (2026-12-05) — supersedes the plan's original API 23 requirement**; must run on the user's Android 12 device.

### Environment baseline (inspected 2026-12-05; **provisioned during Task 1, 2026-12-05**)

| Item | State |
|---|---|
| Git repository | ✅ Exists; branch `master`; baseline docs commit `95752d0`; pre-existing uncommitted documentation edits to the plan (preserved). |
| JDK | ✅ Installed (Task 1): Homebrew `openjdk@17` = **17.0.21.1** at `/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home` (user-level install approved by product owner; keg-only — set `JAVA_HOME` explicitly, as the README documents). |
| Android SDK | ✅ Installed (Task 1): Homebrew cask `android-commandlinetools` → SDK root `/opt/homebrew/share/android-commandlinetools` with `platform-tools` (37.0.3), `platforms;android-37.0`, `platforms;android-37.2`, `build-tools;36.0.0`, `emulator` (37.3.10), system-images `android-31`/`android-24` `google_apis` `arm64-v8a`; licenses accepted. Repo `local.properties` (git-ignored) points at this root. |
| Gradle | ✅ Repository ships the committed **Gradle wrapper 9.6.0** (Task 1); no system Gradle installed or needed. |
| Emulators/AVDs | ✅ Created (Task 1): `liftlog_api31` (Android 12, `medium_phone`, arm64) and `liftlog_api24` (API 24 minimum, `Nexus 5X`, arm64). Both booted headless on this Apple-Silicon host and ran the app — R6's minimum-SDK concern is resolved (an official ARM64 API-24 image exists). |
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
| Kotlin (KGP) | **2.5.0 via AGP built-in Kotlin** | AGP 9 enables **built-in Kotlin** by default; the `org.jetbrains.kotlin.android` plugin is **not** used (incompatible with the AGP 9 DSL). Declaring `org.jetbrains.kotlin.plugin.compose` / `org.jetbrains.kotlin.plugin.serialization` at ≥ 2.2.10 in the top-level plugins block makes Gradle align KGP to that version automatically (official "Migrate to built-in Kotlin" doc). Kotlin 2.5.0 is required to read the metadata of Vico 3.2.3 (Kotlin 2.3.21-generation) and 3.4.0 (2.4.21-generation); KGP 2.5.0 artifacts all verified present (POM HTTP 200: `kotlin-gradle-plugin`, `compose-compiler-gradle-plugin`, compose + serialization plugin markers). | ✅ **build-verified in Task 1 (2026-12-05)**: full `assembleDebug` compiled with AGP 9.5.3 + built-in Kotlin aligned to 2.5.0 via the plugin declarations (R1/R11 mechanism confirmed) |
| Compose compiler plugin | `org.jetbrains.kotlin.plugin.compose` **2.5.0** (+ `plugin.serialization` 2.5.0) | POM existence verified; doubles as the KGP-alignment declaration above | ✅ **build-verified in Task 1** (Compose compile + serialization-generated navigation routes compiled) |
| KSP | **2.3.15** (version-independent KSP) | Since KSP 2.3.0, KSP versions are no longer tied to a Kotlin version (AGP 9.6 migration doc, official). No Kotlin-2.5-paired (`2.5.0-*`) KSP exists on Maven Central (verified 2026-12-05; latest KSP is 2.3.15). AGP ≤ 9.5 only enforces a KSP *floor* (auto-upgrades anything below 2.2.10-2.0.2); declaring 2.3.15 explicitly is permitted. Room recommends KSP (KSP2 supported since Room 2.7.0-alpha13; official Room release notes). | ✅ **build-verified in Task 2 (2026-12-05)**: KSP 2.3.15 × KGP 2.5.0 × AGP 9.5.3 processed the Room 2.8.5 compiler over all 7 entities — generated `LiftLogDatabase_Impl` + 4 `*_Dao_Impl` classes and exported `app/schemas/.../1.json` (R1 resolved; fallback ladder not needed) |
| compileSdk / targetSdk | **37** (`compileSdkMinor = 2` → platform `android-37.2`; targetSdk 37) | AGP 9.5 supports up to API 37. **Task 1 build finding:** Compose UI 1.13.1 requires compiling against ≥ 37.1 ("Recommended action: … at least 37.1, for example 37.2" — AGP build error); `platforms;android-37.2` installed and AGP 9's `compileSdkMinor` DSL used. minSdk is **24** (approved D1), independent of compile/target SDK. | ✅ **build-verified in Task 1** (R8 resolved) |
| SDK Build-Tools | **36.0.0** (AGP default) | AGP 9.5 release notes | ✅ |

### 2.2 Dependency verification evidence (review audit, 2026-12-05 02:51–04:30 UTC)

Method: latest **stable** versions from `maven-metadata.xml` (repo1.maven.org / dl.google.com, pre-releases excluded). **minSdk values were read directly from downloaded AAR `AndroidManifest.xml` files** — primary-source evidence, stronger than documentation claims. Room minSdk from official AndroidX release notes; SQLCipher from its official README plus AAR inspection; Bouncy Castle Argon2id confirmed in bc-java source; Kotlin plugin artifacts confirmed by POM existence (HTTP 200).

| Dependency | Coordinate / version | minSdk evidence (AAR manifest unless noted) | Status |
|---|---|---|---|
| Compose BOM (latest — **selected under approved Stack A**) | `androidx.compose:compose-bom:2026.12.00` → ui/foundation **1.13.1**, material3 **1.5.0** | `ui-android-1.13.1.aar`: **24** | ✅ verified / ✅ minSdk 24 = Stack A minimum (D1) |
| Compose BOM (pinned, Stack B — rejected by D1) | `compose-bom:2026.09.00` → ui/foundation **1.12.1**, material3 **1.4.0** | `ui-android-1.12.1.aar`: **23** | ✅ verified (not selected) |
| Navigation Compose (latest — **selected**) | `androidx.navigation:navigation-compose:2.10.2` | AAR: **24** | ✅ verified / ✅ minSdk 24 = Stack A minimum (D1) |
| Navigation Compose (pinned, Stack B — rejected by D1) | `2.9.8` | AAR: **21** | ✅ verified (not selected) |
| DataStore (latest — **selected**) | `androidx.datastore:datastore-preferences:1.3.0` | `-android` AAR: **24** | ✅ verified / ✅ minSdk 24 = Stack A minimum (D1) |
| DataStore (pinned, Stack B — rejected by D1) | `1.2.1` | AAR: **23** | ✅ verified (not selected) |
| Room | `androidx.room:room-runtime/-ktx/-compiler:2.8.5` (stable 2026-09-09) | Official release notes: minSdk **23** (raised from 21 in 2.8.0-rc02); Kotlin 2.0+; KSP recommended (KSP2 since 2.7.0-alpha13); `setDriver` API exists since 2.7.0, legacy SupportSQLite path still supported in 2.8.x | ✅ |
| androidx.sqlite | `androidx.sqlite:sqlite:2.7.0` (the exact pairing documented by the SQLCipher README; 2.7.1 also stable) | AndroidX baseline | ✅ |
| SQLCipher for Android | `net.zetetic:sqlcipher-android:4.21.0` | README: API 23+; AAR manifest: **23**; AAR contains `jni/{arm64-v8a,armeabi-v7a,x86,x86_64}/libsqlcipher.so` — all four ABIs verified from the artifact | ✅ fully verified |
| Biometric (latest — **selected**) | `androidx.biometric:biometric:1.4.0` | AAR: **24** | ✅ verified / ✅ minSdk 24 = Stack A minimum (D1); used in Task 8 per approved D5 (renumbered 2026-12-10, formerly "Task 7"). Re-checked 2026-12-10: Google Maven metadata lists **1.4.0 as the latest stable release** (`lastUpdated` 2026-12-02). NOT yet in `libs.versions.toml` — adding it is a Task 8 deliverable (§10.1). |
| Biometric (pinned, Stack B — rejected by D1) | `androidx.biometric:biometric:1.1.0` | AAR: **14** | ✅ verified (not selected) |
| Vico charts (latest — **selected**: 3.4.0) | `com.patrykandpatrick.vico:compose-android` — **3.4.0** (built with Kotlin stdlib 2.4.21, CMP 1.12.2) / 3.2.3 (stdlib 2.3.21, Stack B only) | `compose-m3-android` AARs: 3.0.0 → **23**, 3.2.3 → **23**, 3.4.0 → **24**; `compose-android-3.2.3.aar`: **23** | ✅ verified per version / ✅ 3.4.0 minSdk 24 = Stack A minimum (D1) |
| core-ktx | `androidx.core:core-ktx:1.19.1` | AAR: **23** | ✅ |
| activity-compose | `androidx.activity:activity-compose:1.13.0` | AAR: **23** | ✅ |
| Lifecycle | `androidx.lifecycle:lifecycle-runtime-compose` / `lifecycle-viewmodel-compose`: **2.11.1** | AAR: **23** | ✅ |
| Serialization | `org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0` | Pure Kotlin/JVM | ✅ |
| Coroutines | `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0` | Pure JVM/Android | ✅ |
| Crypto (Argon2id KDF) | `org.bouncycastle:bcprov-jdk15to18:1.87` | Pure Java, compiled to JDK 1.5–1.8 bytecode targets (the safest bytecode target for older devices); `Argon2BytesGenerator` + `Argon2Parameters.ARGON2_id` / `ARGON2_VERSION_13` confirmed in bc-java source. **Re-verified against the actual artifact 2026-12-10** (Task 8 planning pass): `bcprov-jdk15to18-1.87.jar` downloaded from `repo1.maven.org` (HTTP 200; Maven metadata lists 1.87 as latest/release); `Argon2Parameters.class` bytecode major version **49** (Java 5 — loads on any API level); `Argon2BytesGenerator.generateBytes(byte[], byte[])` + `Argon2Parameters.Builder` (ARGON2_id / VERSION_13 / withIterations / withMemoryAsKB / withParallelism / withSalt) confirmed via `javap`; memory ceiling via the `org.bouncycastle.argon2.max_memory_exp` security property confirmed in the builder bytecode (exact enforcement semantics in §11.6). AES-256-GCM uses the **platform** `javax.crypto` (API 19+), not BC. | ✅ artifact-verified 2026-12-10 (minimum-SDK runtime smoke test still scheduled for Task 8 — renumbered 2026-12-10). NOT yet in `libs.versions.toml` — adding it is a Task 8 deliverable. |
| Test-only (JUnit, coroutines-test, Turbine, MockK, androidx.test) | JUnit **4.13.2** (Task 1). Task 2 resolved the test stack as actually needed: kotlinx-coroutines-test **1.11.0** (matches coroutines 1.11.0), androidx.test runner **1.7.0** / core **1.7.0** / ext-junit **1.3.0** (AAR manifests: minSdk **21** — compatible with the app's minSdk 24; verified from artifacts 2026-12-05). **Turbine and MockK were NOT added** — repositories are suspend-only (no Flows until Task 3 UI) and hand-written fakes/assertions need no mocking library; "resolves at Task 2" meant "when first needed" | Pure JVM (JUnit, coroutines-test); AndroidX test AARs | ✅ all build-verified in Task 2: 21/21 JVM unit tests; 24/24 instrumentation tests on API 24 + API 31 |
| Compose UI test (Task 3) | `androidx.compose.ui:ui-test-junit4` — **BOM-managed** (Compose BOM 2026.12.00 → ui-test 1.13.1, the same release train as compose-ui whose AAR minSdk 24 is audit-verified; the androidTest build's manifest merger enforces minSdk compatibility at build time). Test-only: never packaged into the app APK. The BOM platform is re-declared on `androidTestImplementation` because AGP 9's androidTest configuration does not inherit the implementation-level constraint (empty-version resolution failure caught during Task 3) | AndroidX test AAR (same train as compose-ui 1.13.1) | ✅ build-verified in Task 3: UI tests compile and run on API 24 + API 31 |

Explicitly **rejected or not adopted**:

| Candidate | Why |
|---|---|
| `net.zetetic:android-database-sqlcipher` (legacy) | **Officially deprecated** — superseded by `sqlcipher-android`; legacy will not receive 16KB-page-size support (github.com/sqlcipher/android-database-sqlcipher, fetched 2026-12-05). |
| `com.pinterest:phaser` (Argon2id) | **Not published on Maven Central** (404 on `com/pinterest/phaser/`, no search match, 2026-12-05); availability/maintenance unverifiable. Bouncy Castle chosen instead. |
| `bcprov-jdk18on` | Works, but `bcprov-jdk15to18` (same 1.87 source) targets older-JDK bytecode — strictly safer for API 23 devices. |
| Vico `compose-m3` / `compose-m2` artifacts | They pull `org.jetbrains.compose.material3` (JetBrains CMP Material3) alongside our AndroidX Material3 — two parallel theming stacks. Use `compose-android` core + our own token adapter instead (chart colors/styles are passed explicitly). |
| Vico **3.4.0** under Stack B | minSdk 24 (AAR-verified). Only usable under Stack A. |
| Biometric **1.4.0** under Stack B | minSdk 24 (AAR-verified). Only usable under Stack A. |
| `tools:overrideLibrary` manifest hack | Would compile but risks runtime crashes on API 23 — dishonest compatibility. Rejected. |
| MPAndroidChart / AndroidPlot | View-based (not Compose-native); would need `AndroidView` interop. |
| KGP 2.2.10 (AGP 9 built-in default) | Cannot read metadata from Vico 3.2.3+ (Kotlin 2.3/2.4-generation artifacts). The compose/serialization-plugin-2.5.0 alignment mechanism (§2.1) is the verified alternative. |
| WorkManager | Not required by any core feature (rest timer is in-app). Added only if a future requirement genuinely needs it. |
| Hilt/Koin DI | Single-module app; manual DI via an `AppContainer`/`ServiceLocator` keeps the dependency set small (plan: "prefer a small, maintainable dependency set", "avoid unnecessary architecture complexity"). |

### 2.3 Dependency stacks — **RESOLVED: D1 = Option A (Stack A, minSdk 24), approved 2026-12-05. Stack B is REJECTED and must not be selected.**

**Audit finding (material, preserved as evidence):** the current versions of five core dependencies declare **minSdk 24** — Compose UI 1.13.1 (BOM 2026.12.00), Navigation Compose 2.10.2, DataStore 1.3.0, Biometric 1.4.0, and Vico 3.4.0 (all AAR-manifest-verified). The plan originally mandated **minSdk 23** and (plan §4.1) required that a dependency/minSdk conflict be documented with trade-offs and decided by the user before the minimum SDK changes. This was escalated as **decision D1**; the product owner approved **Option A (minSdk 24, Stack A)** on 2026-12-05 (`LIFTLOG_APPROVAL_AND_TASK1_PROMPT.md`). The plan has been updated accordingly (header, §4.1, Task 1/2 acceptance criteria, §27/§28/§31).

**Stack A — minSdk 24 (Android 7.0, 2016) — ✅ SELECTED (approved D1, 2026-12-05):** all-latest verified versions (Compose BOM 2026.12.00, Navigation 2.10.2, DataStore 1.3.0, Biometric 1.4.0, Vico compose-android 3.4.0, Room 2.8.5, SQLCipher 4.21.0, core-ktx 1.19.1, activity-compose 1.13.0, lifecycle 2.11.1). Simplest, most current, longest-maintainable; drops only Android 6.0. The user's Android 12 target device is unaffected. **This is the stack Task 1 implements.** Per the approval, Task 1 must still verify the actual build of this toolchain/dependency combination — approval does not pre-empt build verification.

**Stack B — minSdk 23 — ❌ REJECTED by D1 (2026-12-05). Do not select.** (Preserved for history only: still-current core plus pinned Compose BOM **2026.09.00** (ui 1.12.1, material3 1.4.0), Navigation **2.9.8**, DataStore **1.2.1**, Vico compose-android **3.2.3**, Biometric **1.1.0**; every element was minSdk-23-compatible as of the audit date, at the cost of five libraries running 1–4 versions behind, an old Biometric release, mandatory manifest re-verification on every future bump, and transitive-CMP risk R5.)

### 2.4 MinSdk compatibility gate

Under the selected Stack A (D1 approved): every dependency's AAR manifest `minSdkVersion` is inspected (method in §2.2) and recorded before adoption — the audit precedent (Biometric 1.4.0 → 24, Compose 1.13 → 24, Navigation 2.10 → 24, DataStore 1.3 → 24) shows documentation claims alone are insufficient. The only dependency with native code is `sqlcipher-android` (minSdk 23 ✅, four ABIs ✅, verified from the artifact). Everything else is pure Kotlin/Java/AndroidX.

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

`applicationId` / namespace: `com.liftlog.app` ✅ (approved D3, 2026-12-05; permanent once installed).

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

`androidx.navigation:navigation-compose` — **2.10.2** (Stack A, approved D1) — with **type-safe routes** (kotlinx-serialization-based route objects, supported since Navigation 2.8 ✅). Bottom navigation bar with five destinations:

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
 │     └── RetroColors.light  / .dark    (§3.3 plan tokens; dark variant to be designed in Task 9)
 ├── LiftLogTypography    (Roboto-based; numeric styles use fontFeatureSettings = "tnum"
 │                          for tabular numerals on weights/reps/dates)
 ├── LiftLogSpacing       (4dp-based scale: 4/8/12/16/24/32)
 └── LiftLogShapes        (Modern: 8–12dp radii; Retro: 4–8dp; neither uses pill-everything)
```

- `SYSTEM` resolves via `isSystemInDarkTheme()`; `LIGHT`/`DARK` force via `lightColorScheme`/`darkColorScheme` selection inside the theme.
- Chart series colors come from the token set, so series identity is style-consistent; series are **always** also labeled (legend + tooltip text) — never color-alone (plan §3.5).
- Retro ships in Task 9 (renumbered 2026-12-10 — formerly "Task 8"); the token interface is fixed now so no screen changes are needed then.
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
- `CHECK` constraints where cheap: `weight_kg >= 0 OR weight_kg IS NULL`, `actual_reps >= 0 OR NULL`, `target_rep_min <= target_rep_max OR NULLs`, `rir` within 0..10. **Task 2 implementation note (2026-12-05):** Room's annotation DSL cannot express SQLite CHECK constraints (verified against Room 2.8.5 sources — `@Entity`/`@ColumnInfo` have no CHECK support), so these invariants are enforced at the **repository validation boundary** (`data/repo/Validation.kt` — pure, JVM-tested) rather than in table DDL. The repository layer is the only sanctioned write path (§3 boundary rules), so the data-integrity intent is preserved; DB-level CHECKs remain available later via a non-destructive table-recreation migration if defense-in-depth is ever desired. Target-range semantics are tightened to "both bounds NULL (Unspecified bucket) or both present with min ≤ max" — a half-specified range is rejected, because §8.1 buckets are exact `(min, max)` pairs. Recorded as plan KI-7 + §27 decision log; flagged for user awareness.
- Multi-row operations (session start, reordering, restore, merge) run inside transactions. **Task 2 note:** transaction boundaries live in the repository layer via `RoomDatabase.withTransaction` (room-ktx) rather than DAO-level `@Transaction` methods, keeping multi-record orchestration out of the DAOs (e.g. `replaceRoutineExercises`, `replaceSets`; rollback verified by instrumentation test).

### 5.4 Migration strategy

- Room versioned migrations from **version 1**. `exportSchema = true`; schema JSON committed to the repo; every migration has an instrumentation test (`MigrationTestHelper`) plus an `autoMigrations`-free explicit path. **Never** `fallbackToDestructiveMigration` in production builds (plan §10).
- **Predefined-exercise seeding — IMPLEMENTED DECISION (Task 3, 2026-12-06):** the schema stays at **version 1**; seeding is deliberately NOT a migration and NOT an `onCreate`-only callback (a database created during Task 2 never sees `onCreate` again). Instead, `ExerciseRepository.ensureCatalogSeeded()` runs an idempotent `INSERT OR IGNORE` (`ExerciseDao.insertIfAbsent`, conflict-ignore keyed on the `exercise_id` primary key) whenever a feature first needs the catalog. This also populates an already-created, empty version-1 development database, and it is safe to repeat on every launch/app update:
  - Only MISSING rows are inserted. User edits to built-ins, archived state, and custom exercises are never overwritten (no upsert-replace, no destructive migration, no data clear).
  - Seed rows carry the **fixed UUID literals** documented in `data/db/SeedExercises.kt` (the §5.4 "constant table"), so a `.fitlog` merge can match built-ins by identity.
  - Seed rows carry a fixed `CATALOG_FROZEN_AT` timestamp (2026-12-05T00:00:00Z) so the same built-in has identical metadata on every device (deterministic backups/merges).
  - **Future catalog additions**: append rows with NEW fixed UUIDs (generated once, never reused or altered); existing rows are untouched on the next `ensureCatalogSeeded`. **Future catalog renames** are not applied automatically — a rename is a library-level edit of the existing row (§5.2: renames propagate to history via the live join); re-seeding must never silently rename user-visible rows.
- **Schema-version bump 1 → 2 — IMPLEMENTED AND VERIFIED 2026-12-10 (Task 7, plan §24A; accepted):** the additive migration shipped as `LiftLogDatabase.MIGRATION_1_2` — **12 new columns** (`measurement_mode` + `load_mode` + duration target defaults on `exercises`; duration target defaults on `routine_exercises`; the duration record on `set_entries`; the `measurement_mode` + `load_mode` + `weight_convention` **snapshots** on `session_exercises`) plus 5 backfill UPDATEs — with `exercise_type` retained as a deprecated legacy classification. Full design, migration SQL, and compatibility analysis in **§20 (implemented; §7.15/§7.15.1 record the corrective passes)**. The implemented schema is **version 2**; `app/schemas/.../2.json` is committed. (Historical note: Tasks 2–6 ran on version 1; the §5.4 seeding decision below predates this bump.)
  - Superseded option (kept for history): the earlier draft proposed seeding inside "Migration v1" as explicit INSERTs. That is impossible for an already-created v1 database (no 1→1 migration exists) and the Task 3 authorization requires the schema to stay at v1; the idempotent insert path above satisfies the same determinism goals.

### 5.5 Predefined library — FROZEN (Task 3, 2026-12-06)

The final catalog is frozen in `SeedExercises.kt`: **53 exercises** covering all ten plan §6.1 categories (Chest 7, Back 6, Shoulders 6, Biceps 5, Triceps 5, Legs 8, Glutes 3, Core 5, Cardio 4, Other 4), including every named §6.1 example (Bench Press, Incline Bench Press, Dumbbell Fly, Pull-ups, Lat Pulldown, Seated Row, Shoulder Press, Lateral Raises, Barbell Curl, Hammer Curl, Triceps Pushdown, Squat, Leg Press, Leg Extension, Leg Curl, Hip Thrust, Romanian Deadlift, Plank, Crunches, Hanging Leg Raise). All rows: `is_custom = 0`, unarchived at seed time, null exercise-level target ranges (targets live in routines/sets per plan §6.3/§7.2), fixed UUIDs per §5.4.

- Type/convention assignments follow the §5.3-consistency rule enforced by `Validation.requireWeightConventionMatchesType`: WEIGHTED and BODYWEIGHT_PLUS_LOAD use PER_ITEM (dumbbell-style) or COMBINED_TOTAL (barbell/machine/cable/added-load); BODYWEIGHT_ONLY, REP_ONLY, and TIMED use NONE.
- **TIMED rows are catalog data only** (Plank, Side Plank, and the cardio machines): the TIMED enum value already exists in the v1 schema, and Task 4's set logging handles timed exercises per §5.2/§7.2. Task 3 deliberately does NOT offer TIMED as a selectable type for custom exercises (timed-exercise *support* is a later enhancement, plan §6.2 item 4).
- Built-in management rules (plan §6.2, §5.5): built-ins are **rename + archive only** in the UI (category/type/convention are catalog-owned and shown read-only); custom exercises are fully editable. Exercises are never deleted — archive-only preserves historical references (§5.2).

---

## 6. Repository / domain boundaries

Interfaces (defined in `data.repo` API position, implemented against DAOs):

```kotlin
interface ExerciseRepository      // browse/CRUD/archive; seeded + custom. Task 3 adds
                                  // ensureCatalogSeeded() — the idempotent §5.4 seeding path
interface RoutineRepository       // routine CRUD, duplicate (independent identities, one
                                  // transaction), transactional slot replacement, and the
                                  // Task 3 editor primitives createRoutineWithExercises /
                                  // saveRoutineWithExercises (routine + slots atomically)
interface SessionRepository       // start(from routine|empty|previous), resume, finish,
                                  // add/move/remove exercise, add/edit/remove/complete set,
                                  // notes; in-flight session query (completed_at IS NULL);
                                  // Task 5: reactive completed-history summary projection
                                  // (observeCompletedHistory / observeLatestCompletedHistory —
                                  // counts via SQL subqueries, never the full set tree per row)
                                  // and the historical-edit boundary saveCompletedSession
                                  // (session id, started_at, completed_at, routine provenance
                                  // frozen from the stored row; refuses unfinished/missing)
interface BodyweightRepository    // measurement CRUD, latest, delta, range query; Task 5:
                                  // reactive listings (observeMeasurements, observeLatestAndPrevious)
                                  // newest-first by measured_at with a measurement_id tie-break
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
- `domain/analytics/BodyweightAnalytics` — deltas, rolling average (§8.3). Task 5 implements
  the deterministic ordering + latest/previous + latest-minus-previous-difference part (pure,
  JVM-tested); charts/period changes/rolling average stay Task 6.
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

- **Write-through**: every field edit (weight, reps, target range, warm-up, completion, notes, order) persists immediately via a repository suspend call inside a transaction; UI debounces *input* (e.g., text commit) but state is durable before navigation away — enforced on **every** exit path by the finish/exit flush gate (§7.6/§7.8). There is no per-set "save" button (plan §7.3).
- **Editor lock during the exit flush**: while `isExiting` is set, every editor control is disabled at the UI (`editable = !state.isExiting`) **and** every input/mutation callback is guarded in the ViewModel (`isEditorLocked`) — an edit landing mid-flush cannot schedule a new debounce job that the flush-then-navigate sequence would cancel (§7.9). Exit routes stay enabled (re-entry is idempotent behind the synchronous guard); a failed flush restores editability with the entered text intact.
- Set completion is an explicit user action — entering values never marks a set complete.
- **Recovery**: because all state lives in the DB, after process death the app simply re-queries the in-progress session (§7.2). No SavedStateHandle dependency for workout state; ViewModel rehydration is a pure DB read. Instrumentation test kills the process mid-workout and asserts full recovery (Task 4 acceptance).

### 7.4 Finish

Sets `completed_at`; computes duration; shows summary (exercises, sets, new records detected via `RecordsAnalyzer`); optional final note.

### 7.5 Task 4 implementation record (2026-12-06)

Task 4 implemented §7.1–§7.4 on the **unchanged version-1 schema** — no migration, no new columns
(`workout_sessions` / `session_exercises` / `set_entries` already carry every field the lifecycle
needs). New-record detection stays deferred to Task 6 (`RecordsAnalyzer` does not exist yet); the
summary reports exercises, duration, and completed/incomplete set counts instead.

| Area | Implementation |
|---|---|
| Start flows | `SessionRepository.startWorkoutFromRoutine` / `startEmptyWorkout` / `startWorkoutFromPreviousSession`, each one transaction. Routine start freezes `routine_name_snapshot`, records provenance-only `routine_id`, copies slot order + default set counts, and resolves each set's target range (slot default → exercise default → none) **at creation**. |
| Previous-session copy | Copies exercise order, set structure, weight, target range, and warm-up flag as editable suggestions. **Never** copies actual reps, RIR, or any completion flag; provenance stays null (a previous session is not a routine selection). Rationale in plan §27: results are not today's plan. |
| Active-session policy | **Exactly one in-progress session.** Starting anything while one is unfinished is refused with an explicit resume/finish prompt (Train dialog) — never silent, never a second active session, and the existing session's data is never deleted or abandoned. Resume re-reads the same row. |
| Autosave | Write-through via repository suspend calls; typed numeric/text entry is debounced (450 ms) and also committed on the IME action. A value that cannot be parsed is never written, so the last valid stored value survives malformed input. All writes are serialized through one `Mutex` in `ActiveWorkoutViewModel`: each field edit is a read-modify-write of one set row, and unsynchronized concurrent commits lost an update in testing (target range + RIR applying together). |
| History + prefill | `getPreviousPerformance(exerciseId, excludeSessionId)` = newest **completed** session that logged the exercise, excluding the session being logged (an in-progress session can never be history). `prefillFromPrevious` applies the pure `domain/model/PrefillSets.kt` merge: fills only blank fields, never overwrites entered data, appends extra previous sets as independent new rows, never copies completion. |
| Finish + post-edit | `completeSession(sessionId, completedAt)`; summary computed by the pure `domain/model/SessionSummary.kt` (`sessionDurationMillis` → null when unfinished or when stored timestamps would be negative; `SetCounts` separates completed from incomplete). Editing a completed session keeps its id and `completed_at` and never reopens it. |
| Units | Canonical kilograms only, with no conversion at the boundary — **no kg/lb preference exists yet** (recorded as plan KI-8 rather than inventing a second preference system). Weight fields are labelled explicitly, including the dumbbell convention and the bodyweight-plus-load distinction. |
| UI surface | `ui/workout/ActiveWorkoutScreen.kt` + `ActiveWorkoutViewModel.kt`; `WorkoutDestination(sessionId)` is a type-safe sub-destination mapped to the Train tab, and the route carries the session id rather than in-memory state. The exercise picker is shared with the routine editor via `ui/components/ExercisePickerSheet.kt`. |
| Seeding | The workout screen calls `ensureCatalogSeeded()` on load so the picker is never empty on a fresh install that never opened the exercise library (idempotent, no version bump). |
| Timed exercises | Selectable but not value-loggable: no weight/reps inputs and an explicit note, because the schema has no duration column (plan KI-9). Storing seconds in `actual_reps` would misrepresent the record. |

Verified: 53/53 JVM unit tests, 75/75 instrumentation tests on API 24 + API 31, and a production
smoke on both emulators that includes a real `am force-stop` / relaunch mid-workout (logged values,
warm-up flag, completion flag, and the finished state all survive). Details in plan §22.1.

### 7.6 Task 4 corrective review record (2026-12-06)

An authorized corrective pass (`LIFTLOG_TASK4_CORRECTIVE_REVIEW_PROMPT.md`) re-verified the three
review findings against the Task 4 implementation commit and fixed all three. **The version-1
schema is unchanged — no migration, no new columns, `app/schemas` untouched.** Details in plan
§22.2; decisions in plan §27.

| Area | Hardened behavior |
|---|---|
| Reorder (Finding A) | `replaceSessionExercises` updates retained rows **in place** — Room 2.8.5's `@Upsert` inserts and falls back to a plain `UPDATE … WHERE <pk> = ?` on conflict (verified in the generated `SessionDao_Impl`; never a DELETE), so the `set_entries` `ON DELETE CASCADE` never fires for retained exercises. Ownership is validated before any write: submitted non-blank row ids must belong to the target session, a retained row keeps its exercise (a reorder never reassigns), blank-id rows are explicit adds of a known exercise, duplicates/bad orderings are rejected. Only rows the submission omits are deleted (destructive for that exercise only), all in one transaction; a failure rolls back without deleting any sets. |
| Finish (Finding B) | `ActiveWorkoutViewModel.finish()` refuses completion while any text buffer holds uncommittable text — inline per-field errors + an actionable message; the buffer stays on screen until corrected or cleared (clearing commits null), never silently discarded. Otherwise it cancels the pending debounced jobs and synchronously flushes **every** buffer (session/exercise notes, weight, reps, target range, RIR — only rows whose value actually changes) under the write mutex with failures propagating, and only then sets `completed_at` and shows the summary. The mutex is never held while waiting on jobs that need it. |
| Start flows (Finding C) | The one-active-workout policy (§7.2) is enforced **at the transaction boundary**: all three start paths check `getInProgressSession` and insert inside one serialized `withTransaction` block, so concurrent starts cannot both win; the loser receives the typed `ActiveSessionConflictException` carrying the existing session. The Train tab keeps the resume/finish-first dialog (the conflict routes into it) and adds a synchronous `isStarting` in-flight guard so a double tap cannot queue two start requests — UI convenience only, the repository is the enforcement boundary. |
| Autosave (two latent defects found while re-verifying) | (1) In-flight **note buffers survive reloads** exactly like set-field buffers (exercise notes keyed by row id; session notes for the same session) — previously every persisted set field triggered a reload that reset unsaved notes, and the note's own debounced commit then persisted the reset. (2) **In-place refreshes no longer swap in the loading state** — every mutation/autosave reload used to blank the whole list (visible flash + scroll-position reset + a node-less window that made UI tests flaky); only the first load of a session shows it. |

Verified: 53/53 JVM unit tests, **86/86** instrumentation tests on EACH of API 24 + API 31
(fresh cold-booted emulators, final sources), lint clean, and an adb-driven production smoke on
both emulators covering: a two-exercise workout with populated sets, reorder with no set-data
loss, type-then-immediately-finish with the values persisted through completion / leaving the
screen / re-opening (Edit sets + the previous-session suggestion), and a rapid double-tap start
with the refusal dialog, resume, finish, and a succeeding fresh start.

### 7.7 Task 5 implementation record (2026-12-07)

Task 5 implemented the History list, the historical detail, editing/deleting completed sessions
from History (KI-10 resolution), the real bodyweight section, and the database-backed Home
summaries — **on the unchanged version-1 schema** (no migration, no new columns, `app/schemas`
untouched). Details in plan §23; decisions in plan §27.

| Area | Implementation |
|---|---|
| History list | `SessionDao.observeCompletedSessionSummaries` / `observeLatestCompletedSessionSummary` — reactive Flow queries projecting **summary rows only** (session columns + exercise/completed-set/total-set counts as correlated SQL subqueries), newest `completed_at` first with a deterministic `session_id ASC` tie-break; unfinished sessions are excluded by the query. `HistoryViewModel` collects the flow, so the list updates itself after finishing/editing/deleting — no manual refresh. |
| Historical detail | `SessionDetailDestination(sessionId)` → `ui/history/SessionDetailScreen.kt` + ViewModel: a plain DB read of the session, its exercises (ordered), and their sets (ordered), with library names resolved (archived exercises labelled). Compact logbook presentation: weight/reps only when present, target range explicit ("target 6–8" or "target unspecified"), warm-up/working distinction, and completed/incomplete as **text** — never color alone. Duration reuses the Task 4 `sessionDurationMillis` guard (null → dash, never negative). Reloads on every entry so post-edit values are the persisted ones. |
| Editing a completed session (KI-10) | New type-safe route `EditCompletedWorkoutDestination(sessionId)` (mapped to the **History** tab) renders the existing Task 4 editor over an already-completed session — it never routes through the resume/start flow and cannot create or touch an active workout. The editor states the autosave model explicitly for completed sessions ("changes save automatically…") and replaces the inert Finish button with an explicit **Done**. Session-note writes dispatch through the new `SessionRepository.saveCompletedSession` boundary: `session_id`, `started_at`, `completed_at`, `routine_id`, `routine_name_snapshot`, and `created_at` are taken from the stored row, so an edit can never reopen the session, move timestamps, or re-point provenance; the method refuses unfinished/missing sessions. Set/exercise edits reuse the Task 4 primitives (transactional, ownership-validated, in-place reorder). |
| Deletion | The detail screen's Delete opens an explicit confirmation naming the workout and stating the deletion is permanent, then deletes via the established FK/CASCADE contract — only the session and its owned session-exercise rows and sets; routines, other sessions, and the library are untouched. Deleting an already-missing session is a safe no-op at the repository boundary. Success pops back to History, whose reactive query has already dropped the row. |
| Bodyweight (plan §8.3, Task 5 scope) | `BodyweightDao`/`BodyweightRepository`: every listing newest-first by `measured_at` with a deterministic `measurement_id ASC` tie-break (SQL and the pure `BodyweightAnalytics` mirror agree); irregular timestamps stored/returned at millisecond precision, never normalized. Latest/previous come from a two-row query by **timestamp, never insertion order**; fewer than two measurements yield "first measurement" — the difference is unavailable, never a fake zero. Progress screen: real CRUD (add/edit sheet with weight + local date/time + note; per-row edit/delete with confirmation), summary card with the signed difference. Exercise-progression charts stay an explicitly badged demo (Task 6). |
| Bodyweight validation (§4) | `Validation.requireBodyweight` now requires a **positive, finite** kilogram weight (zero, negative, NaN, and infinity rejected) and a positive `measured_at` (consistent with the `started_at` rule); notes stay unconstrained nullable text. The UI input parser rejects the same values with actionable messages and never silently substitutes the current time. |
| Local↔UTC conversion | The entry fields use strict `yyyy-MM-dd` / 24-hour `HH:mm` patterns; conversion uses `java.util.Calendar` (the standard API available at minSdk 24 — `java.time` would need API 26/desugaring). Documented, unit-tested DST behavior: a nonexistent local time (spring-forward gap) resolves forward by the gap; a local time occurring twice (fall-back overlap) resolves to the **second** (standard-time) occurrence; invalid calendar dates (Feb 30) are rejected, never rolled over. |
| Home summaries | `HomeViewModel` collects two reactive queries (newest completed-session summary; newest two measurements). Home shows exactly those two cards plus the Start-workout action — demo cards removed; no weekly dashboard, records, or chart previews (those are Tasks 6/7). Last-workout tap → the session's History detail; bodyweight tap → the Progress tab. |
| UI test hardening (found while verifying) | Two Compose semantics lessons extended into the shared helper/tests: (1) a `testTag` on text **inside a clickable row** is absorbed by the merged semantics tree — tests target the row-level tag; (2) `setFieldText` now waits for the field node to be composed before typing (the editor's top bar composes before its scrollable content on a cold first test, which burned the old retry budget instantly). |

Verified: 70/70 JVM unit tests, **113/113** instrumentation tests on EACH of API 24 + API 31
(fresh cold-booted emulators, final sources), lint clean, and an adb-driven production smoke on
both emulators covering: a completed workout created and finished through the UI, edited from
History (values persisted, completion timestamp unchanged) and surviving `am force-stop`/relaunch,
deleted-with-confirmation scoping, and bodyweight add/edit/delete with summary recalculation.

### 7.8 Task 5 corrective pass record (2026-12-07)

An authorized corrective pass (flush historical edits before exit; Task 5 scope only — Task 6 not
started) fixed a confirmed data-loss defect: editing a completed session from History uses the
debounced commit path (450 ms), but **every** exit path left the editor immediately — popping the
route clears the ViewModel and cancels the pending debounce jobs, silently discarding the user's
last edits. The finish flow already had the right machinery (`flushAllBuffers` under `writeMutex`);
completed sessions simply never used it. **The version-1 schema is unchanged** — no migration, no
new columns, `app/schemas` untouched. Details in plan §23.1; decisions in plan §27.

| Area | Hardened behavior |
|---|---|
| Exit gate | `ActiveWorkoutViewModel.requestExit(onExited)` is the single safe-exit path. It validates every current text buffer with the finish flow's own rules (`collectInvalidBuffers` — uncommittable text blocks the exit with inline per-field errors + an actionable message, buffers stay on screen), then cancels the pending debounced jobs and flushes **every** buffer (session notes, exercise notes, weight, reps, target range, RIR — only rows whose value actually changes) through the existing `flushAllBuffers` under `writeMutex`, and calls `onExited` (the actual navigation) **only after every write succeeds**. A completed session's fields go through the `saveCompletedSession` frozen-identity boundary, so `session_id`/`started_at`/`completed_at`/provenance/`created_at` stay frozen and the session can never be reopened or converted into an active one. A flush failure keeps the user in the editor with the entered text intact and the error surfaced; the exit is retryable. A synchronous `isExiting` guard prevents a double-tapped Done from navigating twice. Before the first load completes (or after a load failure) there is nothing to flush, so the exit proceeds immediately — the user is never trapped on a broken screen. |
| No bypassing route | `ActiveWorkoutScreen` routes **every** exit through the gate: the completed-session **Done**, the top-bar back, the summary's **Done**, and the system/gesture back (`BackHandler` → the activity's `OnBackPressedDispatcher`). The active-workout back uses the same gate (pending edits are flushed; invalid text blocks with the same inline errors). No route pops the editor directly anymore. |
| Validation seam | `collectInvalidBuffers` + `InvalidBuffer` extracted from the ViewModel as top-level `internal` pure functions shared by `finish` and `requestExit` (and `MAX_RIR` moved to `NumericInput.kt`) — the gate's rules are now JVM-unit-testable (`ExitValidationTest`, 7 tests); the navigation/flush behavior around them is covered by `Task5CorrectiveUiTest` (6 Compose UI tests on isolated encrypted databases), following the Task 4 corrective pattern (the project has no JVM seam for AndroidViewModels — no Robolectric — so VM behavior is proven by instrumentation, as in §7.6). |

Verified: 77/77 JVM unit tests, **119/119** instrumentation tests on EACH of API 24 + API 31
(fresh cold-booted emulators, final sources), lint clean (0 errors), and an adb-driven production
smoke on both emulators: weight/reps/notes edits followed **immediately** by Done or Back (top
bar and system back) persisted through leaving the screen and `am force-stop`/relaunch with the
session's identity, timestamps, and provenance unchanged; invalid weight blocked the exit with
the inline error and the buffer retained, and correcting it unblocked with the corrected value
stored; 0 fatal exceptions.

### 7.9 Task 5 corrective follow-up record (2026-12-08 00:09 UTC = 2026-12-07 16:09 US Pacific)

An authorized corrective follow-up (prevent edits during the exit flush; Task 5 scope only — Task 6
not started) closed the window the §7.8 gate left open: the gate flushed the buffers already in
the state, but the editor stayed interactive **while the flush was in flight** — an edit landing
mid-flight scheduled a **new** 450 ms debounce job that the flush-then-navigate sequence cancelled
when the route popped and cleared the ViewModel, silently discarding that last keystroke (the same
data-loss class §7.8 fixed, one window later). **The version-1 schema is unchanged** — no
migration, no new columns, `app/schemas` untouched. Details in plan §23.2; decisions in plan §27.

| Area | Hardened behavior |
|---|---|
| UI lock (first line) | `ActiveWorkoutScreen` derives `editable = !state.isExiting` and threads it through every editor control: value-stepper fields and ± buttons, warm-up/complete toggles, set/exercise move buttons, add/remove exercise and set, notes fields, and the finish button. Exit routes (top-bar back, completed-edit Done, summary Done) deliberately stay enabled — re-entry is idempotent behind the synchronous `isExiting` guard, and disabling them would trap a user whose first press landed mid-flight. |
| Callback guards (second line) | `ActiveWorkoutViewModel` guards all 24 input/mutation callbacks with `if (isEditorLocked) return` (`isEditorLocked` = `_state.value.isExiting`), so even a racing or programmatic mutation cannot schedule a debounce job during the flush; `finish()` also refuses while `isExiting` is set. The failure path is unchanged: a flush failure resets `isExiting = false`, restoring editability **with the entered text intact** (buffers were never cleared), and the exit stays retryable. |
| Test seams | `lockWriteMutexForTesting()` (`writeMutex.tryLock()`) / `unlockWriteMutexForTesting()` hold the exit flush suspended mid-flight deterministically (kotlinx `Mutex` has no thread affinity — a test-thread hold suspends the ViewModel's coroutine inside `withLock`). The Compose UI tests run against a new **debug-only host activity** (`app/src/debug/.../DebugTestHostActivity.kt`; `createAndroidComposeRule<MainActivity>` fails because MainActivity's `onCreate` calls `setContent`). UI tests latch on ViewModel state (`isExiting` true→false), not on the save-error snackbar — the consume-then-show `LaunchedEffect` pattern cancels the suspended `showSnackbar` on consume (material3 1.5.0 removes it within ~1 frame; verified from the library sources). That defect was recorded as plan **KI-11** and fixed by the Task 5 final polish — the ViewModel then buffered one-shot messages in a `Channel` presented by ONE screen-level collector (§7.10; the channel mechanism was later made lifecycle-correct in §7.11); the ViewModel-state latch remains the deterministic test approach. |

Verified: 77/77 JVM unit tests, **122/122** instrumentation tests on EACH of API 24 + API 31
(fresh cold-booted emulators, final sources), lint clean (0 errors), and an adb-driven production
smoke on both emulators: weight/reps typed and Back tapped **immediately** → flushed and offered
for resume, with resume showing the typed values in enabled fields (no lock leak); the
completed-session edit through Done persisted with frozen timestamps; force-stop/relaunch reloaded
the corrected weight; 0 fatal exceptions.

---

### 7.10 Task 5 final polish record (2026-12-08 22:35 UTC = 14:35 US Pacific)

The authorized final polish pass (Task 5 scope only — Task 6 not started) closed the two remaining
known workout-screen defects: transient overlays survived the exit gate, and one-shot messages used
the consume-before-display latch that could swallow them (plan **KI-11**, recorded in §7.9).
**The version-1 schema is unchanged** — no migration, no new columns, `app/schemas` untouched.
Details in plan §23.3; decisions in plan §27.

| Area | Hardened behavior |
|---|---|
| Overlay dismissal | `ActiveWorkoutScreen` observes `state.isExiting` and dismisses every transient overlay the moment an exit starts: the exercise picker, the set-details sheet, and the remove-exercise/remove-set confirmations. Previously an open overlay could survive the exit gate while the flush ran and the route popped underneath it. |
| One-shot messages (KI-11) | `ActiveWorkoutViewModel` buffers one-shot messages in a `Channel<String>(Channel.UNLIMITED)` exposed as `receiveAsFlow()`, presented by exactly ONE screen-level collector that calls `SnackbarHostState.showSnackbar`. Emission is a private `trySend` (`emitSnackbarEvent`); the old `message`/`saveErrorMessage` state fields and `consumeMessage()`/`consumeSaveError()` are gone. Messages queue in order and are never dropped by recomposition; nothing replays after navigation (the channel is cancelled in `onCleared`); the suspended `showSnackbar` is no longer cancelled on consume. The exit-flush gate of §7.8/§7.9 is unchanged, and `TrainViewModel`'s separate message pattern was not in scope and is untouched. **Superseded in part by §7.11 (Task 5 final corrective pass): the channel outlived the screen — the single NavHost keeps the ViewModel on the back stack when the user switches tabs, so messages buffered while the screen was inactive could resurface on return; the stream is now a `replay = 0` `SharedFlow` (`BufferOverflow.SUSPEND`) collected inside `repeatOnLifecycle(STARTED)`, and events emitted while the screen is inactive are discarded permanently.** |
| Test seams | `hasPendingSnackbarEvent()` (internal, `@OptIn(ExperimentalCoroutinesApi::class)`) lets JVM tests assert a message was queued without depending on UI timing. New UI coverage: `Task5SnackbarUiTest` (4 tests) and `Task5OverlayExitUiTest` (5 tests). **Test-harness finding:** an on-screen snackbar intercepts the Compose test harness's click dispatch even for `performClick` on enabled buttons — post-snackbar clicks now wait with `awaitCondition` (Compose `waitUntil`) until the snackbar text is absent; production is unaffected (buttons sit physically above the snackbar bounds). Four pre-existing UI tests whose clicks landed after a queued snackbar were corrected with this pattern. **The `hasPendingSnackbarEvent()` seam was removed in the Task 5 final corrective pass (§7.11) together with the channel.** |

Verified: 77/77 JVM unit tests, **131/131** instrumentation tests on EACH of API 24 + API 31
(fresh cold-booted emulators, final sources), lint clean (0 errors), and an adb-driven production
smoke on both emulators: an invalid weight blocked the exit with the KI-11 snackbar AND the inline
field error visible in production; the corrected value exited and persisted through resume; finish
showed the "Workout finished" snackbar alongside the summary header with the honest incomplete-set
report; 0 fatal exceptions.

---

### 7.11 Task 5 final corrective pass record (2026-12-09 01:37 UTC = 2026-12-08 17:37 US Pacific)

The authorized final corrective pass (Task 5 scope only — Task 6 not started) closed the staleness
window the §7.10 KI-11 fix left open: the unlimited `Channel` outlived the screen — the app uses a
single NavHost, and switching tabs keeps the Workout destination's ViewModel on the back stack
while its composable is gone, so messages emitted in that window stayed buffered and could
resurface on return. **The version-1 schema is unchanged** — no migration, no new columns,
`app/schemas` untouched. Details in plan §23.4; decisions in plan §27.

| Area | Hardened behavior |
|---|---|
| Event stream | `ActiveWorkoutViewModel` owns `MutableSharedFlow<String>(replay = 0, extraBufferCapacity = SNACKBAR_BUFFER_CAPACITY (= 8), onBufferOverflow = BufferOverflow.SUSPEND)`, exposed as `snackbarMessages = snackbarEvents.asSharedFlow()`. With `replay = 0` an emission with no active subscriber is not retained — events emitted while the screen is inactive are discarded permanently and can never resurface. The finite buffer + `SUSPEND` still queues ordinary bursts in order when the collector is busy with a suspended `showSnackbar`, and an over-capacity burst suspends the producer instead of silently dropping (the `tryEmit` approach, rejected by the authorization). |
| Delivery | Suspending `emit()` is the primary mechanism: `emitSnackbarEvent` is a private suspend function, and `markInputError` became suspend with it (every caller is a suspend context). `finish()`/`requestExit` are plain UI callbacks and cannot suspend, so their invalid-buffer gate messages are delivered with `viewModelScope.launch { emitSnackbarEvent(message) }` — the project's existing dispatcher convention. |
| Lifecycle-aware collection | `ActiveWorkoutScreen` collects inside `lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED)` with the owner from the existing `LocalLifecycleOwner.current`: collection stops when the lifecycle falls below STARTED (an in-flight `showSnackbar` is cancelled with it) and resumes when it returns. ONE screen-level collector and ONE snackbar host — unchanged. The §7.8/§7.9 exit-flush gate, the editor lock, and overlay dismissal are untouched; `TrainViewModel`'s separate message pattern was not in scope and is untouched. |
| Removed seams | `hasPendingSnackbarEvent()`, the `onCleared()` channel cleanup, the `ExperimentalCoroutinesApi` opt-in, and the `Channel`/`receiveAsFlow` imports are gone — no parallel message-delivery system remains. `Task5ExitLockViewModelTest` now proves "no error path entered while locked" with the DB snapshot + no-write window instead of the removed seam. |
| New test coverage | `Task5SnackbarLifecycleTest` (4): discard while inactive (A); ordered buffering under a busy collector (B1); over-capacity burst never silently dropped (B2 — 12 back-to-back gate-blocked finishes, capacity 8, with an invalid weight buffer keeping `finish()` on the gate path); lifecycle-driven stop/resume with no replay (C — a test-owned `LifecycleRegistry` driven RESUMED → CREATED → RESUMED on the main thread via the `currentState` setter — `moveToState` is private in lifecycle 2.11.1 — asserting ACTUAL presentation plus an explicit 3 s stopped-window while CREATED). Tests A/B own their collectors on `Dispatchers.Main` — the same FIFO queue as the ViewModel's emissions — so subscribe/unsubscribe/emit boundaries are exact and the only bounded waits are deadline polls. Requirement D (exit-validation/finish/failure-retry/inline-validation coverage) stays with the existing suites (`Task5SnackbarUiTest`, `Task5ExitLockUiTest`, `Task5ExitLockViewModelTest`). |

Verified: 77/77 JVM unit tests, **135/135** instrumentation tests on EACH of API 24 + API 31
(final sources), lint clean (0 errors), and an adb-driven production smoke on both emulators
(8/8 checks each): the invalid-weight inline error and blocked-exit gate snackbar (active-screen
delivery), the corrected value flushed on exit and surviving resume, the stale-message guard
(finish + tab-switch with no dump in between, then BACK return — summary header present, NO
resurfaced transient snackbar, occurrence-count compared), a clean finish with summary, and
0 fatal exceptions. Three smoke-script bugs (not app defects) were fixed before the run passed:
snackbar polling cadence vs the ~4 s display window on slow emulators, below-the-fold scroll
helpers, and viewport constraints for the finish/done taps.

---

### 7.12 Task 6 implementation record (2026-12-09 06:30 UTC = 2026-12-08 23:30 US Pacific)

Task 6 (analytics and charts) implemented on the **unchanged version-1 schema** (no migration, `app/schemas` untouched) — §8's rules are now real code:

- **`domain/analytics/ChartAggregator` (pure)** implements §8.1 exactly: eligibility (completed session + `is_completed` set + `is_warmup = false` + non-null `weight_kg`), bucket = the exact `(target_rep_min, target_rep_max)` pair with `(null, null)` as the explicit "Unspecified" series (never merged), grouping by `(bucket, local day of started_at)` in the device time zone (the documented timezone caveat stands), value = `max(weight_kg)`, deterministic tie representative (greatest `updated_at`, then `set_id` lexicographic ascending) with the tie count retained for the tooltip ("+N tied sets"). Series order is stable (sorted by `(min,max)`, Unspecified last, neutral gray).
- **`domain/analytics/RecordsAnalyzer` (pure)** implements §8.2: PR per bucket and per actual-reps variant from the same eligible-set projection as the chart, and the Epley estimate `1RM ≈ weight × (1 + reps/30)` on the best eligible set per bucket — rendered under "Estimated 1RM (Epley estimate — not an actual lift)" with the formula on screen. **No PR table is persisted** — everything is recalculated on demand from the authoritative set rows (cheap at the verified data scale; see `AnalyticsPerformanceTest`).
- **`domain/analytics/DateRangeFilter`** implements §8.1's time filters with calendar-correct boundaries: 1M/3M/6M/1Y = `Calendar.add(MONTH, −n)` from the local-midnight start of ONE captured reference instant (never fixed-day approximations); ALL = unbounded. The exercise chart and the bodyweight chart keep **independent filter state**.
- **§8.3 bodyweight**: `BodyweightAnalytics.periodChangeKg` added (last − first within the filtered window); latest/previous/difference remain computed from the FULL dataset regardless of the chart filter. **The optional 7-day rolling average is deliberately deferred** — smoothing irregular timestamps implies interpolation choices that risk misrepresenting sparse data, and §8.3 marks it optional.
- **`data/db/dao/AnalyticsDao` + `RoomAnalyticsRepository`** — read-only projections: trained-exercise list (`EXISTS` on completed sessions, archived/custom included) and chart rows carrying the eligibility filter and `started_at >= :fromMillis` window in SQL, plus the exact set fields the tooltip needs. Existing indexes serve the queries (no schema/index change).
- **Vico integration (verified against the real artifact)**: `com.patrykandpatrick.vico:compose-android:3.4.0` — Maven Central AAR, manifest `minSdk 24`; its `org.jetbrains.compose.*:1.12.2` dependencies are **empty redirect shells** (classes.jar ≈ 259–275 bytes) aliasing AndroidX Compose, so there is **no second theming stack** and the Compose BOM still wins resolution. The API surface used (`rememberCartesianChart`, `CartesianChartHost`, `runTransaction { lineModel { … } }`, `LineProvider.series`, axis/marker/scroll-state APIs) was confirmed via `javap` on the artifact's classes. Chart colors come exclusively from LiftLog theme tokens (`ui/components/charts/LiftLogChart.kt` is the single adapter; scrolling disabled via `rememberVicoScrollState(scrollEnabled = false)`).
- **Two Vico/test lessons found on device**: (1) `CartesianChartModelProducer` must be created **once** (`remember { }`) and updated via re-run `runTransaction` calls — re-creating it per series change (`remember(series) { … }`) violates the library's contract and crashes on recomposition. (2) Vico charts are canvas-drawn, so tooltips are not in the Compose semantics tree — the selected point is **mirrored into a text card** (identical content to the pure, JVM-tested `tooltipForPoint`/`bodyweightTooltip`), and the legend always lists every series (including when all are hidden, with an explicit recovery message) so a hidden series can never become unreachable.
- **KI-8 resolved — kg/lb preference at the UI boundary only** (§5.1's rule, now implemented): `domain/model/WeightUnits.kt` is the single shared conversion (canonical kg unrounded; display lb at `× 2.2046226218`; 1 decimal display, 2 decimals input; signed delta formatting), backed by a persisted DataStore `WeightUnit` preference (default KG) with a real Settings control. Every weight-bearing surface displays AND parses input in the selected unit (workout entry/steppers/validation labels, session detail, Home, bodyweight editor/list, Progress summaries/records/charts/tooltip, history); `ActiveWorkoutViewModel` converts on persist/stepper/exit-validation and re-renders buffers on a unit change. **No DB migration; stored values are never rewritten by a unit switch.**
- **Production fix beyond charts**: `ActiveWorkoutViewModel.load` ran suspend DB reads inside `MutableStateFlow.update` (a CAS-retry loop over a non-suspend lambda) — reads hoisted above a pure state merge (contention could re-run the queries, and cancellation surfaced uncaught executor errors).
- **Test-infrastructure fix**: ViewModels constructed manually in five Task 5 UI test classes were never cleared (the framework only clears provider-managed ViewModels), so orphaned `viewModelScope` coroutines kept querying after the class's harness database was deleted and poisoned later classes. `ManualViewModelRegistry` (UiTestSupport) + an `@After` scope release closes the leak.

Verification: 127/127 JVM + **150/150 instrumentation on EACH of API 24/API 31** (incl. `AnalyticsTask6Test` 7, `AnalyticsPerformanceTest` — 1,200 sessions × 4 sets over 3 years — and `Task6UiTest` 7) + lint 0 errors + adb-driven production smoke on both emulators (chart/records/1RM after a real logged workout, all five date filters, bodyweight chart + filters, Settings kg → lb → kg with the stored kilogram value unchanged, history in the selected unit; 0 fatal exceptions). Release build NOT RUN (Task 8 gate).

### 7.13 Task 6 final corrective pass record — pending-weight lifecycle (2026-12-09 20:35 UTC)

The corrective review of §7.12's unit-transition fix (`a3ec628`) found a data-integrity gap in
`ActiveWorkoutViewModel`'s `pendingWeightKg` map: it stored the exact canonical kilogram value of
a valid text edit but **never retired it after a successful commit**, so the stale value could
override a newer weight written through another path — e.g. type "80 kg", commit succeeds, step
to 82.5 kg, and a later reload/unit-transition/flush still finds `pendingWeightKg[setId] = 80`
and restores it over the stepper's persisted value. The map's lifecycle is now closed on every
write path (commit `2c99c34`):

- **Edit identity** — each valid text edit is stored as a `PendingWeightEdit(version, canonicalKg)`
  with a per-ViewModel monotonic `version`. A successful text commit retires its entry **only
  when the map still holds that same identity**, so an older commit finishing after a newer edit
  can never clear the newer edit's canonical value; `persistRow` now reports success so a FAILED
  commit keeps the entry (the edit is never silently discarded).
- **The stepper consumes the buffer** — `adjustWeight` cancels the set's debounced text job, and
  on a successful write (`mutateSet`'s new `onWritten` hook, under the same `writeMutex`) retires
  the pending entry and **re-renders the text buffer from the value just persisted**, so no later
  commit, transition, or flush can re-derive from the absorbed text. Unit and buffer text are
  read inside the mutex with the row read-modify-write, preserving the §7.12 no-old-unit-text-
  under-new-unit invariant. Non-weight mutations (warm-up, completion) deliberately do NOT touch
  pending entries — the edit is still genuinely uncommitted.
- **Flush close** — a successful `flushAllBuffers` (finish and safe exit share it) clears the map
  once every buffer has been written through; a flush that throws keeps the entries so a retry
  re-flushes the exact canonical values. Empty/invalid buffer behavior is unchanged.
- **Original corrective behavior intact** — the kg/lb transition still re-renders a pending edit
  from its exact canonical value, a debounce racing the transition still persists the old-unit
  kilograms, and both flushes persist the correct canonical value.

New `Task6PendingWeightLifecycleTest` (6 instrumentation tests, real ViewModel + DataStore +
harness database, same determinism model as §7.12's transition test, plus a read-only
`pendingWeightKgForTesting()` seam for direct lifecycle assertions): commit-then-stepper survives
kg→lb→kg; stepper survives finish, safe exit, and the historical-edit flush (frozen identity/
timestamps); an older commit queued on the write mutex cannot clear a newer edit's pending value;
bit-exact canonical kilograms stay authoritative through transitions after commit retirement.

Verification (final sources, JDK from Android Studio JBR / Gradle 9.6.0 wrapper): 127/127 JVM +
**164/164 instrumentation on EACH of API 24 (7.0) and API 31 (12)** + lint 0 errors (same two
intentional informational notes) + adb-driven production smoke 11/11 checks on each emulator
(committed text edit + stepper update → "181.88 lb" after kg→lb — never the stale "176.37 lb";
finish/safe-exit/historical-edit retain the stepper value; "82.5 kg" through the full round trip;
0 fatal exceptions). Three smoke-script bugs (not app defects) fixed before the final run: ERE-
unescaped `(`, a stale `uiautomator dump` re-read after a failed dump, and the API 24 emulator's
soft keyboard staying open over the bottom nav after stepper taps (detected via `dumpsys
input_method`). Schema remains version 1, `app/schemas` untouched.

### 7.14 Task 6 final corrective pass — defect 2: newer text edits versus stepper writes

The source review of §7.13 found one remaining window in `ActiveWorkoutViewModel.adjustWeight`:
`mutateSet` performs **suspending repository work before its `onWritten` callback**, and the editor
stays interactive throughout — so a NEW valid weight text edit could be entered while the stepper
write was suspended, and the (then unconditional) `onWritten` would remove `pendingWeightKg[setId]`
and overwrite the text buffer with the stepper's persisted value, **silently losing the newer
edit** (the set then stored the stepper's older value). §7.13's version check in `persistWeight`
protected text commits but not the stepper callback.

**The concurrency invariant now implemented:** a stepper operation may consume only the text-edit
identity that existed when that operation began. `adjustWeight` captures the pending entry's
`version` synchronously (main thread, before any suspension; absence is the sentinel
`NO_PENDING_WEIGHT_EDIT = -1`, deliberately distinguishable from an entry created mid-flight).
When `onWritten` runs, the stepper retires the entry and re-renders the buffer **unless a newer
identity is present** — versions only increase, so `current > captured` is exactly "a newer edit
arrived after the capture" (including the fresh-entry-where-there-was-none case). A newer edit
survives untouched — pending entry, buffer text, and exact canonical kilograms — and its own
debounce job or the finish/exit flush writes its value; a failed write never reaches `onWritten`,
so it can never discard a pending edit either. When no newer edit arrived, the ordinary behavior
is byte-for-byte unchanged: the stepper's base is the appropriate current value, the new value is
persisted, the consumed entry is retired, and the buffer is re-rendered from the persisted value.
An entry retired mid-flight by its own succeeding commit is NOT a newer edit — the stepper's write
supersedes it and the buffer is still re-rendered (an equality test here wrongly treated that
retired entry as "untouched" and let the stale text survive into a later flush — caught by the
existing `Task6PendingWeightLifecycleTest` on API 31 during this pass). No second synchronization
mechanism was added; the existing `writeMutex` and monotonic identity do all the work.

**Second finding fixed in the same pass (required by the same invariants):** `load`'s in-flight
buffer-preservation snapshot (`preservedText` / notes / session notes) was captured BEFORE its
suspending database reads but merged LATER under `writeMutex` — stale by construction. A reload
still in flight when the stepper wrote its persisted value could capture the pre-stepper text and
then merge it over the stepper's refreshed text after the mutex handoff, reverting the field to
the older value (which a subsequent finish/exit flush would then persist — a stale-value
resurrection). The snapshot is now captured **inside the mutex, immediately before the merge**,
linearizing preservation with it; the captures are pure state reads, so the CAS-safe merge is
unchanged and all database reads stay hoisted above it.

New `Task6StepperRaceTest` (5 instrumentation tests, same determinism model as §7.13 — the real
ViewModel/DataStore/harness database, the stepper held at a controlled suspension point via the
`lockWriteMutexForTesting` seam, never sleep-sampled races): (A) a newer edit entered while the
stepper write is suspended survives it (both the no-pending-at-start and replaced-identity
variants) and the flush commits the newer value; (B) the newer edit rides a kg→lb→kg round trip
after the race with its exact canonical kilograms; (C) the ordinary no-newer-edit stepper behavior
is unchanged through transitions and finish; (D) a failed stepper write (its row deleted mid-
queue) keeps the pending edit and buffer, and a retry persists the intended value. The discriminating
power of (A)/(B) was proven by temporarily reverting the guard: 3 of the 5 tests fail against the
pre-fix `onWritten` with the exact lost-edit signature.

Verification (final sources): 127/127 JVM + **169/169 instrumentation on EACH of API 24 (7.0) and
API 31 (12)** (including all §7.12/§7.13 suites unchanged) + lint 0 errors + adb-driven production
smoke **19/19 checks on each emulator** (typed weight → stepper → newer edit typed during the
stepper's persistence window (guest CPU burners stretch it) converges on the newer value; kg→lb
after the race renders the newer kilograms, never the stepper's; finish and safe-exit-after-race
retain the newer value through resume and History; 0 fatal exceptions). First-run findings, none
an app regression at HEAD: the first API 31 run failed `stepperUpdateSurvivesSafeExitFlush` — the
pre-existing stale-preservation race above (an app defect, fixed here); one later full-suite run
flaked an unrelated `ExerciseLibraryUiTest` Compose timeout on the loaded emulator (passed on
isolated rerun and in every subsequent full run). Schema remains version 1, no migration,
`app/schemas` untouched.

### 7.15 Task 7 corrective pass — duration stepper data loss (typed-input base + stale-callback guard)

The source review of the Task 7 implementation found two data-loss paths in
`ActiveWorkoutViewModel.adjustDuration` — the same defect class §7.13/§7.14 fixed for the weight
stepper, plus one duration-specific ordering defect:

1. **Pending typed input was ignored as the stepper base.** The transform preferred the persisted
   value (`stored != null -> stored`) over the entered text, so with a stored 30 s and a typed
   45 s whose 450 ms debounce had not fired, `+5` saved **35** instead of 50. The base order is
   now: the valid typed duration buffer first, then the stored value, then the same safe zero
   fallback — with the existing 1…86 400 s bounds unchanged and invalid/empty typed text never
   silently accepted as a valid duration (it falls through to the stored value exactly as before).
2. **A stale stepper write could overwrite a newer edit.** `onWritten` unconditionally re-rendered
   `durationText` with the value the stepper saved, so a newer duration typed while the write was
   suspended was destroyed by the older callback — and the subsequent debounce could then persist
   the stale value (the §7.13/§7.14 defect-2 class, verbatim).

**The implementation follows the Task 6 solution with one duration-specific strengthening.**
`onDurationTextChange` now tracks a per-set `pendingDurationSeconds` entry with a monotonic edit
identity (`PendingDurationEdit`, the duration analogue of `PendingWeightEdit`; removed on
empty/invalid text, retired by a successful commit or stepper write **only while it is still that
same edit**, cleared by a successful finish/exit flush, pruned by `load`, kept by a failed write).
`adjustDuration` captures the consumed identity **and the typed base synchronously before any
suspension**; on success `onWritten` retires the entry and re-renders the buffer only when no
newer identity arrived (`current <= captured`, sentinel `NO_PENDING_DURATION_EDIT = -1`). The
**strengthening**: unlike the weight stepper (whose base re-reads the live buffer inside the
transform because it prefers the STORED value), the duration stepper's typed base is captured at
operation start and NOT re-read in the transform — otherwise a newer edit entered mid-flight would
be double-counted by a stepper that never consumed it (its write would persist `newer + step`
while leaving the newer edit pending). The row itself is still re-read under `writeMutex`, so the
read-modify-write invariant of `mutateSet` is unchanged. No new synchronization mechanism: the
existing `writeMutex` and monotonic identity do all the work. Finish/exit guarantees are
unchanged in structure — the exit-flush lock, the debounced-job cancellation, and the
`flushAllBuffers` gate are untouched; the flush now also clears `pendingDurationSeconds`, and an
older in-flight stepper write cannot overwrite a newer edit after the flush because `onWritten`
runs under the same mutex the flush serializes behind (§7.14's ordering argument applies
verbatim).

New `Task7DurationStepperRaceTest` (10 instrumentation tests, the §7.14 determinism model — real
ViewModel + harness database, the stepper held at a controlled suspension point via
`lockWriteMutexForTesting`, bounded polls onto convergence points, never sleep-sampled races):
(A) the stepper uses the pending typed input as its base on increment AND decrement (typed 45 over
stored 30 → 50/40) and falls back to the stored value when the typed buffer is invalid; (B) a
newer edit typed during an in-flight stepper write survives it and is eventually persisted (both
the no-pending-at-start and replaced-identity variants, resolved through finish); (C) a failed
stepper write (row deleted mid-queue) keeps the pending edit and buffer, and a retry persists the
intended value; (D) finish and safe-exit flush the latest pending duration edit, including with
an older in-flight stepper write (the late callback can never replace the flushed value).

Verification (final sources): **148/148 JVM** + **196/196 instrumentation on EACH of API 24 (7.0)
and API 31 (12)** (186 pre-existing + the 10 new; every Task 2–7 suite unchanged) + lint 0 errors
(2 pre-existing dependency-version warnings) + adb-driven production smoke on each emulator
(stored 30 s → typed 45 s → immediate `+5` shows and persists **50**; a newer typed edit entered
during the stepper's persistence window survives and is what exit/finish persists — never the
stepper's intermediate value; exit and finish each flush the latest pending duration edit and
History shows it; 0 fatal exceptions). The failed-write path is not reproducible through the
production UI (it needs DB-level fault injection) and is covered deterministically by the
instrumentation test only. Remaining limitations: the production smoke races the real 450 ms
debounce with adb-latency timing (best-effort by nature — the deterministic guarantee lives in the
instrumentation suite); REPS_AND_DURATION sets share the same code path but were smoke-tested
only through DURATION sets. Schema untouched (still version 2); no migration; `app/schemas`
unchanged; the Task 7 architectural decisions (measurement/load-mode model, v1→v2 migration
policy) are unchanged and D-T7-5 remains OPEN.

#### 7.15.1 Task 7 follow-up corrective pass — newer INVALID and EMPTY duration edits are preserved (all-edits identity)

The source review of the §7.15 corrective pass found one remaining race in the stale-callback
guard: it keyed on the per-set **valid**-pending-entry identity (`pendingDurationSeconds`
presence), but `onDurationTextChange` REMOVES that entry on empty or invalid text — so the entry's
absence was indistinguishable from "no pending edit at operation start". Reproduction: stored 30 s,
typed 45 s, `+5` captured the pending edit, then the user typed `4x` (or cleared the field) while
the write was suspended — the newer edit removed the pending entry, the stepper's `onWritten` saw
`current (-1) <= captured (-1)`, concluded no newer edit had arrived, and **overwrote the user's
newer invalid/empty buffer with its saved value**, erasing input that must stay visible (invalid
text must block finish/exit; an intentional clear must flush `null`).

**Why valid-entry-only identity tracking was insufficient:** the valid-entry map is a
*persistability* structure — it answers "what valid duration is uncommitted?", not "did the text
change?". Two different histories (never edited vs. edited-then-invalidated) produce the identical
observable state (no entry), so no comparison over that map can ever detect the second history.

**The solution — an all-edits per-set text-edit identity:** `onDurationTextChange` now advances a
per-set identity (`durationEditTextVersions`, fed by the existing monotonic `pendingDurationVersion`
counter) on **every** user duration text change — valid, invalid, or empty alike. The identity is
deliberately separate from `pendingDurationSeconds` (which remains the valid-value map for the
commit path) and is never reset by the buffer becoming empty/invalid, a successful valid commit, or
a completing debounce job; it is pruned only when a set is structurally removed (`load`) or the
owning ViewModel/session is discarded — and explicitly NOT cleared by the finish/exit flush, so a
late stepper callback still detects a newer edit after the flush. `adjustDuration` captures the
identity **and** the typed base synchronously before any suspension; after a successful write,
`onWritten` re-renders the buffer from the saved value **only when the identity is still exactly
the captured one** (text equality is never the check — an invalid buffer that happens to equal the
saved value still counts as a newer edit). A newer edit — valid, invalid, or empty — keeps its
buffer verbatim, keeps its pending commit (valid case) untouched, and is committed by its own
debounce job or the finish/exit flush. Behavior that predates the stepper start is unchanged: an
invalid buffer already on screen at operation start still lets the stepper use the stored-value
fallback and still re-renders on completion (its identity did not change), and a failed write still
never touches text or pending state.

New `Task7DurationEditIdentityRaceTest` (5 instrumentation tests, the same §7.14/§7.15
determinism model — real ViewModel + harness database, `lockWriteMutexForTesting` suspension point,
bounded polls; the post-stepper barrier is the newer edit's own one-shot snackbar event, chosen
over the inline `inputError` mark because any later autosave reload re-keys the rows and clears
the mark): **(A)** a newer invalid edit (`45` → stepper → `4x`) survives the callback (buffer stays
`4x`, database holds the stepper's 50), still blocks finish AND exit through the existing gate,
and correcting the input lets finish flush it; the clear-variant proves clearing the invalid buffer
lets the exit flush complete with `null`. **(B)** a newer empty edit survives and the finish flush
stores `null` — the intentional clear is never resurrected. **(C)** with NO valid pending entry at
stepper start, both a newer invalid (`7x`) and a newer empty edit survive the callback (the guard
never depends on a pending entry existing at start). **(D)** the existing `Task7DurationStepperRaceTest`
(10 tests — typed-base increment/decrement, invalid-buffer fallback, newer-VALID-edit survival,
failed-write preservation + retry, finish/exit flushes) is retained unchanged and passes against
the new guard.

Verification (final sources): **148/148 JVM** + **201/201 instrumentation on EACH of API 24 (7.0)
and API 31 (12)** (196 pre-existing + the 5 new; every Task 2–7 suite unchanged) + lint 0 errors
(2 pre-existing dependency-version notices) + `assembleDebug` OK + install/launch smoke on the API
24 emulator (0 fatal exceptions). Remaining limitations: the invalid/empty races are covered
deterministically at the ViewModel + real-database level through the production path (no synthetic
seams in `onDurationTextChange`/`adjustDuration`/`finish`/`requestExit`), but no adb-driven UI
smoke reproduces sub-450 ms interleavings by hand; the weight stepper still uses the valid-entry
identity map (its defect class was fixed separately in Task 6 — the same follow-up reasoning would
apply there but is out of this authorized scope).
Schema untouched (still version 2); Task 7 architectural decisions unchanged; KI-9 stays resolved;
D-T7-5 stays OPEN.

## 8. Chart aggregation and analytics rules (exact)

### 8.1 Exercise progression chart — primary algorithm

Implemented in pure Kotlin (`ChartAggregator`) over rows loaded by an indexed SQL query, so it is unit-testable against fixtures (Task 6 fixture list is mandated by the plan). **IMPLEMENTED 2026-12-09 (§7.12)** — including the bodyweight-exercise plotting rule: v1 plots `weight_kg` as logged for every weight-bearing exercise (no special-casing per type).

**Input filter** (SQL): sets of one exercise, joined through completed sessions, where
`is_completed = 1 AND is_warmup = 0 AND weight_kg IS NOT NULL` (weight-bearing exercises; for `BODYWEIGHT_ONLY`/`REP_ONLY`/`BODYWEIGHT_PLUS_LOAD` the plotted value is total load = bodyweight-context handled per exercise type — for v1 the primary chart plots `weight_kg` as logged; bodyweight-exercise plotting rules are finalized in Task 6 and recorded there).

**Bucketing**: bucket key = `(target_rep_min, target_rep_max)` with `(NULL, NULL)` = the explicit **Unspecified** series (never merged with a defined range, plan §8.1). Ranges are compared as exact pairs; `(4,6)` and `(4,8)` are different buckets.

**Grouping**: `(bucket, localDate)` where `localDate` = the date component of the session's `started_at` in the device's current time zone at query time. ⚠️ Documented limitation: traveling/changing time zone can shift a point's bucket day; storage stays UTC.

**Value**: `max(weight_kg)` within the group (plan §8.1 aggregation rule).

**Deterministic representative set for the tooltip** (required because ties are possible): among tied max-weight sets, choose **the one with the greatest `updated_at`; tie-break by `set_id` lexicographic ascending**. Documented + unit-tested. Tooltip shows: date, weight + current unit, bucket label (e.g., "4–6 reps" or "Unspecified"), actual reps of the representative set, and a "(+N tied sets)" note when ties exist.

**Series colors**: fixed mapping per bucket within an exercise chart, derived from the token palette in a stable order (sorted by (min,max)); Unspecified gets a neutral gray. Colors persist across app restarts for the same bucket set (order is deterministic). Legend is always visible with text labels; hide/show series via legend taps if Vico supports it without custom work (Task 6 verification item).

**Time filters**: 1M/3M/6M/1Y/ALL over `started_at` — implemented with calendar-correct month boundaries from one captured reference instant (§7.12).

### 8.2 Personal records & 1RM (secondary)

- **PR**: highest `weight_kg` among completed working sets, per (exercise, weight_convention, bucket) and per (exercise, actual_reps) variant.
- **Estimated 1RM**: Epley `1RM ≈ w × (1 + reps/30)` on the best set per bucket; UI **must** label it "estimate". Never replaces the actual-weight chart (plan §8.2).
- Records are recalculated on demand; source sets are authoritative. **IMPLEMENTED 2026-12-09 (§7.12)** — no persisted PR table; the Epley heading and formula are rendered on screen.

### 8.3 Bodyweight analytics

- Latest = max `measured_at`; delta vs previous measurement; period change = last − first within filter.
- Optional **7-day rolling average**: for each plotted day, mean of measurements with `measured_at` in `[day−6d, day]` (calendar days, device-local); days without data break the line rather than interpolating falsely. **Deliberately DEFERRED in Task 6 (§7.12)** — smoothing irregular timestamps risks misrepresenting sparse data; the rule above remains the design of record if it is ever implemented.
- Measurement timestamps preserve actual time-of-day (plan §8.3); no same-time assumption anywhere.

---

## 9. Database encryption and Android Keystore key lifecycle

### 9.1 Design

- DB file: private app storage (`databases/liftlog.db`), opened through SQLCipher (`net.zetetic:sqlcipher-android` 4.21.0, minSdk 23 + ABIs verified from the AAR, §2.2). The official README documents two Room integrations: the legacy path `SupportOpenHelperFactory(password.getBytes(UTF_8))` + `.openHelperFactory(...)` and the driver path `SQLCipherDriver(password, ...)` + `.setDriver(...)` (Room ≥ 2.7.0). Room 2.8.5 still supports the legacy path (official Room release notes). **Primary choice: `SupportOpenHelperFactory`** (exact pairing documented by the SQLCipher README with `androidx.sqlite:2.7.0`); the driver path is the documented fallback if Task 2 integration testing favors it. `System.loadLibrary("sqlcipher")` at startup.
- **DB key**: 32 bytes from `SecureRandom`, generated once on first launch.
- **Wrapping**: an AES-256-GCM key inside the **Android Keystore** (alias `liftlog_db_wrap_key`, `KeyGenParameterSpec`: AES/GCM/NoPadding, 256-bit, `setUserAuthenticationRequired(false)` — workout continuity must not require biometrics; `setInvalidatedByBiometricEnrollment(true)` is NOT set, so enrollment changes don't destroy the DB key).
- **Storage of wrapped key**: `files/db_key.enc` (wrapped key bytes + 12-byte GCM IV + version byte), app-private storage. The plaintext DB key exists only in process memory. It is never logged, never written to DataStore/plaintext, never included in Android auto-backup (§13).
- Open flow: `KeystoreKeyManager.unwrap()` → `byte[]` → `SupportOpenHelperFactory(key)` (constructor as documented in the official README; no unverified parameters assumed). (Kept for the process lifetime; SQLCipher re-keys per operation internally.)

### 9.2 Lifecycle behaviors (the hard cases the plan demands)

| Event | Behavior |
|---|---|
| First launch | Generate key → wrap → store → create DB. |
| Normal restart | Unwrap from Keystore → open. Transparent. |
| Keystore key invalid/missing **and DB file exists** (reinstall, credential reset, Keystore corruption) | **Never** silently create a new DB. App enters `RecoveryRequired` state: explain data is inaccessible; offer (a) restore from `.fitlog` backup (destructive, confirmed), (b) keep trying later. This is the documented recovery story — portable backups are the user-controlled recovery path (plan §12.1). |
| Keystore key invalid and **no DB file** | Treat as first launch (fresh generate). |
| Biometric enrollment change | Does not invalidate the wrap key (not set at generation); app lock (§10) re-enrollment is handled separately and never gates the DB key. |
| Device migration | Android auto-backup is disabled (§13), so no device-bound key is ever copied. Migration path = `.fitlog` restore on the new device, where a fresh DB key is generated. |
| SQLCipher open failure with valid key (corrupt file) | Same `RecoveryRequired` flow + integrity message; no destructive retry. |

### 9.3 Verification obligations (Task 2)

- Prove encryption is actually active: open the raw DB file and assert the first 16 bytes are **not** `SQLite format 3\0` (plaintext-header check) — an instrumentation test, not an assumption. ✅ **DONE 2026-12-05** — `EncryptedDatabaseTest.rawDatabaseFileIsNotPlaintextSqlite` (API 24 + API 31); plus `databaseEncryptedUnderDifferentKeyMaterialIsRefusedWithoutDestruction` proves wrong-key material is refused with `DB_UNREADABLE` and the file preserved bit-for-bit.
- Prove the wrap key round-trips and that `db_key.enc` contains no plaintext key. ✅ **DONE 2026-12-05** — `DatabaseKeyLifecycleTest.firstLaunchGeneratesWrappedKeyWithoutPlaintextOnDisk` (file bytes contain no plaintext key; unwrap returns the exact 32-byte key) + `restartUnwrapsTheIdenticalKey`.
- Prove `RecoveryRequired` triggers correctly under a simulated key loss (test-only Keystore alias deletion). ✅ **DONE 2026-12-05** — `DatabaseKeyLifecycleTest.keyLossWithExistingDatabaseThrowsKeyLostAndPreservesDatabase` (Keystore alias deleted while the wrapped-key file and DB file remain → `KEY_LOST` thrown before the DB is touched; DB file bytes unchanged) + `keyLossWithoutDatabaseFileIsTreatedAsFirstLaunch`.

**Task 2 implementation facts (2026-12-05):** the wrapped-key file byte layout is fixed as `[version byte = 1][12-byte GCM IV][ciphertext‖16-byte tag]` with atomic temp+rename writes (§9.1 lists the components, not their order — this is the definitive order; see plan §27 decision log). Keystore wrap-key generation requires `KeyGenerator.getInstance("AES", "AndroidKeyStore")` — algorithm + provider; the single-argument provider-name lookup is invalid (caught during Task 2 verification). The database is opened **lazily** by `AppContainer`, so a `RecoveryRequired` condition can never crash app startup before a feature needs data; surfacing the state in the UI belongs to the backup/restore task (Task 8 territory — renumbered 2026-12-10, formerly "Task 7").

---

## 10. App lock / biometrics (optional feature)

> SUPERSEDED by BACKUP.md (simplified Task 8, 2026-12-10). Retained for history only; not authorized.

- Preference `appLockEnabled` (DataStore). When enabled, the UI is gated by an opaque lock screen on cold start and on resume-after-background-beyond-threshold.
- **Library choice — RESOLVED (D1 = Stack A; D5 approved 2026-12-05):** `androidx.biometric:biometric:1.4.0` (minSdk 24 ✅ = Stack A's minimum; AAR-verified). Device-credential fallback via platform `KeyguardManager.confirmDeviceCredential` remains the universal non-biometric path. (The Stack B pinned alternative `biometric:1.1.0` is rejected with Stack B.)
- **Authentication policy (approved D5 — device-authentication-only, no LiftLog PIN; API 24 → current):**
  1. Strong biometrics when hardware + enrollment exist (BiometricPrompt strong class; device-credential fallback where the chosen library version supports allowed-authenticators — exact API matrix confirmed in Task 8, renumbered 2026-12-10).
  2. Device credential (PIN/pattern/password) via `KeyguardManager.confirmDeviceCredential` (API 23+) as the universal fallback.
  3. Devices with **neither** biometrics nor a device credential: the lock option is **disabled** with an explanation. **No app-specific PIN** — a custom PIN is a weaker secret than the platform credential, adds lockout risk and implementation burden, and buys nothing for UI gating.
- **Enrollment changes / disabling biometrics:** every unlock re-checks `BiometricManager.canAuthenticate()` at prompt time; if biometrics became unavailable (enrollment removed, biometrics disabled in system settings), the flow automatically falls back to the device credential. The lock never depends on biometrics alone.
- **No permanent lock-out:** app lock is **UI-level access control only** — it never gates database encryption or the data itself, and enabling it requires at least one working authentication method at that moment. Worst case (all auth methods later removed / credential forgotten): data remains on the device; recovery is via platform credential reset or reinstall + `.fitlog` restore — the same documented story as §9.2. UI copy must clearly distinguish the app lock from at-rest encryption (plan §12.2).
- Optional `FLAG_SECURE` while locked (blurs recents preview of sensitive data; plan §12.6). Biometrics are access control, not encryption — never presented as a data-recovery mechanism.

### 10.1 Task 8 implementation specification (current status inspected 2026-12-10; nothing is implemented yet)

**Actual current state:** app lock exists ONLY as a placeholder Settings row (`FutureRow("App lock & biometrics", …)` in `SettingsScreen.kt`); there is no `appLockEnabled` preference, no BiometricPrompt code, and `androidx.biometric` is **not yet in `gradle/libs.versions.toml`** (the approved 1.4.0 selection is documented in §2.2 but was never added — adding it is a Task 8 deliverable; 1.4.0 re-verified as the latest stable on Google Maven, metadata `lastUpdated` 2026-12-02, checked 2026-12-10).

Task 8 implements exactly the D5-approved policy:

- **Enabling**: the Settings toggle runs an availability check FIRST (`BiometricManager.canAuthenticate(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)` plus `KeyguardManager.isDeviceSecure()` — API 23+). If neither a supported biometric nor a device credential exists, the option is **disabled with an explanation** and app access is never blocked (D5). Enabling requires one successful authentication at toggle time.
- **Lock behavior**: when `appLockEnabled` (new DataStore key `app_lock_enabled`, default false), cold start shows an opaque lock screen over the app shell until authenticated; resuming from background **beyond a 30-second threshold** re-locks (engineering default — adjustable later; short flips like IME/permission dialogs never re-lock). While locked, `FLAG_SECURE` is set (cleared when unlocked).
- **Authentication**: `BiometricPrompt` (`androidx.biometric:1.4.0`) with `BIOMETRIC_STRONG or DEVICE_CREDENTIAL` allowed authenticators, `setNegativeButton` absent (no cancel-and-enter). User cancellation or failure keeps the app locked — never an error state, never a bypass. If biometrics become unavailable between checks (enrollment removed/disabled), the flow automatically falls back to `KeyguardManager.confirmDeviceCredential` (device PIN/pattern/password) — the lock never depends on biometrics alone (availability re-checked at every prompt, per D5).
- **Enrollment changes**: nothing in app lock depends on a specific enrollment; a removed enrollment simply routes the next prompt to the device credential. The database wrap key is untouched (§9.1 — `setInvalidatedByBiometricEnrollment` was never set).
- **No permanent lock-out**: app lock gates UI only — it never gates the SQLCipher key, the backup passphrase flow, or any cryptographic operation (D5). Worst case (all auth methods removed / credential forgotten): data remains on device; recovery is platform credential reset or reinstall + `.fitlog` restore (§9.2 story). UI copy distinguishes app lock from at-rest encryption (plan §12.2).
- **Unsupported hardware / API behavior**: minSdk 24 means every supported device has the `androidx.biometric` framework-fallback path; devices with no biometric hardware and no screen lock get the disabled-option explanation instead of a prompt that can never succeed.
- **Scope boundary**: app lock is UI gating only. It is not database encryption (§9) and not backup encryption (§11); `appLockEnabled` is device-bound state and is **excluded from backup payloads** (§11.2.3) so a restore can never lock a user out on a device whose authentication setup differs.

---

## 11. Portable `.fitlog` backup format — specification (container v1; payload schema v1 → v2 proposed)

> SUPERSEDED by BACKUP.md (simplified Task 8, 2026-12-10). Retained for history only; not authorized.

Design goals (plan §11.2): device-independent (passphrase-only), cross-platform implementable **without** reading our source, versioned, authenticated, validated before use.

### 11.1 Container layout (all integers little-endian)

> **Task 8 planning-pass correction (2026-12-10; documentation-only — see §19 and open item D-T8-3).**
> The earlier version of this table listed the ciphertext at offset 40 and described a "40-byte
> header". That was an arithmetic error: the field sizes above sum to **42 bytes**
> (6+1+1+1+16+1+3+1+12 = 42), so a 12-byte nonce starting at offset 30 ends at offset 42.
> **No `.fitlog` file has ever been written by any LiftLog build (the format was never
> implemented before Task 8), so this correction has zero compatibility impact** — it is the
> definitive layout. The D4-approved field list, algorithm ids, KDF parameters, and AAD concept
> are unchanged; only the derived header LENGTH is corrected here. Requires owner ratification
> together with the D-T7-5 review (open item **D-T8-3**).

```
Offset  Size  Field
0       6     Magic: ASCII "LFTLOG" (bytes 4C 46 54 4C 4F 47)
6       1     formatVersion   = 0x01   (CONTAINER format version — distinct from the JSON
                                       payload schema version; see §11.2)
7       1     kdfId           = 0x01  (Argon2id)
8       1     cipherId        = 0x01  (AES-256-GCM)
9       16    salt            (cryptographically random per backup, SecureRandom)
25      1     argon2Iterations = 0x03   (t)
26      3     argon2MemoryKiB  = 0x010000 little-endian (65536 KiB = 64 MiB) (m)
29      1     argon2Parallelism = 0x01  (p)
30      12    nonce           (96-bit, cryptographically random per backup, SecureRandom)
42      ...   ciphertext ‖ GCM tag (tag = last 16 bytes of the ciphertext region;
                       JCE convention: Cipher.doFinal output = ciphertext‖tag)
```

- The **42-byte header (offsets 0..41) is the GCM AAD** — header tampering fails authentication. AAD = exactly `file[0..42)`; the GCM input is `ciphertext‖tag = file[42..)`.
- **KDF**: `Argon2id(passphrase=UTF-8 bytes, salt, t=3, m=64 MiB, p=1) → 32-byte key`. Parameters are explicit in the header so a future upgrade (e.g., m=128 MiB) is a new `kdfId`/parameter row, not a silent change; readers accept every documented (kdfId, params) combination and reject unknown ones.
- **Cipher**: AES-256-GCM, 12-byte nonce, 128-bit tag, via platform `javax.crypto` (API 19+ ✅; `AES/GCM/NoPadding` — the same transformation the Keystore wrap key already uses, §9.1). Fresh salt+nonce per backup from `SecureRandom`. No custom crypto anywhere.
- **Payload**: UTF-8 JSON (kotlinx-serialization), schema `liftlog-backup-v1` (§11.2). JSON — not binary — so an independent desktop importer can be written from this document alone (plan requirement).
- **KDF invocation (implementation note, Task 8):** `Argon2BytesGenerator` (Bouncy Castle `bcprov-jdk15to18:1.87` — see §2.2/§11.6 for the artifact-verified facts) with `Argon2Parameters.Builder(ARGON2_id)` → `withVersion(ARGON2_VERSION_13)`, `withIterations(3)`, `withMemoryAsKB(65536)`, `withParallelism(1)`, `withSalt(salt)` → 32-byte output. The KDF input is the passphrase's **UTF-8 bytes obtained in application code** (`passphrase.toByteArray(UTF_8)`) and fed via `generateBytes(byte[], byte[])` — NOT the char[] overload — so the documented "UTF-8 exactly as typed" rule is implemented identically by any independent importer.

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

(The v1 sketch above shows second-precision timestamps for readability; the definitive encoding
for BOTH payload versions is ISO-8601 UTC **with milliseconds** — `yyyy-MM-dd'T'HH:mm:ss.SSS'Z'`
— because stored timestamps are epoch-ms; see §11.2.3.)

- **PROPOSED revision — `liftlog-backup-v2` (NOT implemented; Task 8; **PROPOSED — AWAITING PRODUCT OWNER APPROVAL, D-T7-5**; corrected 2026-12-10 during the Task 8 planning pass — see the v1-upgrade correction below).** Timed-exercise support (plan §24A / §20) adds fields to the payload: `exercises` gains `measurementMode` + `loadMode` + `defaultDurationMinSeconds`/`defaultDurationMaxSeconds`; `routineExercises` gains `defaultDurationMinSeconds`/`defaultDurationMaxSeconds`; `sets` gains `actualDurationSeconds` + `targetDurationMinSeconds`/`targetDurationMaxSeconds`; `sessionExercises` gains the three **frozen configuration snapshots** `measurementMode` + `loadMode` + `weightConvention`; plus the `MeasurementMode` and `LoadMode` enum values. `exerciseType` stays in the payload as the deprecated legacy classification it is. Container header, KDF/cipher ids and parameters, AAD convention, and ceilings are **unchanged** (D4 untouched).

#### 11.2.1 Versioning — container version vs payload schema version (two distinct layers)

The format has **two independent version numbers**; they must never be conflated:

| Layer | Version field | Where it lives | Current value | Changes when… |
|---|---|---|---|---|
| Container | `formatVersion` byte | Header byte offset 6 | `0x01` | Magic/field layout, algorithm ids, KDF parameter semantics, or AAD construction change — i.e. anything that affects decryption. A container-version change is a D4-class decision requiring fresh owner approval. |
| Payload schema | `formatVersion` integer **inside the JSON** (`"formatVersion": 1` or `2`) | Required top-level property of the decrypted JSON document — **JSON object member order is not significant**; readers must find and validate the property regardless of its position and must never rely on it being the first field | `1` (v1 design) → **`2`** (proposed) | Only the JSON record shapes change (added/optional fields, new enum values). Decryption is unaffected. |

The payload's `formatVersion` key keeps the name documented for v1 (continuity with the documented v1 shape). Since **no LiftLog build ever wrote a `.fitlog` file**, no real-world v1 payload exists; the key name is an unambiguous convention, not a compatibility constraint. An independent importer reads the container byte at offset 6 to decrypt, then the JSON `formatVersion` to interpret the records.

**Reader/writer matrix (proposed policy — part of D-T7-5):**

| Container | Payload | Reader behavior |
|---|---|---|
| `0x01` | `1` | ✅ Supported. In-memory upgrade to the v2 object model per §11.2.2; the original file is never rewritten. |
| `0x01` | `2` | ✅ Supported (the normal case after Task 8 ships). |
| `0x01` | any other | ❌ Rejected before any database write: "This backup was made by a newer version of LiftLog" (payload schema newer than supported). |
| any other container version | — | ❌ Rejected immediately, before the KDF runs: "Unsupported backup format version." |
| unknown `kdfId`/`cipherId`, or KDF params above the §11.6 ceilings | — | ❌ Rejected before key derivation (validation order in §11.4). |

Writer: emits container `0x01` + payload `2` (after D-T7-5 approval). A future **v3 payload** would be a new payload `formatVersion` value with documented upgrade rules; readers keep accepting the documented union; the container byte changes only if container/crypto semantics change (new owner approval). **v1 JSON export and v1 encrypted backup use the same payload schema** — one schema serves both; at Task 8 both emit v2.

#### 11.2.2 v1 → v2 in-memory upgrade rules (CORRECTED 2026-12-10 — the TIMED case)

The earlier proposal text (and plan §24A.8's handoff) said a v1 payload reads with
`measurementMode = REPS` for every exercise. **That contradicts the shipped Task 7 migration**:
`LiftLogDatabase.MIGRATION_1_2` backfills `measurement_mode = 'DURATION'` where
`exercise_type = 'TIMED'` (and `ExerciseType.legacyMeasurementMode`/`legacyLoadMode` in
`domain/model/ExerciseEnums.kt` are the authoritative mapping). A v1 backup may contain TIMED
catalog exercises (Plank, Side Plank, Treadmill, Stationary Bike, Rowing Machine, Jump Rope).
**Corrected rule — apply the exact §24A.3/MIGRATION_1_2 mapping per exercise, never a blanket
REPS:**

| Legacy `exerciseType` in the v1 payload | `measurementMode` | `loadMode` | `weightConvention` | set `actualDurationSeconds` | set target durations |
|---|---|---|---|---|---|
| `WEIGHTED` | `REPS` | `EXTERNAL_WEIGHT` | preserved from the payload (`PER_ITEM`/`COMBINED_TOTAL`) | `null` | `null` |
| `BODYWEIGHT_PLUS_LOAD` | `REPS` | `BODYWEIGHT_PLUS_LOAD` | preserved from the payload | `null` | `null` |
| `BODYWEIGHT_ONLY` | `REPS` | `BODYWEIGHT_ONLY` | `NONE` (v1-validated) | `null` | `null` |
| `REP_ONLY` | `REPS` | `NO_EXTERNAL_LOAD` | `NONE` (v1-validated) | `null` | `null` |
| `TIMED` | **`DURATION`** | `NO_EXTERNAL_LOAD` | `NONE` (v1-validated) | **`null` — never invented** | `null` |

- A v1 `TIMED` exercise imports with a `DURATION` configuration snapshot but **NULL actual and target duration fields** — exactly consistent with `MIGRATION_1_2`: v1 could not log durations, so no historical duration measurement may be synthesized. Any duration value present in a "v1" payload is rejected as invalid (the v1 schema has no duration fields; their presence is a malformed-file signal).
- **Session-exercise snapshots** for v1 payloads are derived per row from the corresponding **upgraded exercise inside the same file** (the exact analogue of migration backfills 3–5): `measurementMode`/`loadMode`/`weightConvention` = the upgraded exercise's values. This is the exact truth for v1-era records (the v1 app had a single configuration path), and a restore never derives snapshots from the *installed* exercise library.
- An **unknown `exerciseType`** value in a v1 payload is **rejected**, mirroring the migration's deliberate no-`ELSE` fail-loud behavior — the importer never guesses a configuration.
- The upgrade only fills ABSENT fields with null and derives configuration — it never rewrites or discards a stored value. **However, "preserve every stored v1 value" is NOT unconditionally compatible with v2 validation**: the Task 8 corrective pass (2026-12-10) traced what the pre-Task-7 application could actually persist and found legacy value combinations that survive the configuration mapping but violate the v2 snapshot-keyed rules. The authoritative compatibility analysis, the per-type table, and the required import behavior for anomalous values are in **§11.2.2.1** — read it before implementing any v1 reader.

#### 11.2.2.1 Legacy anomaly compatibility analysis — v1 payloads AND live v2 round-trip (CORRECTED 2026-12-10 — Task 8 design-correction pass; EXTENDED 2026-12-10 follow-up)

The v1 upgrade's configuration mapping (§11.2.2) mirrors `MIGRATION_1_2`, but mapping alone does not prove every stored v1 set satisfies v2 invariants: the pre-Task-7 validation boundary (`Validation.requireSetEntry` at commit `5a0956c`, inspected 2026-12-10) checked only **numeric validity** (weight ≥ 0 or null, reps ≥ 0 or null, target rep range all-or-nothing with min ≤ max, rir 0…10, set number ≥ 1) — it had **no** channel-exclusivity, no load-permission, and no exercise-linkage rules. The Task 8 correction pass therefore traced the actual pre-Task-7 code (exercise editor, active-workout UI, repository boundary, DAO paths, routine defaults, copy/prefill flows, and the `SchemaMigrationTest` v1 fixture) to establish what a v1 payload can legitimately contain.

**What the v1 application could actually persist, by legacy `exerciseType`:**

| Legacy type | v1 exercise-level guarantee | Set fields reachable through the NORMAL v1 UI flows | Set fields the v1 repository boundary technically allowed (no UI path) |
|---|---|---|---|
| `WEIGHTED` | convention `PER_ITEM`/`COMBINED_TOTAL` (validated) | `weightKg` (≥ 0), `actualReps`, target rep range, rir, warm-up/completion — all v2-valid | (nothing beyond the left column that is invalid) |
| `BODYWEIGHT_PLUS_LOAD` | convention `PER_ITEM`/`COMBINED_TOTAL` (validated) | `weightKg` (added load), `actualReps`, target rep range, rir — all v2-valid | (as above) |
| `BODYWEIGHT_ONLY` | convention `NONE` (validated) | `actualReps`, target rep range, rir; `weightKg` stays null (the v1 set row hides the weight field for non-loaded types — `ExerciseType.allowsWeightInput()`) | `weightKg` ≥ 0 (repository validation never linked a set's weight to its exercise) |
| `REP_ONLY` | convention `NONE` (validated) | `actualReps`, target rep range, rir; `weightKg` stays null (same UI gate) | `weightKg` ≥ 0 |
| `TIMED` | convention `NONE` (validated); TIMED not selectable for custom exercises (built-in rows frozen) | completion/warm-up flags only — the v1 set row showed no weight AND no reps input for TIMED (KI-9: "mark the set complete"); **plus `targetRepMin`/`targetRepMax`** whenever the set came from a routine slot with rep defaults (the v1 slot-defaults sheet offered rep min/max for ANY slot, and `startWorkoutFromRoutine` copies resolved target ranges into every pre-created set regardless of type) — **anomalous class L1** | `actualReps` ≥ 0, `weightKg` ≥ 0 (repository only; no shipped UI path) |

**Two normal-flow anomaly classes survive the upgrade but FAIL v2 snapshot validation:**

- **L1 — rep targets under a `DURATION` snapshot of a frozen built-in TIMED exercise (PROVENANCE-SCOPED by the 2026-12-10 final design-correction pass).** A v1 TIMED set carrying `targetRepMin`/`targetRepMax` (routine-default provenance, above) upgrades to a `DURATION` session-exercise snapshot, and v2's `requireSetEntryForSnapshot` rejects repetition values on a `DURATION` set. The traced legitimate migration provenance is NARROW: the legacy exercise was `TIMED`; TIMED was not selectable for custom exercises and the built-in catalog is frozen, so every legitimate L1 record references one of the frozen built-in TIMED catalog identities (§11.2.4 / `SeedExercises.kt`); the v1 routine slot-defaults UI offered rep ranges on ANY slot and `startWorkoutFromRoutine` copied them into every pre-created set regardless of type; and `MIGRATION_1_2` backfilled the TIMED exercise's session snapshot to DURATION **without clearing those target values**. **This exact row shape already exists in live v2 databases today**: the shipped, owner-accepted Task 7 migration produces these rows. The import allowlist for L1 therefore requires the full provenance conditions defined under Option A below — NOT the blanket "rep targets under any DURATION snapshot" allowance an earlier draft of this section carried, which would also accept rep-target anomalies on unrelated DURATION exercises (e.g. custom DURATION exercises) that have no such migration provenance.
- **L2 — external weight under a non-weight load snapshot.** The v1 custom-exercise editor allowed full type reclassification (any of `WEIGHTED`/`BODYWEIGHT_PLUS_LOAD`/`BODYWEIGHT_ONLY`/`REP_ONLY`; TIMED not selectable, built-ins frozen). Weight-logged sets recorded while an exercise was `WEIGHTED`/`BODYWEIGHT_PLUS_LOAD` remain stored when the user later reclassifies it to a non-loaded type. The upgrade derives the snapshot from the exercise's (post-reclassification) type, so the retained `weightKg` lands under a `BODYWEIGHT_ONLY`/`NO_EXTERNAL_LOAD` snapshot — which v2 validation rejects. Again, `MIGRATION_1_2` produces the identical row shape in live databases.
- From the payload alone, an L2 record is **indistinguishable** from a category-3/4 anomaly (a third-party v1-shaped writer stashing `weightKg` on a `REP_ONLY` set) — both are "weight under a non-weight snapshot". L1's `actualReps` counterpart IS distinguishable: normal v1 flows never produced `actualReps` on a TIMED set, so a duration-snapshot set with `actualReps` has no legitimate v1 provenance.

**Everything else v1 could store is v2-valid**: exercise-level pairings were validated (so every upgraded `(loadMode, weightConvention)` pair satisfies the v2 pair rule), and all numeric/ordering rules were enforced by v1 validation, so weight/reps/target/rir ranges, durations (absent in v1 — any duration field in a "v1" payload is a malformed-file signal, §11.2.2), and enum names are safe. The `SchemaMigrationTest` all-five-types fixture is consistent with this analysis (completion-only TIMED set; no weights on non-loaded sets).

**V2 round-trip analysis (added by the 2026-12-10 design-correction follow-up — this closes a contradiction in the earlier pass):** the earlier version of this section allowed L1/L2 for **v1-upgraded payloads only** and declared **v2 payloads strict**. That is self-contradictory, because the Task 8 writer serializes the **live schema-v2 database** (§11.3) and that database can already contain exactly the anomalous values:

- **What anomalous values can exist in a live schema-v2 database after the shipped migration:** exactly the two enumerated shapes. `MIGRATION_1_2` backfills the session-exercise snapshots from the (post-mapping / post-reclassification) exercise rows but **never clears a stored set value** — so (L1) TIMED session exercises keep their `target_rep_min`/`target_rep_max` under the new `DURATION` snapshot, and (L2) sets of custom exercises reclassified to a non-loaded type keep their `weight_kg` under the new `BODYWEIGHT_ONLY`/`NO_EXTERNAL_LOAD` snapshot. The current repository validation boundary (`requireSetEntryForSnapshot`) prevents NEW writes of these shapes, but no code path ever rewrites or clears the existing migrated rows — they persist in live databases indefinitely. (v1 repository-boundary junk — e.g. `weightKg` on a `REP_ONLY` set with no UI path — collapses into the same L2 class after the snapshot derivation; no THIRD anomaly class exists, because every other v1-storable value satisfied v1 numeric/ordering/enum validation, which v2 also enforces.)
- **What the v2 writer serializes:** every row verbatim. The Task 8 design specifies **NO transformation or filtering** anywhere in the writer pipeline (§11.3) — the writer must not assume one exists, because none is specified. The v2 writer can therefore legitimately emit L1 and L2 records from an ordinary migrated database.
- **Consequence:** a strict-v2 reader would reject a backup that the same application's own writer produced from its own database. "v2 payloads are strict" cannot be claimed while the writer can legitimately emit values the reader rejects.

**Resolution strategies evaluated (2026-12-10 follow-up — the v2 round-trip is now part of every option):**

- **Option A — narrow compatibility allowance for BOTH payload versions (RECOMMENDED; L1 PROVENANCE-SCOPED 2026-12-10 final pass).** Permit the **exact enumerated L1/L2 shapes** in both v1-upgraded AND v2 payloads — and nothing else: **(a) L1 (provenance-scoped):** `targetRepMin`/`targetRepMax` present on a set whose governing session-exercise snapshot has `measurementMode = DURATION` **AND all provenance conditions hold**: the snapshot's `loadMode = NO_EXTERNAL_LOAD` and `weightConvention = NONE` (the exact triple `MIGRATION_1_2` backfilled for TIMED rows), the referenced exercise record — resolvable in-file by FK closure — has `isCustom = false`, legacy `exerciseType = TIMED`, and `exerciseId` equal to one of the **frozen built-in TIMED catalog UUIDs** (the six fixed identities in `SeedExercises.kt`: Plank, Side Plank, Treadmill, Stationary Bike, Rowing Machine, Jump Rope), and the rep targets themselves obey the original numeric validation (both-or-neither, ≥ 0, min ≤ max); `actualReps` stays REJECTED under the DURATION snapshot and nothing else on the set is implicitly allowed. **(b) L2:** `weightKg` present (≥ 0) on a `BODYWEIGHT_ONLY`/`NO_EXTERNAL_LOAD`-snapshot set. Values are preserved **verbatim** on import and on export (byte-for-byte round-trip, §11.4.4 regression scenarios); their counts are disclosed in the pre-import summary for both payload versions; **every other violation rejects the file** (numeric, range, ordering, duplicate-ID, enum, timestamp, FK-closure, and all other snapshot rules — including `actualReps` under a `DURATION` snapshot, which has NO legitimate provenance in either version, and rep targets under a DURATION snapshot whose exercise fails ANY L1 provenance condition). The v2 allowance is **necessary, not a blanket relaxation**: the current app's own v2 database and writer can contain and emit exactly these values (the shipped, owner-accepted `MIGRATION_1_2` produces them), so the reader must accept what its own writer may produce. Mirroring migration semantics keeps an imported database behaviorally identical to a live migrated one.

  **Exact allowlist conditions and their limits (added by the 2026-12-10 final design-correction pass):** every L1 condition is checkable in BOTH payload versions with no schema dependency — FK closure guarantees the exercise record is present in the file, `isCustom`/`exerciseType`/`exerciseId` are payload fields, and in v1-upgraded payloads the exercise row is upgraded with the same §11.2.2 mapping. The strongest provenance the actual schema and payload can express is therefore exactly the structural fingerprint above; it is what the L1 allowlist requires. **The residual, unavoidable indistinguishability (stated honestly):** these are structural conditions, not historical proof — a third-party writer that emits a set referencing one of the six frozen UUIDs with `isCustom = false`, `exerciseType = TIMED`, and rep targets produces a record structurally identical to a genuine migrated L1 row, and the importer accepts it. That is the **broadest unavoidable L1 allowance**; what the scoping removes is the wider blanket error — rep targets on ANY unrelated DURATION exercise (custom DURATION exercises, non-TIMED exercises, hand-edited or third-party shapes) are now rejected. **For L2 the same structural ambiguity is total:** no migration marker exists in the schema or the payload, so the importer cannot prove that ANY L2 record was genuinely produced by the old application. Option A therefore permits **any structurally valid L2 record matching the allowlisted shape — including an external/third-party record whose historical provenance cannot be verified**. The user disclosure must describe these records as **legacy-compatible anomalies whose origin cannot be distinguished by the current schema** — it must never claim every L1/L2 record is definitely a migrated historical value. Option C's schema/payload provenance marker would remove this ambiguity; it remains an ALTERNATIVE for owner consideration, not an implementation introduced by this pass.
- **Option B — explicit normalization (user-authorized clearing).** The importer requires a **user-visible preview and explicit confirmation before clearing or changing any stored value** (e.g. nulling L1 rep targets or L2 weights); the original backup file is never modified, and the data loss is made explicit and reversible-by-re-import. Less desirable under LiftLog's data-integrity principle: it contradicts the D-T7-1 "existing stored set values are never rewritten" rule that governs the migration, it makes restoring one's OWN history a lossy, confirmation-heavy operation, it forces the user to re-approve a destructive transformation on every import, and it complicates the merge model (conflict outcomes would no longer be identity-preserving). It remains the right choice only if the owner requires zero anomalous rows in every imported database.
- **Option C — versioned provenance marker / schema change (investigated; NOT introduced here).** Add a persistent per-row anomaly marker (e.g. a `legacy_anomaly` boolean stamped by `MIGRATION_1_2`) so validation can distinguish migrated legacy records from invalid newly created ones and allow only flagged rows. Costs: a new schema migration (v2 → v3) plus `MigrationTestHelper` fixtures; a payload `formatVersion` 2 → 3 change (a fresh D4-class owner approval); a compatibility window in which readers must accept both marked and unmarked payloads; changes across validation, export columns, and every schema-consumer test; and the marker itself becomes mutable stored data with its own drift risk. The benefit is only that the allowance becomes self-describing — the anomaly set is already exactly enumerable without it. Disproportionate for a cosmetic validation mismatch on rows that analytics already handle correctly; **no schema change is introduced by this documentation-only pass**. Recorded for completeness only.

**Import behavior by combination (decision-ready rules for Task 8 — now covering BOTH payload versions):**

| Set content (v1-upgraded or native v2 payload) | Behavior |
|---|---|
| Any v2-valid record (the overwhelming majority) | import verbatim |
| `targetRepMin`/`targetRepMax` present under a `DURATION` snapshot **AND every L1 provenance condition holds** (DURATION/`NO_EXTERNAL_LOAD`/`NONE` snapshot triple; referenced exercise `isCustom = false`, legacy `exerciseType = TIMED`, frozen built-in TIMED catalog UUID; valid all-or-nothing rep range) | import verbatim; counted and disclosed in the pre-import summary (BOTH payload versions) |
| `targetRepMin`/`targetRepMax` under a `DURATION` snapshot whose exercise FAILS any L1 provenance condition (custom DURATION exercise, non-TIMED exercise) or an invalid/partial rep-target range | ❌ REJECT file — no legitimate provenance exists for rep targets on unrelated DURATION exercises |
| `weightKg` present under a `BODYWEIGHT_ONLY`/`NO_EXTERNAL_LOAD` snapshot (L2) | import verbatim; counted and disclosed (BOTH payload versions). **Limitation (2026-12-10 final pass):** with no migration marker in the schema or payload, ANY structurally valid L2 record is accepted — including external/third-party records whose historical provenance cannot be verified; in a v1 payload an L2 record is also indistinguishable from repository-boundary junk |
| `actualReps` present under a `DURATION` snapshot | ❌ REJECT file — no legitimate provenance in EITHER version (normal v1 flows never produced `actualReps` on a TIMED set, and the v2 boundary never writes it); diagnostic names the record |
| any duration field present in a v1 payload | ❌ REJECT file — malformed (the v1 schema has no duration fields) |
| any other v2-rule violation (ranges, ordering, FK closure, duplicates, enums, lengths, timestamps) | ❌ REJECT file — v1 validation guaranteed these for v1 payloads; for v2 payloads these were enforced at write time; a violation means a corrupt, hand-edited, or non-LiftLog-shaped file |

**Known compatibility limitation (must be stated to the owner with D-T7-5 — D-T7-5 must explicitly acknowledge it):** with Option A, BOTH imported-from-v1 databases AND databases restored from v2 backups can contain rows the v2 edit boundary treats as invalid — exactly like today's live migrated databases, which is precisely the equivalence that makes the round-trip work. **The allowance is shape-based, not provenance-based:** the L1 allowlist is narrowed to the exact structural fingerprint of the traced TIMED migration provenance (built-in TIMED identity + DURATION/NO_EXTERNAL_LOAD/NONE snapshot + valid rep range), and L2 cannot be narrowed at all — the current schema carries no migration marker, so Option A permits any structurally valid L2 record, including an external/third-party record whose historical origin cannot be verified. The disclosure and the D-T7-5 decision statement must therefore describe these records as legacy-compatible anomalies whose origin cannot be distinguished by the current schema, never as definitely-migrated historical values. No lossless fix exists without a schema change (Option C — the provenance-marker alternative, not introduced here) or a lossy transformation (Option B). If the owner prefers zero anomalous rows in imported databases, Option B must be chosen instead — an explicit sub-decision inside D-T7-5, not something the importer decides silently.

#### 11.2.3 v2 payload — full field specification (authoritative for Task 8 implementation)

All fields below mirror the **current Room entities (schema version 2)** exactly. Timestamps are
**ISO-8601 UTC strings with MILLISECONDS** (`yyyy-MM-dd'T'HH:mm:ss.SSS'Z'`) — millisecond precision
is required because `measured_at`/`started_at` are epoch-ms and the app preserves time-of-day at
millisecond precision (the earlier "ISO-8601" wording without precision would silently truncate).
All enums are exact TEXT names (never ordinals). Weights are canonical **kilograms** as JSON
numbers at full `Double` precision (display units never touch the payload). Every `id` is a UUID
string (lowercase canonical form). **Required** fields must be present with a valid value; absent
optional fields deserialize to null. Unknown fields are rejected (strict decoding) so a v3-shaped
file can never masquerade as v2. **JSON object member ordering is NOT significant**: every field
(including `formatVersion`) is identified by name, readers must locate and validate properties
regardless of position, and no reader or writer may rely on member order (§11.2.1). The §11.2.2.1 legacy-anomaly allowance applies to **BOTH payload
versions**: exactly the two enumerated shapes (L1 — rep targets under a `DURATION` snapshot of a
frozen built-in TIMED exercise, with the full §11.2.2.1 provenance conditions; L2 — weight under a
`BODYWEIGHT_ONLY`/`NO_EXTERNAL_LOAD` snapshot, accepted with the §11.2.2.1 external-provenance
limitation) are accepted verbatim with disclosure
in v1-upgraded AND v2 documents, because the v2 writer serializes live migrated databases that can
contain them (§11.2.2.1 v2 round-trip analysis). Every OTHER rule below rejects a v2 document the
same way it rejects a v1 one — there is no blanket v2 relaxation.

Top level: `{ "formatVersion": 2, "app": { "name", "versionName", "versionCode" }, "createdAt": <ISO-8601>, "data": { … } }` — `app`/`createdAt` are informational metadata only (never validated against the local app; a backup from a newer app version is readable).

**`data.exercises[]`** (FK root; referenced by routines, routine exercises, sessions, session exercises):

| Field | Type | Req | Null behavior / limits |
|---|---|---|---|
| `exerciseId` | UUID string | ✅ | primary key |
| `name` | string | ✅ | non-blank; ≤ 200 chars |
| `category` | enum `ExerciseCategory` | ✅ | TEXT name (§5.2 list) |
| `equipment` | string? | ➖ | null allowed; ≤ 100 chars |
| `exerciseType` | enum `ExerciseType` | ✅ | legacy classification, preserved verbatim, never authoritative |
| `measurementMode` | enum `MeasurementMode` | ✅ (v2) | `REPS`/`DURATION`/`REPS_AND_DURATION` |
| `loadMode` | enum `LoadMode` | ✅ (v2) | `EXTERNAL_WEIGHT`/`BODYWEIGHT_PLUS_LOAD`/`BODYWEIGHT_ONLY`/`NO_EXTERNAL_LOAD` |
| `weightConvention` | enum `WeightConvention` | ✅ | pair rule vs `loadMode` (§24A.3) |
| `defaultRepMin` / `defaultRepMax` | int? | ➖ | both-or-neither, ≥ 0, min ≤ max |
| `defaultDurationMinSeconds` / `defaultDurationMaxSeconds` | int? | ➖ (v2) | both-or-neither, 1…86 400 s band |
| `isCustom` | bool | ✅ | built-in (`false`) vs custom (`true`) |
| `isArchived` | bool | ✅ | archived state travels with the record |
| `createdAt` / `updatedAt` | ISO-8601 ms | ✅ | preserved exactly |

**`data.routines[]`**: `routineId` ✅, `name` ✅ (non-blank ≤ 200), `description` ➖ (≤ 2000), `createdAt`/`updatedAt` ✅.

**`data.routineExercises[]`**: `routineExerciseId` ✅, `routineId` ✅ (FK), `exerciseId` ✅ (FK), `exerciseOrder` ✅ (≥ 1), `targetSets` ✅ (≥ 1), `defaultRepMin/Max` ➖ (both-or-neither), `defaultDurationMinSeconds/MaxSeconds` ➖ (v2; 1…86 400 s band, both-or-neither), `defaultRestSeconds` ➖ (≥ 0).

**`data.sessions[]`**: `sessionId` ✅, `routineId` ➖ (provenance only, NO FK — may reference a routine absent from the file), `routineNameSnapshot` ➖ (frozen name; preserved verbatim), `sessionName` ✅ (non-blank ≤ 200), `startedAt` ✅ (positive), `completedAt` ➖ (≥ `startedAt` when present), `notes` ➖ (≤ 65 536 chars), `createdAt`/`updatedAt` ✅.

**`data.sessionExercises[]`**: `sessionExerciseId` ✅, `sessionId` ✅ (FK), `exerciseId` ✅ (FK), `exerciseOrder` ✅ (≥ 1), `notes` ➖, **`measurementMode` ✅, `loadMode` ✅, `weightConvention` ✅** (v2 — the three IMMUTABLE configuration snapshots; required fields in v2; a restore inserts them verbatim and NEVER re-derives them from the installed exercise library or current defaults).

**`data.sets[]`**: `setId` ✅, `sessionExerciseId` ✅ (FK), `setNumber` ✅ (≥ 1), `weightKg` ➖ (≥ 0 or null; external-weight permission per the session-exercise `loadMode` snapshot), `actualReps` ➖ (≥ 0 or null), `targetRepMin/Max` ➖ (both-or-neither, ≥ 0, min ≤ max), `actualDurationSeconds` ➖ (v2; null or 1…86 400 s), `targetDurationMinSeconds/MaxSeconds` ➖ (v2; both-or-neither, same band), `isWarmup` ✅, `isCompleted` ✅, `rir` ➖ (0…10), `createdAt`/`updatedAt` ✅. Snapshot-keyed channel rules (§24A.5) are re-validated on import: a `REPS`-snapshot session exercise never carries duration values and vice versa; a `BODYWEIGHT_ONLY`/`NO_EXTERNAL_LOAD` snapshot never carries a weight.

**`data.bodyweightMeasurements[]`**: `measurementId` ✅, `measuredAt` ✅ (positive; time-of-day preserved at ms precision), `weightKg` ✅ (positive, finite), `notes` ➖, `createdAt`/`updatedAt` ✅.

**`data.preferences`**: `{ "weightUnit", "appearance", "visualStyle" }` — the three portable DataStore preferences (TEXT enum names; unknown values are rejected, not defaulted — an imported file must be self-consistent). **Deliberately excluded**: `appLockEnabled` and any biometric state (device-bound security state — restoring it on a device without the required authentication would lock the user out; D5 anti-lock-out rule), all Keystore/wrapped-key material (device-bound by construction), and any transient UI state.

- Timestamps: ISO-8601 UTC strings with milliseconds in JSON (human-auditable); converted to epoch-ms on import via the same `java.util.Calendar` conventions as bodyweight input (§7.7 finding 6).
- Enum values: exact TEXT names from §5.2 + §24A.2 (`MeasurementMode`, `LoadMode`) — no ordinals.
- Nothing device-bound is included (no keys, no Keystore material) — by construction the file restores anywhere.

#### 11.2.4 Built-in exercise handling on restore

Built-ins travel in the payload like any exercise (FK closure requires them), identified by their
**frozen fixed UUIDs** (`SeedExercises.kt`). Restore rules:

- **New built-in ID** (absent locally): insert verbatim — including the backup's `isArchived` and any user rename. A backup from an OLDER app version stays fully importable when the installed catalog is newer.
- **Same built-in ID, identical content**: no-op.
- **Same built-in ID, differing content**: a conflict entry (full-restore: backup wins by definition; merge: default keep-existing, user may choose incoming). The importer NEVER auto-merges field-level differences for built-ins: catalog-owned fields (`category`, `exerciseType`, `loadMode`, `measurementMode`, `weightConvention`) of the **installed** row are authoritative for the installed catalog (D-T7-4 frozen rule); user-editable fields (`name`, `isArchived`) follow the user's conflict choice.
- **Custom exercise referencing an existing built-in ID**: impossible — custom exercises always get fresh UUIDs at creation; an incoming "custom" row whose ID matches a local built-in is a conflict, resolved like any same-ID conflict (the ID identity wins; content choice is the user's).
- **After a full restore from an older backup**: the next `ensureCatalogSeeded()` (existing idempotent `INSERT OR IGNORE` path) may add catalog rows the backup never saw; it never overwrites restored rows. Restore does not delete anything seeding owns.
- **A custom exercise whose ID equals a future built-in ID**: cannot occur by construction (built-in UUIDs are frozen and were all issued before any custom UUID).

### 11.3 Writer flow (Task 8 design — finalized 2026-12-10 planning pass)

`BackupRepository.createFitlog(uri, passphrase)` runs as a staged pipeline; the user-chosen SAF
document is written **once**, last, only after everything that can fail has succeeded:

1. **Snapshot (database)**: capture all seven Room tables through **ONE consistent SQLite read
   transaction** — but read them **incrementally**, not as materialized in-memory lists. Each
   table is paged with keyset pagination (ordered by primary key, ~5 000 rows per chunk); every
   chunk is serialized into the stage file immediately after it is read, so peak heap is
   **O(one chunk)**, never O(dataset). (Correction 2026-12-10: the earlier wording claimed
   "`Json.encodeToStream` keeps peak memory proportional to one record" — streaming the ENCODER
   alone does not help if the DAO first materializes whole tables as lists; the database reads
   themselves must be streaming/chunked, which is what actually bounds memory. Streaming encoder
   and streaming reads are two distinct requirements.)
   **Actual consistency semantics (corrected AGAIN 2026-12-10 follow-up — the write-mutex claim
   was wrong):** SQLite guarantees the reader sees one consistent snapshot for the whole read
   transaction (MVCC-style snapshot under WAL, lock-held snapshot under the rollback journal) —
   **that single read transaction is the entire consistency guarantee, and it is sufficient**:
   all seven tables are captured inside ONE read-transaction scope, so they reflect one database
   point-in-time regardless of any concurrent writer. Whether a concurrent writer *queues*
   behind the reader depends on journal mode and the busy timeout — the design makes no such
   assumption. The earlier wording claimed the backup writer takes "the app's own workout
   **write mutex**" so no in-app write can interleave with the capture — **inspected against the
   actual codebase 2026-12-10, that claim is false**: the only mutex in the app is
   `ActiveWorkoutViewModel.writeMutex`, a private `kotlinx.coroutines.sync.Mutex` inside ONE UI
   ViewModel that serializes that screen's debounced field commits and steppers (§7.3). No
   repository (`SessionRepository`, `RoutineRepository`, `ExerciseRepository`,
   `BodyweightRepository`), no other ViewModel, and no DAO write path takes it — exercise-library
   edits, routine edits, bodyweight writes, catalog seeding, and session writes from any other
   screen are NOT serialized by it, and a ViewModel-scoped mutex could not serialize an
   application-wide export anyway. The writer must therefore make NO claim that any mutex
   excludes exercise/routine/bodyweight/other writes, must not hold that mutex, and must not hold
   it for the duration of a potentially lengthy export. A writer committing mid-export simply
   yields a backup that is internally consistent as of the read transaction's start — acceptable
   backup semantics with no app-wide write-exclusion claim.
2. **Preferences (separate store — NOT transactionally atomic)**: the three portable DataStore
   preferences (`weightUnit`, `appearance`, `visualStyle`) are read **separately** from the
   database transaction — Room and DataStore share no transaction mechanism, and the earlier
   "all records + three preferences in ONE transaction" wording was wrong. **Documented
   guarantee:** database records are point-in-time consistent; the preferences snapshot is
   captured adjacent to it but is NOT atomic with it. A torn combination (e.g. a unit change
   landing between the two reads) is harmless — the three are independent trivial UI settings
   with no cross-references; no cross-store locking or versioning mechanism is warranted
   (disproportionate for the risk).
3. **Serialize**: stream the v2 payload JSON into an app-private temporary stage file
   (`cacheDir/liftlog_backup_stage.json`) via `Json.encodeToStream`, fed chunk-by-chunk from the
   paged reads above. Memory per phase: **O(chunk + one record's encoder buffer)** — a multi-year
   history never needs to fit in the heap, neither as one string nor as one object graph.
   Before staging, check free space in `cacheDir` (`StatFs`); insufficient or unavailable storage
   fails the backup with the typed "storage unavailable / not enough space" error before anything
   is written.
4. **Encrypt**: generate fresh 16-byte salt + 12-byte nonce (`SecureRandom`), derive the key
   (Argon2id per §11.1/§11.6 — the only expensive step; runs on `Dispatchers.Default`, the UI
   shows an indeterminate progress state and supports cancellation between phases), stream the
   plaintext stage through AES-256-GCM into the header+ciphertext stage file
   (`cacheDir/liftlog_backup_stage.enc`). Memory: **O(fixed cipher buffer)** per phase. No
   plaintext ever leaves app-private storage; both stage files are deleted when the operation
   ends, success or failure.
5. **Write once**: copy header+ciphertext to the SAF `OutputStream` from `ACTION_CREATE_DOCUMENT`
   (mime `application/octet-stream`, suggested filename
   `liftlog-backup-yyyyMMdd-HHMMSS.fitlog`, timestamp from the device's local clock for human
   recognition — the payload's `createdAt` stays UTC). No broad storage permission; no persistent
   URI permission (the stream is closed immediately).
6. **Verify before reporting success**: re-open the written document read-only, re-run the full
   §11.4 validation pipeline against it (size, header, KDF ceiling checks, decrypt+authenticate
   with the same passphrase, parse, record validation) and only then report "Backup created".
   A backup that cannot be verified is reported as failed.
7. **Partial-file handling**: if the copy or verification fails mid-write, the SAF document may
   exist partially. Best effort: `ContentResolver.delete(uri)` (providers that support
   `DocumentsContract.deleteDocument` remove it); otherwise the error message states plainly that
   the file may be incomplete and can be deleted by the user. A partially written file can never
   be imported (verification rejects it) — a failed backup is inert, not dangerous.

Cancellation: user cancel between phases aborts cleanly (stage files deleted, nothing written or
the written document deleted/reported); cancel during KDF derivation aborts before any write.

**Stage-file cleanup AND concurrency policy (corrected 2026-12-10 follow-up — fixed filenames are
NOT concurrency-safe, and `finally` is not a crash-safe guarantee):** decomposition into stage
files means a process kill mid-operation can leave an orphan plaintext or ciphertext stage behind
— a `finally` block does NOT run after process termination. The fixed stage names
(`cacheDir/liftlog_backup_stage.json` / `.enc` for backups; `liftlog_import_stage*` for imports —
the §11.4 step-1 encrypted staging file `liftlog_import_stage.enc`, the decrypted payload, the
§11.4.3 index files `liftlog_import_stage_i1.idx` /
`liftlog_import_stage_i2.idx` and their sort-run/merge files, the §11.4.3 decision log
`liftlog_import_stage_plan.log`, conflict list, batch-choice log, and baseline plan file) would
also let a SECOND operation sweep or
overwrite files belonging to an ACTIVE operation. The design serializes the whole backup/restore
subsystem with one **application-wide backup/restore operation mutex** (a single
`AppContainer`-scoped `kotlinx.coroutines.sync.Mutex`):

- **Every backup, import, restore, and verify-by-re-read operation acquires the mutex BEFORE the
  stale-stage sweep and before any staging.** The sweep runs only while holding the mutex, so any
  file matching the stage patterns at sweep time is by definition an orphan — the sweep can never
  delete active work, and no boot-time machinery is needed.
- **Concurrent requests fail fast:** a second operation finding the mutex held is refused
  immediately with the typed error "Another backup or restore operation is in progress" — it
  never queues, sweeps, or stages behind the running operation (a queued second passphrase dialog
  would surprise the user, and a second sweep is exactly the hazard being removed).
- **Cancellation and normal failure:** the mutex is released in a `finally` on every exit path,
  after that operation's own stage files are deleted (or the partially written SAF document is
  reported per step 7).
- **Process death:** the mutex is process-scoped and dies with the process — no lock file and no
  stale-lock recovery are needed; orphaned stage files are removed by the next operation's sweep.
- **CSV/JSON exports** stream straight to SAF with no stage files and do not take the mutex
  (each file uses its own consistent read transaction, §12).

Stage files are always in app-private storage (never world-readable, excluded from backup rules, §13) and the OS may clear `cacheDir` under storage pressure regardless. Concurrency tests are required in the Task 8 matrix (plan §25.6): a second concurrent backup/import request fails with the typed error while the first is active, its sweep never touches the first operation's stage files, and after a simulated process kill the next operation sweeps the orphans before staging.

### 11.4 Reader / validation / restore (import safety, plan §11.3, §12.5)

Strict pipeline; **any** failure ⇒ live data untouched (the database is never opened for writing
before step 8), one specific user-readable error:

1. **Byte limit — enforced by counting, not by a reported size** (corrected 2026-12-10;
   **staging sequence REVISED 2026-12-10 final design-correction pass — `P` cannot be known
   before the container has been read, so the P-based space check was moved to the point where
   it is actually computable**): SAF
   providers do not reliably report file size (`ContentResolver` `SIZE` is commonly `-1` for
   remote/document providers), so the reader **counts actual bytes as it reads the stream and
   aborts the moment the cumulative count exceeds the limit** — it never trusts a declared or
   queried size. Initial import ceiling: **64 MiB** (reassessed down from 200 MB). Rationale:
   realistic multi-year backups are **< 25 MB** (≈ 150 bytes/set × ~100k sets ≈ 15 MB of JSON),
   so 64 MiB is already ≈ 2.5× the realistic worst case (≈ 430k sets). **The ceiling is
   PROVISIONAL**: the §11.4.3 design bounds the reader's heap (disk-backed index and decision
   log — no unrestricted number of in-memory index objects), but NO claim is made that the
   64 MiB KDF derivation plus the reader already fit comfortably in the API 24 minimum-profile
   heap. **Both the ceiling and the bounded-heap claim are settled only by the Task 8 measured
   gate**: an instrumentation test imports a near-limit synthetic backup on the API 24 emulator
   and records actual peak heap before any increase — or any "fits comfortably" statement — is
   documented. A file over the limit
   is rejected with "Backup file is too large to import" before anything else is processed.

   **Staging sequence — how `P` becomes knowable before any P-based check runs (REVISED
   2026-12-10 final design-correction pass; supersedes the unexecutable "pre-staging check
   before any stage file" wording).** The container header carries NO plaintext-length field
   (§11.2.1), SAF-reported sizes are untrusted (above), and the plaintext length is only
   structurally determined once the WHOLE container has been read — so `P` (the decrypted
   payload size) is NOT measurable before the entire source has been consumed, and the earlier
   requirement — "before creating any stage file, verify free space against
   `6.2 × P + 16 MiB`" — described a check that could never run at that point: no stage file
   exists yet and `P` is unknown. The chosen approach is the **revised staging sequence**: the
   SAF source is read exactly ONCE into a private encrypted stage file, `P` is derived from the
   exact staged container length, and the P-based floor then gates every later temp file:

   a. **Encrypted staging pass (single SAF read).** After the §11.3 mutex is acquired and the
      stale-stage sweep has run, open the SAF URI once and stream it into the private encrypted
      stage file (`cacheDir/liftlog_import_stage.enc` — added to the §11.3 fixed stage-name
      list, so it is covered by the same mutex/sweep), counting actual bytes and aborting the
      moment the count exceeds the byte-counted ceiling: the plaintext ceiling is 64 MiB
      (PROVISIONAL, unchanged), so the staged container count is checked against
      **64 MiB + 42 B header + 16 B tag**. Incremental space checks during this pass: if
      `StatFs` cannot be read, fail with the typed "storage unavailable" error **before any
      file is created**; before every append batch (≤ 1 MiB), require free ≥
      `2 × batch size + 16 MiB`; if short, delete the partial stage file and fail with the
      typed "insufficient storage" error. **The URI is never reopened** — a provider that
      cannot be reliably re-read is never asked to be.
   b. **Exact `P` from the exact staged length.** At end of stream require the staged container
      length ≥ `42 + 16` (header + GCM tag — the minimum valid container) and compute
      `P = C − 42 − 16`, where `C` is the byte-counted container size from (a). This is exact,
      not an estimate: with no length field in the header, every byte after byte 42 except the
      final 16 tag bytes is ciphertext covering plaintext, and `C` is the count of ACTUALLY
      READ bytes — never a reported or queried size. Reported sizes are not used anywhere in
      this sequence. If the source ends mid-stream, fails, or exceeds the ceiling, the operation
      fails with the typed error, all stage files are deleted, and no later step runs.
   c. **P-based pre-staging floor — before the decrypted stage file and every later temp
      file.** Require `cacheDir` free ≥ `6.2 × P + 16 MiB + C`: the full eventual staging peak
      (§11.4.3 "Temp-storage sizing") plus the encrypted stage file `C` (still on disk during
      the decrypt pass; deleted immediately after GCM `doFinal` succeeds). **This explicitly
      revises the earlier "no stage file exists before the P-based check" claim:** the
      encrypted stage file necessarily exists before `P` is measurable, so the P-based floor
      instead governs every file created AFTER `P` becomes known — the decrypted stage file,
      the indexes, the decision/conflict/choice logs, and the baseline. A storage failure at
      any point up to Pass D remains fail-safe by construction: the live database is never
      opened for writing before step 8.
      **Alternatives considered and rejected:** (1) **Count-only first pass** — stream the URI
      once counting bytes without creating stage files, then reopen it for the decrypt pass:
      rejected because SAF providers cannot be trusted to support a reliable second read
      (remote/document providers may re-authorize, serve changed content, or fail outright on
      reopen), a reopen doubles the transfer cost of remote documents, and any second read
      would additionally require full cross-pass consistency verification; the single-read
      staging pass eliminates the entire reopen/TOCTOU class at the cost of one private temp
      file. (2) **Maximum-ceiling precheck** — require `6.2 × 64 MiB + 16 MiB` ≈ 414 MiB free
      before staging on every import: rejected because it imposes the worst-case requirement on
      every import, including realistic < 25 MB backups, and would refuse small otherwise-valid
      imports on a nearly-full device whose free space comfortably fits the actual working set.
   The local-state baseline size `B` is NOT known — and NOT
   bounded by `P` — until Pass C has read local state, so the static floor is extended by
   dynamic free-space checks during Pass C staging and a known-`B` recheck before Pass D (full
   scheme and per-phase peaks: §11.4.3 "Temp-storage sizing"). **Every check in this sequence —
   the encrypted-staging batch checks, the P-based floor, and the known-`B` recheck — is a
   TEMPORARY STAGING-FILE storage check: it bounds the app-private temp files only. It is NOT a
   guarantee of the total free space needed for the entire import, and it says nothing about
   Pass D transaction-time storage (SQLCipher/SQLite journal/WAL growth and database-page
   changes) — that is a separate concern with its own failure path (§11.4.3
   "Transaction-time storage — separate failure path").**
2. **Magic + container version**: magic must match; container `formatVersion` must be `0x01`
   (§11.2.1 matrix — unknown/newer versions rejected here, before any crypto).
3. **Algorithm ids + KDF ceilings**: `kdfId`/`cipherId` must be known; `argon2MemoryKiB ≤
   262144`, `iterations ≤ 10`, `parallelism ≤ 4` (§11.6) — all validated **before** the expensive
   derivation, so a malicious file cannot force memory/CPU consumption.
4. **Derive key** (Argon2id, header salt/params), then **decrypt + authenticate streamed from
   the staged encrypted file into the private decrypted stage file** with the same byte-counting
   limit applied to the DECRYPTED stream (a
   small encrypted file must not be able to expand past the ceiling while decrypting). GCM tag
   verification also covers the header AAD; authentication completes at `doFinal`, so a wrong
   passphrase or any tampering is fully detected before anything is parsed or applied — GCM
   authentication and all existing rejection behavior are unchanged by the step-1 staging
   revision.
   **Second-pass consistency (step-1 sequence requirement):** the decrypt pass must consume
   exactly `C` ciphertext bytes from the staged encrypted file and produce exactly `P` plaintext
   bytes — the same counts the step-1 space checks planned against; any deviation is a typed
   internal failure with full stage cleanup (the counts derive from the same staged bytes, so a
   mismatch can only indicate an implementation defect or external corruption of an app-private
   file — both must fail closed). The encrypted stage file is deleted immediately after
   `doFinal` succeeds. Because the source was read exactly once (step 1), there is no second
   SAF read that could observe changed content; a source that fails mid-staging never reaches
   this step.
   Streaming decryption is distinct from streaming parsing: this phase only moves authenticated
   bytes to the stage file (memory O(fixed cipher buffer)); no JSON is interpreted here.
   Before step 4 the stale-stage sweep (§11.3) has already run, and the complete container is
   already staged in app-private storage by step 1 — steps 2–3 read the header from the staged
   encrypted file, so all container/KDF validations still run before any key derivation.
5. **Parse + validate the complete payload — multi-pass streaming with a DISK-BACKED cross-record
   index** (corrected 2026-12-10 follow-up: the earlier "retain only lightweight per-type ID
   sets in memory" AND the "complete import plan in memory" wording were mutually contradictory
   and both unbounded — the full approach is specified in **§11.4.3**): strict
   streaming decoding (§11.2.1 rules — payload `formatVersion` must be 1 or 2, found at any
   member position); **no full object graph is materialized, and no per-record index or import
   plan lives in heap**. Records are validated by re-streaming the authenticated stage file from
   disk; every cross-record fact is resolved through a compact disk-backed index file (§11.4.3
   pass A/B), so heap stays **O(fixed buffers + one record + O(1) streaming state per parent
   group + O(entity-type) counters)** independent of record count — no parent group is ever
   materialized in heap (§11.4.3). Validation mirrors `data/repo/Validation.kt` plus
   import-only rules: UUID shape, enum membership (exact names), numeric ranges, `loadMode ↔
   weightConvention` pair rule, snapshot-keyed channel rules (**the scoped §11.2.2.1
   legacy-anomaly allowance — the enumerated L1 shape requires the frozen built-in TIMED
   provenance conditions of §11.2.2.1; L2 carries the §11.2.2.1 external-provenance limitation;
   both shapes preserved verbatim and counted
   for disclosure — applies to BOTH payload versions; every other snapshot violation rejects the
   file in both**), string/notes
   length caps, timestamp sanity (positive `started_at`/`measured_at`, `completed_at ≥
   started_at`, no `started_at` more than 24 h in the future — clock-skew tolerance), ordering
   (session-exercise order and set numbers are 1…n per session exercise), duplicate-ID detection
   within the file (every entity type), full FK closure (every `sessionExerciseId`/`sessionId`/
   `exerciseId`/`routineId`/`routineExerciseId` resolves inside the file; `workout_sessions.
   routineId` is provenance-only and exempt — it may legitimately dangle), and the
   **single-active-workout file invariant** (§11.4.2: at most one session with `completedAt =
   null` in the payload — the file is untrusted and must not be assumed to obey app invariants).
   **Staging of the complete validated import — on DISK, not in heap** (§11.4.3): the pipeline
   produces the COMPLETE import plan (every insert/update decision for merge mode, or the full
   replacement set for full restore) as a disk-backed decision-log file; step 8 is the only
   phase that touches the live DB, and it streams that decision log in one transaction.
6. **Pre-restore summary** shown to user: backup date, app version, session count (completed /
   in-progress), set count, exercise count (built-in / custom / archived), routine count,
   bodyweight count; **the §11.2.2.1 legacy-anomaly disclosure whenever L1/L2 records are
   present — in v1-upgraded AND v2 payloads** (count of L1/L2 records preserved verbatim; the
   disclosure describes them as legacy-compatible anomalies whose historical origin cannot be
   verified by the current schema — never as definitely-migrated data, §11.2.2.1);
   for merges, the conflict report (§11.4.2).
7. **Explicit user confirmation** (full restore names the destructive replacement; merge lists
   resolutions applied).
8. **Apply in ONE DB transaction** (§11.4.1 / §11.4.2 / §11.4.3 Pass D); the transaction first
   re-verifies the Pass C local-baseline (full-digest row fingerprints, per-group child lists,
   and the explicit expected-absent preconditions for planned inserts) and re-validates the merged
   graph BEFORE the first write — a stale plan aborts with zero writes and the typed message "Your workout
   data changed while reviewing this import. Please review the import again." (§11.4.2 local-state
   baseline); commit only if everything succeeded;
   any failure rolls back and the previous dataset is unchanged (SQLite journal guarantees an
   interrupted/killed transaction rolls back completely on next open — a process kill mid-restore
   can never leave a half-applied dataset; the restore is simply re-run).
   **Transaction-time storage failures are covered by this same rollback guarantee — NOT by the
   staging-space checks (§11.4.3 "Transaction-time storage — separate failure path"):** if a
   database write or a journal/WAL operation fails mid-transaction from insufficient storage
   (`SQLITE_FULL` / disk-I/O error), the transaction aborts and rolls back — the pre-existing
   live dataset ends up unchanged even though writes may already have been attempted inside the
   transaction, the failure surfaces as a typed insufficient-storage error, and this operation's
   stage files are cleaned up per the §11.3 policy (required regression test: §11.4.4
   scenario 22). No staging check bounds or reserves this storage, and none claims to.

Wrong-passphrase behavior: GCM authentication failure surfaces as ONE generic message ("This
backup could not be opened with this passphrase, or the file is corrupted") — no oracle that
distinguishes wrong-passphrase from tampering. Tampered header/ciphertext truncation fail at the
same authentication boundary. All crypto exceptions are caught and re-thrown as typed, non-
technical errors; exception details are never shown to the user or logged (§15).

#### 11.4.1 Full restore

- Confirmation dialog states the destruction explicitly (names current record counts; "cannot be
  undone").
- Delete order inside the single transaction (FK-safe): `workout_sessions` (CASCADE removes
  `session_exercises` and their `set_entries`), `workout_routines` (CASCADE removes
  `routine_exercises`), then `exercises` (RESTRICT is then satisfied — all dependents are gone),
  then `bodyweight_measurements`. Insert order: exercises → routines → routine_exercises →
  sessions → session_exercises → sets → bodyweight; inserts go through the existing DAOs
  (no raw SQL is ever constructed from imported content).
- Session-exercise snapshots are inserted **verbatim** — never derived from the installed library.
- In-progress sessions: the backup file is UNTRUSTED — it is validated like any other content
  (§11.4 step 5: at most one session with `completedAt = null` in the payload; more than one
  rejects the file), never assumed to obey the app's single-active-workout invariant. A payload
  that passes this check imports its unfinished session as-is and the app's existing resume path
  offers it.
- Preferences: full restore applies the backup's three portable preferences (`weightUnit`,
  `appearance`, `visualStyle`) **after the database transaction commits, as a separate step, in
  ONE DataStore `edit { }` update that writes all three keys together**. DataStore's `edit`
  block is atomic WITHIN the store: either all three new values commit, or — if the update fails
  or throws — **all three prior values remain unchanged**. The partial-failure message is
  therefore exact: "Workout data restored, but your device preferences could not be applied; your
  current preferences are unchanged" — pointing the user at Settings. **The distinction is
  explicit: atomic within DataStore, but NOT atomic with the preceding Room transaction** — Room
  and DataStore are separate stores with no shared transaction mechanism, so no cross-store
  atomicity exists or is claimed, and the database restore is NEVER rolled back because of a
  preference failure (the workout history is the non-reproducible part; the three preferences are
  trivially settable). Re-running the restore safely re-applies the preference step (idempotent
  replace).
- `appLockEnabled` is never restored (stays at the device's current value).
- After commit, the reactive flows refresh; the user lands on a consistent dataset with a fresh
  Keystore-wrapped key already independent of the backup (§9 — restore never touches key material).

#### 11.4.2 Merge / import (graph-aware conflict resolution — CORRECTED 2026-12-10)

The earlier design argued per-record UUID resolution is safe because foreign keys remain valid.
**FK validity alone does not prove semantic integrity.** Counterexample: an incoming
`SessionExercise` with the same UUID as an installed row but a different immutable configuration
snapshot (existing `measurementMode = REPS`, incoming `DURATION`); keep-existing on the parent,
insert the incoming duration-governed child sets → the database ends up with sets governed by
the repetition snapshot even though every FK resolves — an invalid, misleading historical
session. The merge model is therefore **graph-aware**:

| Relationship | Conflict resolution unit |
|---|---|
| `WorkoutRoutine` + its `RoutineExercise` children | **grouped** (routine → slots) |
| `WorkoutSession` + its `SessionExercise` children + their `SetEntry` children | **grouped** (session subtree) |
| `SessionExercise` (within a retained/replaced session) | **grouped with its sets**; the three configuration snapshots are preserved exactly |
| `SetEntry` (within the selected parent group) | per record, but the RESULTING collection is validated against the parent group's snapshot |
| `Exercise` records referenced by routine/session rows | per record, per §11.2.4 (built-in vs custom rules; installed catalog-owned fields are never silently overwritten) |
| `BodyweightMeasurement` | per record (independent records) |

**Per-record base cases (unchanged):** same UUID + identical content (all fields including
timestamps) → no-op, reported as "identical"; same UUID + differing content → **conflict**,
default **keep existing**, user may choose use-incoming or skip, per record or batch; new UUID
→ insert (parents validated present in-file, so FKs always resolve); missing parent in file →
invalid file, rejected at validation (§11.4 step 5), never reaches merge.

**Group rules — a parent resolution must never leave dependent records inconsistent:**

1. **Snapshots are immutable history.** When a session-exercise row is retained or imported, its
   `measurementMode`/`loadMode`/`weightConvention` are preserved **exactly**; the importer NEVER
   silently re-derives snapshots from the current exercise library or from the conflicting copy.
2. **Keep-existing parent** ⇒ every resulting child set (retained existing sets PLUS any incoming
   sets adopted under that parent) is validated against the RETAINED row's exact snapshot, and
   the merged child collection must satisfy ordering (sets 1…n per session exercise; session-
   exercise order 1…n per session).
3. **Replace parent (use-incoming)** ⇒ the COMPLETE resulting child collection is validated
   against the INCOMING snapshot.
4. **Set-level conflicts inside a selected parent group** are resolved per record (identical /
   same-ID-differing / new / skip), but the merged collection must still satisfy rule 2/3's
   snapshot + ordering validation. A resolution set that would leave the group invalid is not
   silently applied: the incoming child sets for that group are skipped and reported (the parent
   and its existing sets are untouched).
5. **Skipping a session skips its whole subtree** — its session exercises and all their sets — as
   one coherent unit; a skipped session exercise skips exactly its sets. No dependent is ever
   left orphaned or half-imported.
6. **Routines behave equivalently:** keep-existing routine ⇒ incoming `RoutineExercise` rows are
   adopted only if the merged slot collection keeps order 1…n and every slot's exercise FK
   resolves; otherwise the incoming slots are skipped and reported. Use-incoming routine ⇒ the
   incoming slot collection is validated whole. A kept-existing routine never receives slots that
   would break its ordering invariant.
7. **The complete final merged graph is revalidated** — every §11.4 step-5 rule is checked
   against the RESOLVED dataset (retained local rows + adopted incoming rows), not just the
   incoming records — before any write. An invalid merged result is impossible to apply.
8. **One transaction for all applied merge changes** (§11.4 step 8); an invalid or aborted result
   leaves the live dataset unchanged.
9. **Reporting without double counting:** every incoming record ends in exactly one of inserted /
   identical / kept-existing / replaced / skipped, reported per entity type; dependent records
   (slots, session exercises, sets) are counted once each within their parent's outcome — a
   skipped session's sets are reported as skipped dependents, never also as "new" inserts.
10. **UX grouping:** the conflict report is presented grouped by entity type with counts and batch
    modes (keep-all-existing / use-all-incoming / abort); a non-technical user is never forced
    through per-record dialogs. Abort mode: a single unresolved conflict fails the whole merge
    transactionally. Preferences: merge default keep-existing device preferences (three trivial
    UI settings; the summary states which preferences the backup carried); `appLockEnabled` is
    never restored (D5).

**Single-active-workout invariant (the imported file is untrusted):**

- **Payload check:** the file must contain at most ONE session with `completedAt = null` (§11.4
  step 5); more than one unfinished session rejects the file — the app invariant is validated,
  not assumed merely because normal application code allows one unfinished session.
- **Local already has an unfinished session + incoming unfinished session:** presented as a
  conflict whose only meaningful resolutions are keep-existing or skip — importing a second
  active session is never offered; skip drops the incoming session's whole subtree (rule 5).
- **Merged-result check:** after conflict resolution, the merged dataset must contain at most one
  unfinished session (retained local + adopted incoming combined) — validated in the full
  revalidation (rule 7) before any write.
- **Full restore** replaces everything, so the payload-level check is the only active-workout
  gate needed there (§11.4.1).

Nothing is silently discarded: every incoming record ends in exactly one reported outcome, and
the pre-apply conflict report shows all of them before the user confirms the resolution set.

**Local-state baseline and stale-plan detection (added 2026-12-10 final design-correction pass —
merge correctness in a live app).** Pass C resolves conflicts against the local database, but the
user may then review the conflict/outcome summary for an arbitrary time with the app still open:
an active workout, a routine edit, an exercise edit, or a bodyweight entry can change local state
after the plan was calculated, invalidating a previously valid merged graph or the conflict
summary itself. The design therefore uses **optimistic concurrency — never a lock held across the
user's confirmation dialog**:

1. **Pass C resolves every conflict against ONE internally consistent local snapshot** — all
   local reads that determine the plan (conflict detection, retained local children per affected
   parent group, local rows referenced by incoming decisions, the local unfinished-session count,
   and the exercise rows an L1/L2 classification depends on) run inside ONE Room read transaction.
2. **The disk-backed plan records an expected-local-state baseline** (§11.4.3) in three parts:
   **(a)** a **full 32-byte SHA-256 digest** per relevant local row over the row's COMPLETE
   canonical serialization (every column — not merely `updatedAt` or selected business fields);
   the earlier 8-byte truncated fingerprint is REPLACED for correctness: the baseline exists to
   prove the confirmed conflict report and decisions apply to exactly the reviewed data, and a
   truncated digest reintroduces an undetected-change probability (a 64-bit fingerprint reaches
   a 50 % collision chance after only ≈ 2^32 comparisons — the birthday bound) that is NOT
   equivalent to full
   SHA-256 collision resistance — the extra 24 bytes per row is accepted and reflected in the
   revised storage formula (§11.4.3 "Temp-storage sizing"). **(b)** the ordered local-child UUID
   list per affected parent group. **(c)** **expected-absent preconditions**: an explicit key for
   EVERY incoming primary key whose Pass C decision relies on local absence — every incoming
   record planned for INSERTION (exercises, routines, routine exercises, sessions, session
   exercises, sets, bodyweight measurements, plus any other relied-upon absence). An incoming
   record planned as an insert has NO local row to fingerprint, and global table row counts do
   NOT cover it: a concurrent local insert and delete on the same table cancel out and leave the
   count unchanged. `updatedAt` timestamps alone are still NOT relied on — in-place upserts and
   delete-then-reinsert paths can leave values unchanged — so detection is content-based and
   independent of writer behavior.
3. **After explicit user confirmation, Pass D starts its ONE Room write transaction.**
4. **Before the first mutation, inside that same transaction**, Pass D verifies, in order:
   (i) global counters; (ii) existing-row digests — a baseline row that no longer exists is a
   change; (iii) per-group child-lists; then **(iv) the expected-absent preconditions** — stream
   them from disk, query the CURRENT database for each relevant primary key, and require that
   every expected-absent ID is still absent. All streamed — heap O(one row + one cursor). If any
   expected-absent ID is now present, the transaction aborts BEFORE any write; the stale state is
   detected before the first mutation, never discovered halfway through the apply transaction.
5. **It re-validates the final merged graph** (rule 7 above) **against the CURRENT local state
   plus the confirmed incoming decisions** — in the same transaction.
6. **If anything relevant changed, the transaction aborts before any write** (it rolls back —
   nothing was written), live data is untouched, and the typed message "Your workout data changed
   while reviewing this import. Please review the import again." is returned; the user starts a
   fresh review (new Pass C) from the current state.
7. **The final check and all writes share the same Room transaction**, so no intervening write
   can invalidate the validation after it passes (SQLite admits a single writer per transaction).
   The app never holds a write lock across the confirmation dialog — it stays fully usable during
   review; staleness is DETECTED at apply time, not prevented during review.

#### 11.4.3 Bounded import plan — multi-pass replay with disk-backed index and decision log (added 2026-12-10 follow-up; strict bounds, exact index layouts, and stale-plan detection added 2026-12-10 final pass; temp-storage bound recalculated with the local-baseline term `B` and expected-absent preconditions added 2026-12-10 technical-correction pass; staging sequence resequenced around P-determination and staging-vs-transaction storage separated added 2026-12-10 final design-correction pass)

The earlier design contradicted itself: §11.4 step 5 claimed the reader "retains only lightweight
validation structures" with O(unique IDs + index entries + one record) memory, AND required a
"complete import plan — every insert/update decision or the full replacement set — in memory"
before the database is opened for writing. Both statements fail the bounded-memory goal: an
in-memory ID set grows with the record count (a 64 MiB input ceiling does NOT by itself prove an
unrestricted number of index objects fits in an API 24 heap), and a complete in-memory plan is
proportional to the entire backup. The corrected design retains in heap only **fixed parse/cipher buffers, one record at a time,
O(1) streaming state per parent group, and O(entity-type) counters** — a parent group is never
materialized in heap (the 2026-12-10 follow-up wording "one parent group at a time" was NOT a
strict bound: a single session exercise can carry an arbitrarily large number of sets); every
size-proportional structure lives in app-private `cacheDir` temporary storage.

**Chosen approach — multi-pass replay of the already-authenticated stage file with a disk-backed
index and decision log.** Alternatives considered and rejected: (1) a single-pass fully
in-memory index — rejected for the heap-growth reason above; (2) re-reading the SAF input per
pass — rejected: the authenticated plaintext is already on disk, so re-streaming the stage file
avoids any re-decrypt and any second byte-counting pass; (3) retaining a complete in-memory plan
object — rejected: that is precisely the contradiction being removed.

The decrypted stage file (§11.4 step 4) is re-streamed from disk by each pass. The step-1
encrypted stage file (§11.4 step 1) exists only during the decrypt pass (`C` ≤ `P + 58 B`
beside the growing decrypted stage — at most `2·P + 58 B`, far below every phase peak below)
and is deleted before Pass A. Heap vs temporary storage per phase:

| Phase | Heap retained | Temporary storage (private `cacheDir`) |
|---|---|---|
| A — validate + build indexes | O(fixed parse buffer + one record + running counters) + the fixed 4 MiB external-sort merge budget | append-only unsorted **primary index I1** and **grouping index I2**, then sorted run files + merge output during each external sort (§11.4.3 "Index format") |
| B — cross-record validation | O(fixed buffer + one record + counters) | index files only (binary-search lookups + contiguous-run scans) |
| C — merge resolution + decision log | O(fixed buffer + one record + O(1) per-group streaming state machine + one local row) | **decision log**, **conflict list**, **batch-choice log**, and the **plan/baseline fingerprint file**; local reads inside ONE Room read transaction |
| D — apply (ONE transaction) | O(fixed buffer + one record + streaming comparison cursors) | plan/baseline file + final decision log streamed; writes only through the existing DAOs |

- **Pass A** stream-parses every record, runs all record-LOCAL validations (shape, enums,
  numerics, ranges, length caps, timestamps, the enumerated §11.2.2.1 anomaly classification and
  its disclosure count), appends the record's entries to the unsorted I1 and I2 index files, and
  maintains only O(1) running counters — including the record counts for the pre-restore summary
  and the unfinished-session count (the single-active-workout file invariant is just
  "unfinished count ≤ 1"). Each index is then sorted by the bounded external merge sort defined
  under "Index format" below.
- **Pass B** resolves every cross-record fact through the sorted indexes: duplicate IDs (adjacent
  equal `(typeTag, uuid)` entries in I1), FK closure (parent presence by I1 binary search — the
  payload's record ORDER is never trusted, so a child may legitimately reference a parent defined
  later in the stream), per-parent ordering (the parent's I2 run is streamed: `orderOrdinal` must
  start at 1 and increase by exactly 1 per entry), and snapshot membership / channel rules (the
  governing parent snapshot is resolved by ONE random-access seek to the parent's stage-file
  offset — three enum fields parsed, O(one record) heap). Any failure rejects the file before
  anything else happens.
- **Pass C** performs graph-aware conflict resolution (§11.4.2). **All local reads happen inside
  ONE Room read transaction** — one internally consistent local snapshot for the entire plan
  (local rows are fetched one-at-a-time by primary key, never as materialized lists). **Parent
  groups are processed as streaming state machines over disk-backed runs, never materialized:**
  a session subtree is walked as nested runs — session exercises streamed from the I2 run
  `(sessionExercise, sessionId)`, each session exercise's sets streamed from its I2 run
  `(set, sessionExerciseId)` — and the merged child collection for a keep-existing parent is
  validated as a **streaming merge of two sorted child streams** (local rows in ordinal order +
  the incoming I2 run) against the exact governing snapshot, enforcing §11.4.2 rules 2–4
  (snapshot channels, 1…n ordering continuity, whole-group coherence) with O(1) heap per group:
  a session exercise with 100 000 sets costs the same heap as one with three. Grouped
  session/subtree conflict semantics (§11.4.2) are preserved exactly — the state machine simply
  cannot hold the group. Routine slot groups stream identically from I2.
  **Conflict/outcome lists live on disk, not in heap:** every incoming record's outcome
  (insert / identical / keep-existing / replace / skip / conflict) is appended to the
  **decision log**; conflicts are also appended to a compact **conflict-list file**. The
  complete pre-confirmation summary is built from O(entity-type) counters plus PAGED reads of
  the conflict-list file — the review UI lists conflicts page by page and never retains them in
  heap. **Batch conflict choices are disk records:** batch resolutions (keep-all-existing /
  use-all-incoming / per-group overrides chosen in the review UI) append **choice records**
  (group key or record UUID + chosen outcome) to a separate **batch-choice log**. On explicit
  confirmation, a **finalization step** streams the decision log once, applies the choice
  overrides, and writes the immutable **final decision log** in FK-safe application order
  (typeTag order — parents before children) — then the base decision log, conflict list, and
  choice log are deleted. Pass D consumes only the final log.
  **The plan file also records the expected-local-state baseline** used by Pass D's stale-plan
  check (§11.4.2 local-state baseline). Three parts, all written during Pass C with heap
  O(one row + one cursor):
  - **Existing-row digests:** for every local row a decision depends on — conflict candidates,
    rows inside affected parent groups, locally referenced rows, and the exercise rows an L1/L2
    classification relies on — a `(tableTag, uuid, 32-byte digest)` entry (49 bytes), where the
    digest is the FULL SHA-256 (32 bytes) over the row's COMPLETE canonical serialization (every
    column, in schema column order). **The full digest replaces the earlier 8-byte truncation
    for correctness:** the baseline's purpose is to prove the confirmed conflict report and
    decisions apply against exactly the reviewed data; an undetected local change would apply
    them against different data, and a truncated digest reintroduces a (small but real)
    collision probability — a 64-bit fingerprint is NOT equivalent to full SHA-256 collision
    resistance. The additional 24 bytes per relevant row is accepted and reflected in the
    revised baseline storage formula ("Temp-storage sizing" below). If a measured storage
    problem ever forces a shorter fingerprint, that is a measured decision with the residual
    collision risk explicitly documented — never the default.
  - **Expected-absent preconditions:** for EVERY incoming primary key whose Pass C decision
    depends on local absence — every incoming record planned for INSERTION — an explicit
    `(tableTag, uuid)` key (17 bytes). At minimum this covers incoming exercises, routines,
    routine exercises, sessions, session exercises, sets, and bodyweight measurements planned
    for insertion, plus any additional local identity or relationship whose absence a decision
    relies on. There is no existing local row to fingerprint for these, and global row counts
    are NOT sufficient: a different local row may be inserted AND another deleted concurrently,
    leaving every count unchanged while the planned-insert UUID has appeared.
  - **Group child-lists + counters:** the ordered local-child UUID list per affected parent
    group, and the global counters (per-table row counts; unfinished-session count) — retained
    as defense-in-depth, no longer the only mechanism guarding insert decisions.
- **Pass D** applies in **ONE Room transaction** after explicit user confirmation, with
  **stale-plan detection before the first mutation** (§11.4.2 local-state baseline rules 3–7).
  Inside the transaction, in this order and ALL before any write, Pass D runs: **(1)** global
  counters via aggregate queries; **(2)** existing-row digest checks — stream the baseline's
  digest entries and fetch each current row by primary key, comparing the full 32-byte SHA-256
  (a baseline row whose current fetch finds nothing is a change — deletion detected); **(3)** the
  ordered per-group child-lists; **(4)** the expected-absent preconditions — stream the
  expected-absent keys from disk, query the CURRENT database for each relevant primary key, and
  require that every expected-absent ID is still absent. All checks are streamed
  (O(one row + one cursor) heap). ANY check failure aborts BEFORE the first mutation with zero
  writes and the typed "data changed while reviewing" message — the stale state is detected
  before the first write, not discovered halfway through the apply transaction via a SQLite
  uniqueness failure at insert time or a count-neutral cancel-out. Only when every check passes
  does Pass D
  stream the final decision log: insert payloads are re-streamed from the stage file by exact
  offset, so historical snapshot values and every other stored value are applied byte-for-byte
  (exact historical preservation). Any failure, cancellation, or process kill leaves the live
  database unchanged — the SQLite journal rolls back the interrupted transaction on next open.
  Index, plan, and decision-log files are deleted on any terminal outcome; the §11.3 sweep
  covers process death.

**Index format and external sort (exact layouts — added 2026-12-10 final design-correction pass).
The earlier "sorted externally by (type, key)" was an implementation placeholder that could not
serve every lookup; two fixed-size disk-backed index files are specified instead. All integers
little-endian; entries never span records:**

- **I1 — identity index** (32 bytes/record): `typeTag` (1 byte — 0 `exercise`, 1 `routine`,
  2 `routineExercise`, 3 `session`, 4 `sessionExercise`, 5 `set`, 6 `bodyweight`; the tag order
  IS the FK-safe application order used by the final decision log), `uuid` (16 raw bytes),
  `parentKey` (16 bytes; all-zero for FK roots — `session.routineId` is provenance-only and is
  never a grouping parent), `stageOffset` (8 bytes — absolute byte offset of the record's JSON
  object in the authenticated stage file). **Sort key: `(typeTag, uuid)`.**
- **I2 — grouping index** (48 bytes/record): `typeTag` (1), `parentKey` (16), `orderOrdinal`
  (4 bytes — `setNumber` for sets; `exerciseOrder` for session exercises and routine exercises;
  0 for unordered types), `uuid` (16), `stageOffset` (8; 3 bytes padding to the 48-byte
  entry). **Sort key: `(typeTag, parentKey, orderOrdinal, uuid)`.**

**Operation → structure mapping (each operation has exactly one efficient lookup path):**

1. **Duplicate detection by `(entityType, UUID)`** — adjacent equal `(typeTag, uuid)` in **I1**.
2. **FK lookup by referenced entity type and UUID** — I1 binary search on `(typeTag, uuid)`;
   presence = found.
3. **Grouping children by parent ID** — the contiguous run of equal `(typeTag, parentKey)` in
   **I2**; the parent's own record is fetched through I1 (its `stageOffset`) when its content is
   needed.
4. **Validating child order by `setNumber` / `exerciseOrder`** — stream the parent's I2 run:
   ordinals must start at 1 and increase by exactly 1 per entry (equal ordinals — visible thanks
   to the `uuid` tie-break — are a duplicate-ordinal violation). A 1…n permutation is accepted
   only as strictly consecutive values; no child set is retained in heap.
5. **Resolving parent snapshots for snapshot-keyed validation** — snapshots are record content,
   not index fields: ONE random-access seek to the parent's `stageOffset`, parsing that single
   record's three snapshot enums (O(one record) per parent group).
6. **Replaying incoming records by exact stage-file offset** — final decision-log entries carry
   the record's `stageOffset`; Pass D seeks to each offset and re-streams that one record
   verbatim.

**External sort with bounded heap:** Pass A appends entries unsorted to both index files. Each
index is sorted by a fixed-memory external merge sort: the file is read in fixed 4 MiB batches,
each batch sorted in memory and flushed as a sorted run file (every entry appears exactly once
across the runs — total run size = index size); a k-way merge (k chosen so the per-input buffer
— 4 MiB total ÷ k — and the open-fd count stay bounded; multi-level merge when one merge would
exceed the fd budget) writes the sorted output while the runs still exist. **Peak heap:
O(4 MiB merge buffer + one entry) — constant in record count.** The two indexes are sorted
sequentially so only one merge is live at a time.

- **Temp-storage sizing (RECALCULATED 2026-12-10 technical-correction pass — the FINAL pass's
  `8 × P + 16 MiB` bound is WITHDRAWN as a complete bound: it assumed the local-state baseline
  is bounded by the incoming payload size, which is NOT established. The earlier "≈ 2–3×"
  estimate remains withdrawn for the reasons already recorded.)** Two independent size factors:
  `P` = decrypted payload size (≤ the PROVISIONAL 64 MiB ceiling), `N ≤ P/40` (the conservative
  40-byte per-record serialized lower bound still holds — even the smallest record shape exceeds
  it), and — new — **`B` = the ACTUAL serialized size of the local-state baseline file**: 49
  bytes per relevant existing row (tableTag 1 + uuid 16 + full 32-byte SHA-256), 17 bytes per
  expected-absent key (tableTag 1 + uuid 16), 16 bytes per local child in each affected
  parent group's ordered child list, plus the per-table counters and unfinished-session count.
  **`B` is NOT bounded by `P`.** Pass C captures local rows and ordered child identities for
  affected parent groups; a small incoming backup that conflicts with a very large existing
  local session (e.g. one conflicting session UUID carrying > 100 000 local sets absent from the
  payload) makes the baseline arbitrarily larger than the payload. The incoming file never
  bounds the local data involved in the merge.
  Payload-bound file caps (unchanged): stage `P`; I1 ≤ 0.8·P; I2 ≤ 1.2·P; base decision log ≤
  0.8·P; conflict list ≤ 1.0·P (worst case: EVERY record conflicts); batch-choice log ≤ 0.6·P
  (worst case: per-record choices); final decision log ≤ 0.8·P; each external sort momentarily
  holds its runs + merge output (2× index size; the two indexes sort sequentially so only one
  merge is live at a time).
  **Worst-case simultaneous disk usage, phase by phase (only files that can actually coexist —
  files that cannot coexist are NOT summed):**
  - Pass A external sort (worst index, I2): stage `P` + sorted I1 `0.8·P` + I2 runs + merge
    output `2.4·P` = **4.2·P**.
  - Pass B: stage + sorted I1 + sorted I2 = **3.0·P**.
  - Pass C (files growing while the baseline is written): stage + I1 + I2 + decision log +
    conflict list + choice log + growing baseline = **5.4·P + B**.
  - **Finalization — the global worst case:** stage + I1 + I2 + base decision log + conflict
    list + choice log + final decision log + baseline all coexist while the final log is being
    written = **6.2·P + B**.
  - Pass D (indexes and review artifacts deleted before apply): stage `P` + final decision log
    `0.8·P` + baseline `B` = **1.8·P + B**.
  The simultaneous bound is therefore **`6.2 × P + B`**, plus a **16 MiB file-system allocation
  margin** (counters, summary, plan headers, cluster-granularity slack): total staging
  requirement **`6.2 × P + B + 16 MiB`**. **This formula is the TEMPORARY STAGING-FILE storage
  requirement — it bounds ONLY the app-private `cacheDir` temp files listed above (encrypted
  and decrypted stage, indexes, sort runs, decision/conflict/choice logs, baseline). It is NOT a
  guarantee of the total free space required for the entire import or merge, and it does NOT
  bound or reserve SQLCipher/SQLite transaction-time storage during Pass D — journal/WAL growth,
  database-page changes from inserts/deletes/replacement of large local groups, and any other
  storage the database engine needs inside the write transaction. No bound is claimed for those
  items ("Transaction-time storage — separate failure path" below).**
  **`B` cannot be reliably predicted before Pass C reads local state, so the design uses a
  dynamic check strategy — the implementation MUST fail safely before touching the live
  database if enough staging space is unavailable:**
  1. **Step-1 staging sequence (REVISED 2026-12-10 final design-correction pass — the earlier
     "pre-staging precheck before any stage file exists" wording is WITHDRAWN as unexecutable:
     `P` is not measurable before the container has been read, because the header carries no
     plaintext-length field and SAF sizes are untrusted):** the SAF source is read exactly once
     into the private encrypted stage file with incremental per-batch space checks (`StatFs`
     unavailable ⇒ typed "storage unavailable" before any file is created; free ≥
     `2 × batch + 16 MiB` before every ≤ 1 MiB append batch; the staged container count is
     capped at the byte-counted ceiling `64 MiB + 58 B`); `P` is then derived EXACTLY from the
     staged container length (`P = C − 58`); and only then is the static P-based floor enforced
     — `cacheDir` free ≥ `6.2 × P + 16 MiB + C` — **before the decrypted stage file and every
     later temp file is created**. The decrypt pass then verifies its byte counts against the
     planning counts (§11.4 step 4). Full rationale and the rejected alternatives (count-only
     reopen pass; maximum-ceiling ≈ 414 MiB precheck) are in §11.4 step 1.
  2. **Dynamic checks during Pass C:** before EVERY fixed-size append batch (≤ 1 MiB) to any
     growing staging file (baseline, decision log, conflict list, choice log), re-check `StatFs`
     free ≥ `2 × batch size + 16 MiB`. If short: stop the operation, delete ALL stage files of
     this operation, and return a typed "insufficient storage" error. NOTHING needs rolling
     back — the live database has not been opened for writing at any point up to Pass D, so
     every storage failure is fail-safe by construction.
  3. **Known-`B` recheck at confirmation:** once Pass C finishes, `B` is the on-disk baseline
     file size — known exactly, no estimate. Before Pass D starts (after user confirmation),
     require free ≥ `1.8 × P + B + 16 MiB` (the Pass D working set — the remaining
     STAGING-FILE working set only: stage + final decision log + baseline; this recheck says
     nothing about Pass D database transaction storage); if the disk shrank during
     the review window, fail with the same typed error, clean up per the §11.3 mutex/sweep
     policy, and require a fresh Pass C. A storage failure INSIDE the Pass D transaction itself
     follows the separate rollback failure path below — it is neither prevented nor bounded by
     this recheck.
  - **Transaction-time storage — separate failure path (Pass D; added 2026-12-10 final
    design-correction pass):** the staging checks above cover temporary files only. Pass D's ONE
    write transaction additionally consumes storage that NO staging check bounds or reserves:
    SQLCipher/SQLite rollback-journal or WAL growth, database-page allocations and rewrites from
    the inserts/deletes/replacements the transaction performs (including replacement of large
    local groups during a full restore), and journal/freelist overhead. **No bound is invented
    for these items and none is claimed.** The failure path is the transaction itself: if any
    database write or journal/WAL operation fails from insufficient storage (SQLite reports
    `SQLITE_FULL` or a disk-I/O error), the Pass D transaction aborts and rolls back — the
    pre-existing live dataset ends up UNCHANGED, exactly as it does for a stale-plan abort (the
    difference is only that here some writes may have been attempted inside the transaction
    before the failure; the committed result is identical: zero surviving mutations). The user
    gets a typed, non-technical insufficient-storage error; this operation's stage files are
    deleted per the §11.3 policy; the import can be re-run after freeing space. The all-or-nothing
    guarantee does not depend on any storage reservation — it is the SQLite/SQLCipher transaction
    rollback. Required regression test: §11.4.4 scenario 22.
  **The earlier `8 × P + 16 MiB` figure must NOT be claimed to cover arbitrarily large local
  conflict groups — it does not.** For the 64 MiB PROVISIONAL ceiling with a modest baseline the
  payload-bound part is genuinely conservative (at `P` = 64 MiB the pre-staging floor alone is
  `6.2 × P + 16 MiB` ≈ 414 MiB); large `B` is handled by the dynamic checks above, and a device
  that cannot provide the required staging space for the actual local conflict set simply
  cannot import — with a typed error and zero writes to live data.
- **Heap-bound statement:** no phase retains every imported entity, a whole parent group, the
  complete import plan, or an unrestricted ID set in heap; group processing is a streaming state
  machine over disk-backed runs; the external sort adds a fixed 4 MiB merge budget. The 64 MiB
  ceiling bounds the temporary FILES; the bounded heap is what the API 24 near-limit
  instrumentation test must measure (§11.4 step 1 measured gate — the ceiling stays PROVISIONAL
  until that test records actual peak heap; no "fits comfortably" claim is made before it).

#### 11.4.4 Required round-trip regression scenarios (Task 8 test matrix — mirrored in plan §25.5/§25.6)

These scenarios are mandatory. They prove the writer and the reader agree on exactly the
§11.2.2.1 rule set, so neither can emit a value the other rejects:

1. **v1 → import → v2 export → v2 re-import:** a v1 payload containing L1 and L2 records is
   imported, exported as v2, and re-imported; every stored value is unchanged at each hop
   (rep targets, weights, snapshots, timestamps byte-identical).
2. **Live migrated database round-trip:** a live schema-v2 database containing `MIGRATION_1_2`-
   produced L1/L2 rows → v2 export → restore on the same or a second installation; the restore
   succeeds and the values are preserved verbatim.
3. **v2 payload containing the exact allowed compatibility cases:** a native v2 payload with the
   enumerated L1/L2 shapes imports verbatim with accurate disclosure counts (under the selected
   policy — Option A as recommended).
4. **v2 payload with `actualReps` under a DURATION snapshot:** rejected per the explicitly
   chosen policy (rejection under the recommended Option A; no legitimate provenance in either
   version); the diagnostic names the record.
5. **v1 payload containing duration fields:** rejected (the v1 schema has no duration fields).
6. **Every other violation:** each remaining snapshot, numeric, ordering, duplicate-ID, enum,
   timestamp, and FK-closure violation rejects the file in BOTH payload versions.
7. **Disclosure accuracy:** the pre-import disclosure counts match the records actually
   preserved verbatim exactly — no under- or over-counting; dependent records counted once
   (§11.4.2 rule 9).
8. **L1 provenance-scoped allowance — genuine cases:** a genuine TIMED built-in L1 record (rep
   targets under a DURATION/`NO_EXTERNAL_LOAD`/`NONE` session-exercise snapshot, referenced
   exercise `isCustom = false`, legacy `exerciseType = TIMED`, one of the frozen built-in TIMED
   catalog UUIDs, valid all-or-nothing rep range) imports verbatim with accurate disclosure —
   in a **v1-upgraded payload** AND in a **native v2 payload**.
9. **L1 provenance-scoped allowance — rejection cases:** rep targets under a DURATION snapshot
   whose exercise is NOT a frozen built-in TIMED identity → REJECT; a custom DURATION exercise
   with rep targets → REJECT; invalid or partial rep-target ranges under an otherwise-L1 shape
   (min > max, one bound only, negative) → REJECT; `actualReps` under a DURATION snapshot →
   REJECT (scenario 4).
10. **L2 disclosure honesty:** L2 records import verbatim and are disclosed as legacy-compatible
    anomalies whose origin cannot be verified by the current schema — the disclosure text never
    claims migrated provenance, and counts match exactly.
11. **Stale-plan detection — conflicting session modified or deleted after Pass C:** a session
    in conflict is edited OR DELETED after Pass C and before confirmation/Pass D → the import
    performs NO writes and requests a new review (typed stale-plan message); live data unchanged
    (a deleted baseline row fails the digest check — the current fetch finds nothing).
12. **Stale-plan detection — child modified after Pass C:** a session exercise or set inside an
    affected parent group is added/edited/deleted after Pass C → no stale child decision is
    applied (group child-list/fingerprint mismatch aborts Pass D).
13. **Stale-plan detection — routine modified after Pass C:** a routine or routine exercise is
    changed after Pass C → the stale merge is rejected.
14. **Stale-plan detection — governing exercise modified after Pass C:** an exercise row that
    determines an L1/L2 classification or a snapshot rule is changed after Pass C → the stale
    plan is rejected.
15. **Stale-plan detection — control:** with no relevant local changes, the confirmed plan
    applies successfully.
16. **Stale-plan rollback:** when the final precondition check fails, the write transaction
    rolls back and live data is verified unchanged (row-level comparison).
17. **DataStore preference atomicity (§11.4.1):** all three settings update successfully
    together; a DataStore update failure leaves ALL THREE prior values unchanged while the Room
    restore remains committed (partial-success message shown); re-running the restore safely
    re-applies the preference step; `appLockEnabled` is never imported or overwritten in any
    scenario.
18. **Strictly bounded heap on large parent groups:** a session exercise with a very large set
    count (e.g. 100 000 sets) and a routine slot group with many slots process through Passes
    B/C with heap NOT proportional to the group size — measured by the API 24 near-limit memory
    gate (§11.4 step 1); the indexes, conflict list, choice log, and decision log never grow in
    heap.
19. **Stale-plan detection — expected-absent ID inserted after Pass C:** an incoming record
    planned for INSERT (its UUID absent locally during Pass C) acquires a local row with the
    SAME UUID before Pass D → Pass D's explicit expected-absent precondition (current-DB query
    by primary key, before the first mutation) detects it: ZERO writes, typed stale-plan
    message, fresh review required — no reliance on SQLite insert-time uniqueness failures.
20. **Stale-plan detection — count-neutral disguise:** the same expected-absent scenario, but a
    different local row is deleted at the same time so the affected table's row count is
    UNCHANGED → still detected: the explicit per-key precondition fires where global counters
    alone would have been blind.
21. **Expected-absent coverage — all seven entity types:** for EACH of exercises, routines,
    routine exercises, sessions, session exercises, sets, and bodyweight measurements, an
    incoming record planned for insertion whose UUID appears locally after Pass C aborts Pass D
    before any write (row-level comparison verifies no partial application when ANY
    precondition fails).
22. **Transaction-time storage/write failure — rollback after a mutation has been attempted
    (§11.4.3 "Transaction-time storage"):** Pass D fails with a database write or journal/WAL
    storage error AFTER at least one mutation has been attempted inside the write transaction.
    **This is a SIMULATED write failure via deterministic fault injection** — a test seam at the
    DAO/write boundary that raises a SQLite-style insufficient-storage error after the Nth write
    inside the apply transaction — chosen because reliably reproducing a real filesystem ENOSPC
    on the API 24 emulator is impractical; a real-ENOSPC test, if ever added, must be a separate,
    clearly-labeled scenario and must never be conflated with this one. Verified: the transaction
    rolls back; the live dataset is row-level IDENTICAL before and after (no partial
    application); a typed insufficient-storage error is shown; this operation's stage files are
    cleaned up. This scenario proves the transaction-rollback guarantee — NOT a storage
    reservation: the staging-space checks never claimed to bound transaction-time storage.

### 11.5 Cross-platform implementability

The format above (magic, fixed offsets, KDF params, GCM AAD convention, JSON schema) is fully specified without reference to our code — sufficient for an independent Windows/macOS importer (future desktop tooling is out of scope for the app, plan §14, but the format must not block it).

### 11.6 KDF parameter ceilings, passphrase handling, and upgrades

- **Reader-side parameter ceilings (DoS protection):** the `.fitlog` reader **rejects** any file declaring `argon2MemoryKiB > 262144` (256 MiB), `iterations > 10`, or `parallelism > 4` **before** deriving any key — a malicious backup must not be able to force arbitrary memory/CPU consumption on the oldest supported device. **These LiftLog ceilings are the authoritative t/m/p guard.** Defense in depth — **corrected and artifact-verified 2026-12-10** (see below): Bouncy Castle 1.87's `Argon2Parameters.Builder` reads the system property `org.bouncycastle.argon2.max_memory_exp` (default exponent **24**; the builder constructor itself validates the exponent is within 3…30, throwing `IllegalStateException` otherwise) via `org.bouncycastle.util.Properties.asInteger` and hard-rejects `withMemoryAsKB(m)` / `withMemoryPowOfTwo(e)` values above the ceiling with `IllegalArgumentException("memory out of range")`. **Unit/exponent semantics (re-verified 2026-12-10 against the real `bcprov-jdk15to18-1.87-sources.jar` from Maven Central — `Argon2Parameters.java`):** the property value IS an exponent applied to a memory value expressed in **KiB**: `withMemoryAsKB` rejects `memory < 1 || memory > (1 << maxMemory)`. So exponent 21 ⇒ 2,097,152 KiB = **2 GiB**, and exponent 18 ⇒ 262,144 KiB = **256 MiB**. The earlier text set the property to **21 while calling it a belt-and-braces guard "below" LiftLog's 256 MiB reader ceiling — contradictory (2 GiB is not below 256 MiB). **CORRECTED: LiftLog sets `org.bouncycastle.argon2.max_memory_exp = 18` (256 MiB ceiling) once at backup-crypto init** — the property is read when a `Builder` is CONSTRUCTED, so it must be set before the first builder; the writer's own m=65536 KiB is far below the ceiling, so the setting never rejects LiftLog's own parameters, and any file above the reader's 262144 KiB limit is already rejected by LiftLog's step-3 check before a builder exists. The same class exposes the constants `org.bouncycastle.argon2.max_passes` and `org.bouncycastle.argon2.max_parallelism`, but in 1.87 the builder's `withIterations` only enforces `>= 1` and `withParallelism` a hard `< 2^24` sanity bound — **BC does NOT enforce a configurable iteration/parallelism ceiling in this version** (the earlier "iteration-ceiling security properties" wording overstated this; iterations/parallelism protection is LiftLog's own step-3 ceiling check, which is why that check runs BEFORE the builder is ever constructed).
- **Passphrase handling:** the KDF input is the **UTF-8 encoding of the passphrase exactly as typed** — no trimming, no case folding, no Unicode normalization beyond what the input method produces. This is documented so independent importers can reproduce the derived key byte-for-byte. The UTF-8 conversion happens in application code (`toByteArray(UTF_8)`), never inside the KDF library. Passphrases are never logged, never persisted, never placed in DataStore/preferences; UI entry uses a password field that is excluded from screenshots/recents-sensitive content while focused; the char/byte arrays holding the passphrase and the derived key are zeroed best-effort when the operation ends (JVM gives no hard guarantee — documented as best-effort, not a security claim). A wrong passphrase fails at GCM authentication with a single generic error (no oracle beyond pass/fail).
- **Passphrase strength policy (PROPOSED — open owner item D-T8-1):** recommended minimum **12 characters** enforced at backup creation, with a confirmation field and a plain-language warning that a forgotten or weak passphrase makes the backup unrecoverable. Rejected alternatives: no floor (invites 4-char passphrases that Argon2id still cannot protect against a determined offline attacker), NIST-style composition rules/blocklists (composition rules add friction without real entropy; a breach blocklist needs a corpus the offline app does not have). No strength meter is shown — the floor plus the warning is the whole rule.
- **Writer-side sanity:** our writer always emits header params t=3, m=65536 KiB, p=1; the ceilings above constrain readers only. 64 MiB is a deliberately conservative mobile-friendly Argon2id setting, **approved exactly as specified by D4 (2026-12-05)**; stronger settings are a future format-version decision requiring documented compatibility impact and fresh approval, never a silent change.
- **Upgrade policy:** changing algorithms or KDF parameters requires a new `kdfId`/`formatVersion` and an explicit upgrader; readers accept the union of documented versions and reject unknown ones (§11.4 step 2). Parameters recorded for a given `kdfId` are never reinterpreted.

---

## 12. JSON / CSV export design (plan §11.4; finalized for Task 8 — 2026-12-10 planning pass)

> SUPERSEDED by BACKUP.md (simplified Task 8, 2026-12-10). Retained for history only; not authorized.

- **JSON export**: the same payload **schema** as the encrypted backup — **v2** after D-T7-5
  approval (§11.2.3, including all Task 7 fields and the frozen session-exercise snapshots) —
  emitted WITHOUT the container and WITHOUT encryption (the bare JSON document a backup would
  encrypt). One serializer produces both; only the encryption wrapper differs. A **mandatory**
  unencrypted-export warning dialog precedes every JSON export ("This file is NOT encrypted and
  contains your complete workout history"). **Importability (PROPOSED — open owner item
  D-T8-2, plan §28): export-only** — the app imports `.fitlog` files only;
  JSON export is a human/archival format, which keeps the unencrypted import surface (and its
  validation/abuse cases) out of the codebase. Rejected alternative: making JSON importable
  (no user need identified; duplicates the import pipeline against an untrusted plaintext
  format).
- **CSV exports** — all via SAF (§14), streamed to the user-chosen URI (no temp files). Common
  rules: UTF-8 **with BOM** (spreadsheet compatibility); **RFC 4180** quoting (a field is quoted
  when it contains a comma, double quote, CR, or LF; embedded quotes are doubled); fields
  containing newlines keep them inside the quoted field (RFC 4180 §2 rule 6 — spreadsheets on
  API-era tools handle this); timestamps are **ISO-8601 UTC with milliseconds** (same encoding as
  the JSON payload); weights are **canonical kilograms, unrounded** (the column name carries the
  unit — `weight_kg` — so no separate `weight_unit` column is emitted; the earlier "plus a
  weight_unit column" wording is superseded: a static file cannot track the reader's display
  preference, and the unit is already in every column name); **nulls and empty strings both
  render as the empty cell** (CSV cannot distinguish them — documented; no data is lost because
  the payload/DB keeps the distinction); booleans render as `true`/`false`; notes ARE exported
  (session notes, session-exercise notes, bodyweight notes) with full RFC 4180 quoting.

  Exact files and columns (Task 7 fields included):

  | File | Columns |
  |---|---|
  | `liftlog_exercises.csv` | `exercise_id, name, category, equipment, exercise_type, measurement_mode, load_mode, weight_convention, default_rep_min, default_rep_max, default_duration_min_seconds, default_duration_max_seconds, is_custom, is_archived, created_at, updated_at` |
  | `liftlog_routines.csv` | `routine_id, name, description, created_at, updated_at` |
  | `liftlog_routine_exercises.csv` | `routine_exercise_id, routine_id, exercise_id, exercise_name, exercise_order, target_sets, default_rep_min, default_rep_max, default_duration_min_seconds, default_duration_max_seconds, default_rest_seconds` |
  | `liftlog_sessions.csv` | `session_id, routine_id, routine_name_snapshot, session_name, started_at, completed_at, notes, created_at, updated_at, exercise_count, completed_set_count` (counts are derived summary columns; `routine_id` may be empty — provenance-only) |
  | `liftlog_sets.csv` | `session_id, session_name, session_date, session_exercise_id, exercise_id, exercise_name, exercise_order, measurement_mode, load_mode, weight_convention, set_number, target_rep_min, target_rep_max, weight_kg, actual_reps, target_duration_min_seconds, target_duration_max_seconds, actual_duration_seconds, is_warmup, is_completed, rir, created_at, updated_at` — `measurement_mode`/`load_mode`/`weight_convention` here are the **frozen session-exercise snapshots** (the configuration that governed the set), never the current library values; durations are integer seconds (canonical unit — `m:ss` is display-only) |
  | `liftlog_session_exercises.csv` | `session_exercise_id, session_id, session_name, exercise_id, exercise_name, exercise_order, notes, measurement_mode, load_mode, weight_convention` — **added by the 2026-12-10 correction pass**: the sets CSV cannot represent a session exercise with ZERO sets and never carried `SessionExercise.notes`. `session_name`/`exercise_name` are grounded convenience columns only; the identifiers and the three configuration columns are authoritative — they are the **immutable historical snapshots** stored on the row, never current exercise-library configuration |
  | `liftlog_bodyweight.csv` | `measurement_id, measured_at, weight_kg, notes, created_at, updated_at` |

  **Coverage review (2026-12-10 correction pass):** with the seventh file, the CSV exports
  represent **every Room record and every stored field** — all seven tables are covered
  (`exercises`, `workout_routines`, `routine_exercises`, `workout_sessions`,
  `session_exercises`, `set_entries`, `bodyweight_measurements`), including zero-set session
  exercises (present only in `liftlog_session_exercises.csv`), session/session-exercise/bodyweight
  notes, all duration fields, and the frozen session-exercise snapshots (in both the sets and the
  session-exercises files). The three portable **preferences are deliberately NOT a CSV** (they
  are DataStore values, not Room records; the JSON export/payload carries them) — a documented
  deliberate omission, not an oversight. CSV therefore IS a complete export of the Room records;
  it is not (and must not be described as) a complete export of the backup payload.

  One SAF `ACTION_CREATE_DOCUMENT` per file (**seven** user-chosen destinations — corrected from
  "six" by the 2026-12-10 correction pass); each export runs on
  a background dispatcher with cancellation between files. Exports read the live database through
  the same read paths as the UI (a snapshot-consistent read transaction per file).
- Exports never convert weights to display units and never round: the CSV/JSON content is the
  canonical stored data, suitable for independent analysis.

---

## 13. Android backup / data-extraction policy (plan §12.3)

> SUPERSEDED by BACKUP.md (simplified Task 8, 2026-12-10). Retained for history only; not authorized.

**Decision: `android:allowBackup="false"`** plus explicit `dataExtractionRules`/`backupRules` XML that exclude everything (belt-and-braces for OEM tools that honor D2D rules even when auto-backup is off).

Rationale: the DB is encrypted with a **device-bound** Keystore-wrapped key. Copying it via cloud backup or device-to-device transfer to a new phone produces an unusable file (key never travels) — exactly the trap the plan warns about. Excluding everything makes behavior deterministic: **the only supported migration path is a verified `.fitlog` restore.**

Documented limitation: third-party OEM clone tools that image `/data` without honoring backup rules are outside app control; the onboarding/settings data-loss warning (plan §11.6) covers this. No sensitive data is placed in auto-backup-eligible locations anyway (DB excluded; DataStore prefs contain no secrets — the wrapped key lives in `files/`, excluded).

Verification obligation (Task 8 — renumbered 2026-12-10, formerly "Task 7"): manifest + rules XML reviewed against official auto-backup/D2D docs for targetSdk behavior; AGP 9.5 ships experimental automated backup/restore testing (noted in release notes ✅) — evaluate in Task 8, optional. **REVIEWED 2026-12-10 (Task 8 planning pass) against the official Auto Backup guide** (`https://developer.android.com/guide/topics/data/autobackup`, fetched 2026-12-10 — the page documents `allowBackup`, `fullBackupContent`, `dataExtractionRules`, and the Android 12 (API 31) device-to-device transfer behavior): the shipped manifest already satisfies the policy — `android:allowBackup="false"` plus `dataExtractionRules`/`fullBackupContent` excluding **everything** in both `cloud-backup` and `device-transfer` blocks (belt-and-braces, since D2D transfers honor extraction rules even where auto-backup is off; targetSdk 37 ≥ 31 so `dataExtractionRules` is the operative attribute). The rules require NO change in Task 8; Task 8's obligation is verification-only: instrumentation/debug checks that the shipped XML is what Android consumes, and documentation of the two documented gaps below.

Documented behavior gaps (unchanged policy, recorded for the owner):

- **Android 12+ device-to-device transfer** copies app data per `dataExtractionRules`; with everything excluded, a D2D transfer moves settings-free, key-free nothing — the new device starts empty and `.fitlog` restore is the migration path, exactly as designed.
- **OEM clone tools** that image `/data` without honoring backup/extraction rules remain outside app control (pre-existing documented limitation); the settings/onboarding data-loss warning covers it.
- Auto Backup's cloud restore path is doubly disabled (`allowBackup=false` + full exclusion), so there is no accidental copy of the device-bound encrypted database under any supported mechanism.

---

## 14. Storage Access Framework flows

> SUPERSEDED by BACKUP.md (simplified Task 8, 2026-12-10). Retained for history only; not authorized.

- **Create backup / export**: `ACTION_CREATE_DOCUMENT` with mime `application/octet-stream` (`.fitlog`) / `text/csv` / `application/json`; user picks location (local folder, USB via system provider). Stream writes; no `MANAGE_EXTERNAL_STORAGE`, no broad permissions.
- **Open backup / import**: `ACTION_OPEN_DOCUMENT` + `takePersistableUriPermission` only if re-opening is needed (it isn't — each import re-prompts; simpler and safer).
- Persisted URIs: none required. No file is written outside the user-chosen document or app-private storage.
- Permissions requested by the app: **none** beyond default (no INTERNATION... no `INTERNET` permission at all — core app is offline by construction; ⚠️ confirm no transitive dependency forces it, checked in Task 1 manifest review).

---

## 15. Error handling, logging, privacy, component security

> SUPERSEDED by BACKUP.md (simplified Task 8, 2026-12-10). Retained for history only; not authorized.

- **Logging**: release builds use a logging wrapper that redacts/omits anything DB-, workout-, key-, or passphrase-related; no `Log.*` of sensitive content anywhere (plan §12.6). Debug builds still avoid keys/passphrases.
- **Exceptions**: user-facing operations surface typed, actionable errors ("Backup corrupted", "Wrong passphrase", "Storage unavailable"); crash loops never auto-delete data.
- **Manifest**: no exported components except the launcher `MainActivity` (`exported="true"` required, `launchMode` default); no services/providers/receivers. No permissions (§14). `android:usesCleartextTraffic="false"` (default, stated explicitly). No network security config needed (no network usage).
- **Release hygiene**: `isMinifyEnabled` + resource shrinking for release with keep rules verified; no debug interfaces; no secrets in repo (the DB key is generated at runtime, never committed).
- **Import safety**: enforced by the §11.4 pipeline (size, schema, FK, ranges, no arbitrary SQL construction — imports insert via Room DAOs only; no archive/container formats are used, so there is no path-traversal surface: the only file the app ever writes is the user-chosen SAF document plus private `cacheDir` stage files it owns and deletes).

### 15.1 Task 8 abuse-case / threat table (design review artifact — 2026-12-10)

AES-GCM alone is NOT a complete security story. The realistic threat surface and its mitigations:

| # | Abuse case / risk | Mitigation (design) | Residual limitation (honest) |
|---|---|---|---|
| T1 | Malicious/oversized `.fitlog` forces memory or CPU exhaustion on an API 24 device | Byte-counted limit enforced while reading (SAF sizes untrusted; 64 MiB PROVISIONAL ceiling, §11.4 step 1); KDF ceilings checked BEFORE derivation (step 3); bounded chunked reads + streaming decrypt→stage-file + multi-pass streaming parse with a DISK-BACKED index and decision log — no unrestricted in-memory ID set or import plan (bounded heap, §11.3/§11.4/§11.4.3); BC `max_memory_exp = 18` (256 MiB) defense in depth (§11.6) | A file just under the ceilings still costs a full 64 MiB/3-pass derivation per attempt; repeated imports are user-initiated only — no background re-read of untrusted files; the bounded-heap claim is proven only by the API 24 near-limit instrumentation gate |
| T2 | Wrong-passphrase or tampered file accepted, or partial state applied | Whole-payload GCM authentication completes before any parse or DB write; single generic error (no oracle); ALL validation precedes the single restore transaction | GCM proves integrity, not provenance — a validly encrypted malicious payload authored by the user's own passphrase is indistinguishable from a legitimate one; record-level validation is the only content defense |
| T3 | Restore corrupts or half-applies the live dataset | One transaction for delete+insert; SQLite journal rollback on any failure or process kill; wrong passphrase/corruption/invalid records never open the DB for writing; a STALE merge plan is impossible to apply — Pass D re-verifies the Pass C local-baseline (full-digest row fingerprints, group child-lists, and the explicit expected-absent preconditions guarding planned inserts) and re-validates the merged graph inside the write transaction before the first mutation (§11.4.2/§11.4.3); the three portable preferences are applied AFTER the DB commit as ONE atomic DataStore update — all three change together or none do — with honest partial-failure reporting (atomic within DataStore, NOT with the Room transaction; §11.4.1) | A committed restore is atomic for the database but intentionally destructive — the confirmation dialog is the only guard against a user confirming by mistake; a post-commit preference failure leaves the database restored and all three preferences unchanged (no cross-store atomicity exists); a long review window can expire into a typed "data changed" restart, by design — staleness is detected, never prevented with a held lock |
| T4 | Passphrase/key material leaks via logs, crashes, or diagnostics | No `Log.*` of passphrases, derived keys, DB keys, decrypted payloads, or workout content anywhere (§15); typed non-technical error messages carry no crypto internals; stack traces never include stage-file contents | JVM has no guaranteed memory zeroing — best-effort array wiping only |
| T5 | Plaintext backup content lingers on device | Stage files live in app-private `cacheDir`, deleted on every normal path (success, failure, cancellation) plus an **application-wide backup/restore operation mutex acquired before the stale-stage sweep at the start of every backup/restore** — the sweep removes orphans from a killed run without ever touching an active operation's files (`finally` alone is not crash-safe and fixed filenames alone are not concurrency-safe, §11.3); no plaintext export is ever written unless the user explicitly performs a JSON export | The OS may retain a killed run's stage file until the next operation's sweep; cacheDir is private and the OS may clear it under storage pressure |
| T6 | Malicious payload with valid crypto but pathological content (duplicate IDs, dangling FKs, absurd ranges, ordering violations, huge notes) | Full record-level validation (§11.4 step 5) mirrors `Validation.kt` plus duplicate-ID and FK-closure checks and string length caps before any write | Validation rejects invalid data; it cannot detect "valid but unwanted" data — that is the user's pre-apply review |
| T7 | App lock mistaken for data protection, or lock-out | D5: UI gating only; never gates keys; disabling rule when no auth method exists; credential fallback; documented recovery story (§10/§10.1) | A forgotten device credential still locks the user out of the UI — by platform design; data recovery paths (§9.2) are unaffected |
| T8 | Backup exfiltration / unexpected upload | No INTERNET permission at all (§14); files only ever go to the user-chosen SAF document; no background jobs | A user-chosen cloud-synced folder (e.g. a SAF provider pointing at Drive) is the user's own choice — the app neither knows nor controls it |
| T9 | Device-bound key copied via backup/D2D to another phone (unusable DB) | `allowBackup=false` + fully-excluding rules (§13, verified 2026-12-10); `.fitlog` is the documented migration path | OEM image-level clone tools bypass backup rules — documented limitation, out of app control |

---

## 16. Testing strategy

### 16.1 Layers

| Layer | Scope | Tools |
|---|---|---|
| JVM unit tests (`app/src/test`) | `ChartAggregator` (all Task 6 fixtures: multi-range same-date, warm-up heavier than working, incomplete sets, unspecified range, tied maxima), `RecordsAnalyzer`, `BodyweightAnalytics`, `.fitlog` writer/reader round-trip + tamper/truncate/wrong-passphrase/future-version cases against **fixed test vectors**, JSON/CSV schema output, merge conflict policy, unit conversion math | JUnit, kotlinx-coroutines-test, Turbine |
| Instrumentation (`app/src/androidTest`) | Room CRUD/FK/transactions; migration chain tests (`MigrationTestHelper`); SQLCipher-active proof (raw file header check); key wrap/unwrap + `RecoveryRequired` simulation; process-death workout recovery; SAF backup→restore on a **second app installation** (test APK with different applicationId suffix) and ideally a second emulator | androidx.test, Room testing, Compose UI test |
| UI tests | **Introduced in Task 3**: exercise library browse/search/filter + custom-exercise create/edit/archive + built-in rename-only rule; routine create/add-exercises/slot-defaults/reorder/duplicate/delete-with-confirmation, with repository-level persistence assertions. Later tasks extend to workout execution/history flows. Isolation model: each UI test class swaps the app container (`LiftLogApp.replaceContainerForTesting`, `internal`) for an `AppContainer` backed by a `TestDatabaseHarness` database + unique Keystore alias **before** the activity-launching rule runs, so UI tests never open the production database. `ui-test-manifest` was deliberately NOT added (the only activity is the exported launcher; no Android 12 launch issue observed) — add it only if a future test surface requires an extra exported test activity. | Compose UI test (`androidx.compose.ui:ui-test-junit4`, BOM-managed, test-only) |
| Manual/device | Minimum-SDK (API 24 per D1) emulator + Android 12 device/emulator smoke per task | — |

### 16.2 Device/emulator matrix

| Target | Purpose | Status |
|---|---|---|
| Android 12 (API 31) emulator (`liftlog_api31`, arm64) | Primary real-world target (plan §4.1) | ✅ Available since Task 1 provisioning (KI-1 resolved 2026-12-05) and used by every task's verification since: launch smokes (Tasks 1–3) and full instrumentation suites (Tasks 2–3). The user's physical Android 12 device remains unused — optional extra coverage, not a gate. |
| Minimum-SDK emulator (API 24 per approved D1 / Stack A; `liftlog_api24`, arm64) | Minimum-compatibility proof | ✅ Official ARM64 API-24 image installed and running on this Apple-Silicon host since Task 1 (KI-3 resolved); every instrumentation suite (Tasks 2–3) and the Task 3 production smoke run on it. Dependency-level compatibility was additionally verified statically from AAR manifests (§2.2/§2.4). (The original API-23 concern is moot: D1 raised the minimum to API 24.) |

### 16.3 Commands (wrapper committed in Task 1; statuses from the 2026-12-06 Task 3 run on this host)

```
./gradlew assembleDebug              # ✅ VERIFIED (Task 3) — BUILD SUCCESSFUL; app-debug.apk (includes libsqlcipher.so, 4 ABIs)
./gradlew testDebugUnitTest          # ✅ VERIFIED (Task 5) — 70/70 JVM unit tests pass (Task 3's 37 + Task 4's 16 + Task 5's 17: bodyweight validation/timestamp boundary +2, BodyweightAnalytics ×4, BodyweightInput parsing/date-time/DST ×11 — see plan §30)
./gradlew connectedDebugAndroidTest  # ✅ VERIFIED (Task 5) — 113/113 instrumentation tests on EACH of liftlog_api24 (7.0) and liftlog_api31 (12): Task 2 foundation + Task 3 (library/routines) + Task 4 (workout lifecycle, incl. corrective-review regressions) + Task 5 (HistoryTask5Test 10 + BodyweightTask5Test 7 data-layer; Task5UiTest 10 Compose flows: history list/detail/edit-from-History/delete-scoping, bodyweight CRUD+summary, Home summaries+navigation, recreation persistence) on isolated encrypted test databases
./gradlew lintDebug                  # ✅ VERIFIED (Task 5) — 0 errors (same 2 info as Tasks 2–3: Gradle 9.9.3 available — 9.6.0 is the AGP-9.5-blessed wrapper version, intentional; androidx.sqlite 2.7.1 available — 2.7.0 is the documented SQLCipher pairing, intentional)
./gradlew assembleRelease            # ⚠️ NOT RUN — Task 9 gate (minify/shrinking/signing not yet configured; renumbered 2026-12-10, formerly "Task 8")
```

Task 3 additionally ran a **production-app smoke on both emulators** (installed debug APK, launched, seeded the catalog through the library UI, created a routine via the exercise picker, force-stopped/relaunched, verified the routine + catalog persisted and reseeding stayed idempotent, 0 fatal exceptions in logcat). `README.md` contains **only** commands verified in this environment (unverified ones are explicitly marked); updated with the Task 3 results.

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
| 7 Timed exercise support (**IMPLEMENTED AND VERIFIED 2026-12-10; formally accepted**; plan §24A; §20; renumbered 2026-12-10) | Task 6 | §20 measurement model / schema v2 / analytics / backup policy |
| 8 Backup/restore/security/exports (formerly "Task 7") | Approved §11–§13 + Tasks 2–7 complete (schema v2 is final — §20 shipped) | §9–§15, §20.6 |
| 9 Refinement + QA + Retro (formerly "Task 8") | Tasks 1–8 | §4 Retro tokens, §16 matrix |

### Risks register

| # | Risk | Impact | Mitigation |
|---|---|---|---|
| R1 | ~~KSP 2.3.15 (version-independent) × KGP 2.5.0 combination not build-tested~~ | ~~Task 2 (Room/KSP) setup risk~~ | **RESOLVED in Task 2 (2026-12-05):** KSP 2.3.15 × KGP 2.5.0 (AGP 9 built-in-Kotlin alignment) × AGP 9.5.3 × Room 2.8.5 build-verified — the Room compiler processed all 7 entities, generated `LiftLogDatabase_Impl` + all 4 DAO implementations, and exported the v1 schema JSON. Fallback ladder not needed (kept for history: (1) KGP 2.2.10 + KSP 2.2.10-2.0.2 — incompatible with Vico 3.2.3+ metadata; (2) escalate to user). |
| R2 | AGP 9.x / Gradle 9.x toolchain churn (new major line; built-in-Kotlin and DSL changes possible) | Build setup friction | **RESOLVED in Task 1:** AGP 9.5.3 + Gradle 9.6.0 + JDK 17 built successfully (wrapper committed); no AGP 8.x fallback needed. |
| R3 | `sqlcipher-android` 4.21.0 is young (small community) | Encryption instability | **Mitigated in Task 2 (2026-12-05):** the §9.3 verification obligations all pass on API 24 + API 31 (encryption header check, key wrap/unwrap round-trip, RecoveryRequired simulation, reopen read-back, wrong-key refusal). Legacy library is deprecated so no drop-in alternative exists — if future instability appears, escalate to user with options |
| R4 | Bouncy Castle 1.87 on the minimum supported API (24 under D1; Java-8+ bytecode, provider registration) | Backup KDF unavailable on minSdk | Task 8 smoke test on a minimum-SDK emulator/device (renumbered 2026-12-10); if broken, evaluate BC older line or bundled-`bcprov` shrink; **no** silent KDF downgrade (plan §11.2) |
| R5 | ~~Stack B transitive-CMP risk~~ **RESOLVED by D1 (Stack A selected)**: Vico `compose-android` 3.4.0 (minSdk 24) is consistent with Stack A | None under Stack A | Still inspect the Gradle dependency-resolution report in Task 1 as routine hygiene; last resort remains a custom Compose Canvas chart (aggregation math is ours either way) |
| R6 | Minimum-SDK emulator availability on this host (§16.2; now API 24 under D1, formerly API 23) | Min-SDK runtime proof limited | Report as NOT RUN with reason per plan; static dependency verification + physical-device option |
| R7 | No JDK/Android SDK installed yet | Nothing builds until Task 1 provisioning | Explicit Task 1 prerequisite list in README; install steps documented there |
| R8 | compileSdk/targetSdk 37 availability | Build config | **RESOLVED in Task 1:** `platforms;android-37.0` installs cleanly, but Compose UI 1.13.1 requires compiling against ≥ 37.1 — `platforms;android-37.2` installed and `compileSdkMinor = 2` set (AGP 9 DSL); build verified. No fallback to 36 needed. |
| R9 | **Compose 1.13.x line declares minSdk 24** (AAR-verified; same for Navigation 2.10.2, DataStore 1.3.0, Biometric 1.4.0, Vico 3.4.0) — conflicted with the plan's original minSdk 23 requirement | ~~Stack selection and Task 1 blocked~~ | **RESOLVED — D1 approved 2026-12-05: Option A (Stack A, minSdk 24).** Plan updated to API 24 consistently; Task 1 implements Stack A and verifies the actual build. |
| R10 | ~~Stack B pinned versions~~ **MOOT — Stack B rejected by D1** | None under Stack A | Keep the §2.4 AAR-manifest gate for every future dependency bump; scheduled review at Task 9 (renumbered 2026-12-10) |
| R11 | KGP alignment via compose/serialization plugin declarations (documented AGP 9 built-in-Kotlin mechanism) not build-tested on this host | Build configuration risk | **RESOLVED in Task 1 (2026-12-05):** the mechanism works as documented — `assembleDebug` compiles Kotlin 2.5.0 sources with type-safe navigation routes (serialization plugin) on AGP 9.5.3. |

---

## 18. User decisions — ALL RESOLVED (approved 2026-12-05 per `LIFTLOG_APPROVAL_AND_TASK1_PROMPT.md`)

1. **D1 — Minimum SDK: ✅ RESOLVED — Option A, minSdk 24 (Android 7.0).** Stack A (§2.3) is the selected, approved stack; Stack B is rejected. API 23 is not targeted. Android 12 must work. Task 1 still verifies the actual build of the selected combination.
2. **D2 — Architecture approval: ✅ APPROVED** — the corrected, review-audited version of this document (not earlier drafts), subject to the clarifications and build-verification requirements in the approval document.
3. **D3 — `applicationId`: ✅ `com.liftlog.app`** (namespace likewise).
4. **D4 — Backup KDF: ✅ APPROVED** — Argon2id t=3, m=64 MiB, p=1 with reader ceilings m ≤ 256 MiB, t ≤ 10, p ≤ 4 (§11.6), and the documented format/versioning rules. Changing cryptographic parameters or format semantics requires documented compatibility impact and fresh approval.
5. **D5 — App-lock policy: ✅ APPROVED** — device-authentication-only (§10): supported biometrics and/or Android device credential; **no separate LiftLog PIN**; availability re-checked per prompt; if neither a supported biometric nor a device credential exists, app lock is unavailable/disabled and access is never blocked; database encryption stays enabled independently of app lock.

Engineering items (no user input needed; tracked as risks): KSP 2.3.15 × KGP 2.5.0 × AGP 9.5.3 build verification (R1/R11); compileSdk 37 platform availability (R8); dependency-resolution hygiene check (R5); minimum-API emulator strategy (§16.2, now API 24).

Everything else in this document is an engineering decision recorded here with rationale; none requires user input unless it later conflicts with a product requirement (then the plan wins and the conflict is escalated, per plan §15).

---

## 19. Change history

| Date | Change |
|---|---|
| 2026-12-05 | Initial DRAFT created for Task 0. Dependency versions verified against Maven repository metadata and official docs; environment inspected (no JDK/Android SDK installed); open items listed in §18. |
| 2026-12-05 (audit 02:51–04:30 UTC = 2026-12-04 18:51–20:30 US Pacific) | Full architecture review per `LIFTLOG_ARCHITECTURE_REVIEW_PROMPT.md`; every technical claim re-verified against primary sources, including direct AAR-manifest inspection. Corrections: (1) **found Compose UI 1.13.x, Navigation 2.10.x, DataStore 1.3.0, Biometric 1.4.0, and Vico 3.4.0 all require minSdk 24** — conflicts with the plan's minSdk 23; documented two candidate stacks (§2.3) and escalated as decision D1 (§18). (2) Replaced the unverified "Kotlin 2.5.0 + TBD KSP" pairing with the AGP 9 built-in-Kotlin mechanism: KGP 2.5.0 aligned via compose/serialization plugin declarations, KSP 2.3.15 (version-independent), build-verification flagged for Task 1 (R1/R11). (3) Charts: switched from Vico `compose-m3` to the `compose-android` core artifact (avoids a parallel JetBrains CMP Material3 dependency); version follows D1 (3.4.0 Stack A / 3.2.3 Stack B). (4) Biometric: 1.4.0 found to be minSdk 24; 1.1.0 (minSdk 14) verified for Stack B; platform-API fallback and anti-lock-out policy documented (§10). (5) Crypto: switched to `bcprov-jdk15to18:1.87` (safer bytecode target for API 23); `Argon2BytesGenerator` / `ARGON2_id` confirmed in bc-java source; added reader-side KDF parameter ceilings, passphrase-normalization rules, and BC DoS-property configuration (§11.6). (6) SQLCipher 4.21.0 fully verified from the artifact (minSdk 23, all four native ABIs present); Room 2.8.5 verified (minSdk 23, KSP recommended, both SQLCipher integration paths available in 2.8.x). (7) androidx.sqlite pinned to 2.7.0 (the SQLCipher README's documented pairing). |
| 2026-12-05 | **APPROVED by the product owner** per `LIFTLOG_APPROVAL_AND_TASK1_PROMPT.md` (D2). Decisions recorded: **D1 = Option A (minSdk 24, Stack A selected; Stack B rejected — §2.3)**; **D3 = `com.liftlog.app` (§3)**; **D4 = Argon2id t=3/m=64 MiB/p=1 + reader ceilings approved as documented (§11.1/§11.6)**; **D5 = device-authentication-only app lock, no LiftLog PIN (§10)**. MinSdk references updated to API 24 throughout (§1, §2.1, §2.3/§2.4, §4.2, §16.2, §18); risks R5/R9/R10 resolved or mooted, R6 retargeted to API 24. Task 1 authorized (foundation + design system only); all ⚠️ unverified items still require actual build verification in Task 1/2. `LIFTLOG_PROJECT_PLAN.md` updated in the same change (header, §4.1, Tasks 1/2, §27 decision log, §28, §29, §31). |
| 2026-12-05 | **Task 1 implemented and build-verified** (foundation + design system; §16.3 command statuses updated; §1 environment baseline provisioned). Findings that refine this document: (1) **AGP 9 built-in-Kotlin mechanism confirmed** — AGP 9.5.3 + Gradle wrapper 9.6.0 + JDK 17.0.21.1 + KGP aligned to 2.5.0 via compose/serialization plugin declarations compiles and packages successfully (R2/R11 resolved; R1 remains open for KSP until Task 2, its first consumer). (2) **compileSdk 37 alone is insufficient**: Compose UI 1.13.1 (BOM 2026.12.00) requires compiling against ≥ 37.1; `platforms;android-37.2` installed and AGP 9's `compileSdkMinor = 2` DSL used (R8 resolved; §2.1 updated). targetSdk stays 37; minSdk stays 24. (3) **Documented Task 1 dependency additions**: `androidx.compose.material:material-icons-extended` (BOM-managed; plan §3.2 requires meaningful icons from a maintained icon set) and test-only `junit:4.13.2` (Task 1's unit-test acceptance criterion; full test stack still resolves at Task 2). (4) **API notes from the verified build**: lifecycle 2.11.1's `collectAsStateWithLifecycle` requires an explicit initial value + `LifecycleOwner`/`Lifecycle` (no-arg overload absent); `Modifier.minimumInteractiveComponentSize` did not resolve in Compose 1.13.1 (48dp touch targets enforced via `heightIn(min = 48.dp)` instead); `Icons.Filled.ShowChart` is deprecated in favor of `Icons.AutoMirrored.Filled.ShowChart`. (5) **Device verification**: API 31 (Android 12) and API 24 arm64 emulators installed/launched the debug APK — navigation shell renders, 0 fatal exceptions, DataStore theme preference persisted across restart/reinstall; R6's minimum-SDK image concern resolved (official ARM64 API-24 image exists). (6) **New plan known issue KI-6**: approved Modern light secondary-text token `#737970` measures 4.06:1 on `#F5F4F0` (< WCAG AA 4.5:1 for normal text); the palette is user-approved and was NOT changed — pending user decision (darken to ~`#6A7066` ≈ 4.6:1, or restrict to large text); guarded by `PaletteContrastTest` with a documented interim 4.0:1 threshold. |
| 2026-12-05 | **Task 2 implemented and verified — database and persistence foundation** (21:28 UTC = 13:28 US Pacific; per `LIFTLOG_TASK2_PROMPT.md`). Findings that refine this document: (1) **R1 resolved** — KSP 2.3.15 × KGP 2.5.0 × AGP 9.5.3 × Room 2.8.5 build-verified (all DAO impls + schema export generated; KI-2 closed); fallback ladder not needed. (2) **§5 schema implemented as designed** — 7 entities, v1 exported to `app/schemas/com.liftlog.app.data.db.LiftLogDatabase/1.json` (committed); `workout_sessions.routine_id` confirmed FK-free (provenance-only) in the exported DDL; all §5.3 indexes present; `UNIQUE(routine_id, exercise_order)` intentionally absent. (3) **§5.3 CHECK-constraint limitation (KI-7)** — Room's annotation DSL cannot express SQLite CHECK constraints (verified against Room 2.8.5 sources); invariants enforced at the repository validation boundary (`data/repo/Validation.kt`, pure + 13 JVM tests) — the only sanctioned write path per §3; target ranges tightened to both-or-neither (§8.1 exact-pair buckets); DB-level CHECKs remain available via a future non-destructive table-recreation migration. Recorded in plan §27 decision log; flagged for user awareness. (4) **§9 encryption verified end-to-end** — `SupportOpenHelperFactory` path with `androidx.sqlite:2.7.0` and explicit `System.loadLibrary("sqlcipher")` (official README requirement); §9.3 obligations all pass on API 24 + API 31 (plaintext-header refusal, wrap round-trip, no-plaintext-on-disk, KEY_LOST/DB_UNREADABLE RecoveryRequired with file preservation). Wrapped-key file layout fixed as `[version=1][12-byte IV][ct‖tag]` (atomic writes). Keystore generation must use `KeyGenerator.getInstance("AES", "AndroidKeyStore")` (algorithm + provider). Database opened lazily by `AppContainer` — RecoveryRequired can never crash startup; UI surfacing deferred to Task 7 territory. (5) **R3 mitigated** — SQLCipher 4.21.0 exercised by the full instrumentation suite (24/24 on each of API 24/API 31). (6) **Test stack finalized** — coroutines-test 1.11.0 + androidx.test runner/core 1.7.0 + ext-junit 1.3.0 (AAR minSdk 21); Turbine/MockK not needed (plan §27). (7) **Seeding deferred to Task 3** per §5.4/§5.5 (list frozen there; v1 ships schema-only). KI-6 deliberately untouched this task. |
| 2026-12-06 | **Task 3 implemented and verified — exercise library and workout routines** (05:50 UTC = 2026-12-05 21:50 US Pacific; per `LIFTLOG_TASK3_PROMPT.md`). Findings that refine this document: (1) **§5.4/§5.5 seeding implemented WITHOUT a schema-version bump** — schema stays v1 (no re-export; no schema change): the frozen catalog (53 exercises, all ten §6.1 categories, every named §6.1 example) lives in `data/db/SeedExercises.kt` with fixed UUID literals and `CATALOG_FROZEN_AT` = 2026-12-05T00:00:00Z; seeding is an idempotent `INSERT OR IGNORE` (`ExerciseDao.insertIfAbsent` via `ExerciseRepository.ensureCatalogSeeded()`, guarded by an `AtomicBoolean` per process) invoked when a feature first needs the catalog — it populates already-created v1 development databases (Task 2's DB never sees `onCreate` again), never overwrites user renames/archived state/custom exercises, and restores externally-removed built-in rows. This **supersedes the §5.4 "seed inside Migration v1" option** (a 1→1 migration cannot exist). Future catalog additions get NEW fixed UUIDs; catalog renames are user-level library edits, never applied by re-seeding. (2) **§5.3 validation boundary extended** — `Validation.requireExercise` now enforces exercise-type↔weight-convention consistency (WEIGHTED/BODYWEIGHT_PLUS_LOAD → PER_ITEM or COMBINED_TOTAL; BODYWEIGHT_ONLY/REP_ONLY/TIMED → NONE); the exercise editor derives its convention options from the selected type, making an inconsistent combination unreachable through the UI. (3) **§5.2/§6.3 routine persistence is transactional** — `RoutineRepository.createRoutineWithExercises` / `saveRoutineWithExercises` (metadata + full slot replacement atomically) / `duplicateRoutine` (new routine + fresh slot UUIDs, copied order/defaults, one `withTransaction`); multi-row failures roll back completely (proven by an unknown-exercise FK rollback test). (4) **§16 UI tests introduced as designed** — `androidx.compose.ui:ui-test-junit4` (BOM-managed → ui-test 1.13.1; AGP 9's androidTest configuration does not inherit the implementation-level BOM platform constraint, so it is re-declared explicitly); test isolation via `AppContainer` test-only `databaseName`/`keyProviderOverride` params + `LiftLogApp.replaceContainerForTesting` (internal — androidTest friend compilation only); each UI test class swaps in a `TestDatabaseHarness` container in `@BeforeClass` before the activity-launching rule, so UI tests never open the production database. `ui-test-manifest` deliberately NOT added (only the exported launcher activity exists). (5) **API 24 UI constraints discovered by the instrumentation suite** (all addressed): LazyColumn rows below the fold are not composed — test assertions go through search/category filters first and production flows tolerate the same viewport limits; `ModalBottomSheet` content taller than the sheet viewport clips its bottom on small screens — the slot-defaults sheet is internally scrollable (`verticalScroll` + bounded height) so every control stays reachable; injected text can be dropped by transient IME/sheet-animation races — tests use a verified, retrying field-set helper. (6) **§4.2 navigation extended** with type-safe sub-destinations (exercise library/editor; routine create/edit) without disturbing the five-tab shell — the selected tab stays derived from the back-stack destination; create→edit replacement uses `popUpTo`, duplicate pushes the copy's editor. (7) **Built-in management rules** — built-ins are rename + archive-only (catalog-owned category/type/convention shown read-only); TIMED exists as catalog data but is not user-selectable for custom exercises (later enhancement, plan §6.2); exercises are never deleted. KI-6 deliberately untouched. Verification: 37/37 JVM + **50/50 instrumentation on EACH of API 24/API 31** + production-app smoke on both emulators (catalog seeding, routine creation, force-stop/relaunch persistence, idempotent reseed, 0 fatal exceptions); emulators shut down after. |
| 2026-12-06 | **Task 4 implemented and verified — active workout and set logging** (01:30 UTC = 2026-12-05 17:30 US Pacific; per `LIFTLOG_TASK4_PROMPT.md`). Full record in **§7.5**; findings that refine this document: (1) **the v1 schema was sufficient** — no migration, no new columns, no schema re-export; §7.1–§7.4 are implemented entirely on the existing `workout_sessions` / `session_exercises` / `set_entries` tables. (2) **§7.2 resume policy resolved to exactly one in-progress session** — starting a workout while one is unfinished is refused with an explicit resume/finish prompt rather than offering a silent second active session (two active sessions would make "resume the unfinished one" ambiguous and orphan data); the existing session is never deleted or completed on the user's behalf. (3) **§7.2 previous-session copy semantics fixed** — order, set structure, weight, target range, and warm-up flag carry over as suggestions; actual reps, RIR, and completion never do (a carried-forward rep count would assert today's performance). (4) **§7.3 autosave needed write serialization** — every field edit is a read-modify-write of one set row, so the ViewModel serializes writes through a single `Mutex`; without it, two simultaneous commits (target range + RIR from the details sheet) lost an update in testing. Debounced input (450 ms) plus IME-action commits, and unparsable values are never written. (5) **§5.3 validation extended** — session name non-blank, `started_at` positive, plus new ordering invariants (`requireSessionExerciseOrdering`, `requireSetOrdering`: normalized 1..n permutations) applied by the reorder/bulk primitives. (6) **§5.4 seeding extended to the workout path** — the active-workout screen calls `ensureCatalogSeeded()` on load, because a fresh install that never opened the exercise library would otherwise offer an empty picker mid-workout (found by the production smoke). (7) **§7.4 new-record review stays deferred to Task 6** — `RecordsAnalyzer` does not exist yet; the summary reports duration and completed/incomplete set counts only. (8) **§6.2/§5.1 unit boundary** — no kg/lb preference exists, so kilograms are stored and displayed with no conversion (plan KI-8); TIMED exercises are selectable but not value-loggable because the schema has no duration column (plan KI-9). (9) **Exercise picker shared** — extracted from the routine editor to `ui/components/ExercisePickerSheet.kt` so both screens render one picker. Verification: 53/53 JVM + **75/75 instrumentation on EACH of API 24/API 31** + adb-driven production smoke on both emulators including a real `am force-stop` / relaunch mid-workout (values, warm-up, completion, and finished state all survive; 0 fatal exceptions); emulators shut down after. |
| 2026-12-06 | **Task 4 corrective review implemented and verified** (per `LIFTLOG_TASK4_CORRECTIVE_REVIEW_PROMPT.md`; Task 4 scope only — Task 5 not started). Full record in **§7.6**; findings that refine this document: (1) **§7.3 reorder durability made real** — `replaceSessionExercises` updates retained rows in place (Room 2.8.5 `@Upsert` = INSERT-then-UPDATE-on-PK-conflict, verified in the generated `SessionDao_Impl`, never a DELETE), so the `set_entries` CASCADE no longer destroys logged sets on a reorder; ownership validation rejects cross-session row ids, exercise reassignment of retained rows, and unknown add exercises before any write; only omitted rows are deleted, all in one transaction. (2) **§7.4 finish is flush-first** — completion is refused while any buffer holds uncommittable text (inline errors, buffer kept until corrected/cleared, never silently discarded), and every buffer is written through under the write mutex before `completed_at` is set; pending debounced jobs are cancelled, so leaving the screen can no longer drop a last edit, and the mutex is never held while waiting on jobs that need it. (3) **§7.2 one-active-workout is transactional** — all three start paths check-and-insert in one serialized transaction; the loser of a race receives the typed `ActiveSessionConflictException`; the UI adds an `isStarting` in-flight guard (double-tap protection) and routes the conflict into the existing resume/finish dialog. (4) **Two latent autosave defects fixed** — in-flight note buffers now survive reloads like set-field buffers (a reload previously reset unsaved notes and the note's own commit then persisted the reset), and in-place refreshes no longer swap in the loading state (the flash + scroll reset + node-less window also made two pre-existing UI tests flaky under full-suite load). (5) **Schema untouched** — still version 1, no migration, `app/schemas` unchanged; SQLCipher/Keystore behavior unchanged. Verification: 53/53 JVM + **86/86 instrumentation on EACH of API 24/API 31** (fresh cold-booted emulators, final sources) + adb-driven production smoke on both emulators (two-exercise workout, reorder without set-data loss, type-then-immediately-finish persisted through completion/leaving/re-opening, rapid double-tap start with refusal dialog + resume/finish/fresh-start lifecycle; 0 fatal exceptions). |
| 2026-12-07 | **Task 5 implemented and verified — history, historical editing (KI-10), bodyweight, and real Home summaries** (08:46 UTC = 2026-12-07 00:46 US Pacific; per `LIFTLOG_TASK5_PROMPT.md`; Task 5 scope only — Task 6 not started). Full record in **§7.7**; findings that refine this document: (1) **the v1 schema was sufficient again** — no migration, no new columns, `app/schemas` untouched; history, detail, editing, deletion, bodyweight, and Home summaries all run on the existing tables. (2) **History rows are summary projections, never full trees** — `observeCompletedSessionSummaries` projects session columns plus exercise/completed-set/total-set counts as correlated SQL subqueries, newest `completed_at` first with a deterministic `session_id ASC` tie-break; the reactive flow means the list self-updates after finish/edit/delete with no manual refresh. (3) **editing a completed session goes through a new repository boundary, `SessionRepository.saveCompletedSession`** — the stored row supplies `session_id`, `started_at`, `completed_at`, `routine_id`, `routine_name_snapshot`, and `created_at`, so an edit can never reopen the session, move timestamps, or re-point provenance; the method refuses unfinished/missing sessions. The new `EditCompletedWorkoutDestination` route maps to the **History** tab (never the Train tab), renders the Task 4 editor over the completed session, states the autosave model, and replaces Finish with an explicit Done. (4) **deletion uses the established FK/CASCADE contract** — confirmation names the workout and states permanence; only the session and its owned rows go; a missing session is a safe no-op; routines/other sessions/library untouched (proven by the deletion-scoping instrumentation tests). (5) **bodyweight analytics are timestamp-ordered, never insertion-ordered** — latest/previous come from a two-row query by `measured_at` with a `measurement_id ASC` tie-break mirrored exactly by the pure `BodyweightAnalytics`; fewer than two measurements yield "first measurement" — the difference is unavailable, never a fake zero; irregular timestamps stay at millisecond precision. `Validation.requireBodyweight` now requires a positive finite weight and positive `measured_at`. (6) **local↔UTC conversion uses `java.util.Calendar`** (the standard API at minSdk 24; `java.time` would need API 26/desugaring) with documented, unit-tested DST behavior: spring-forward gap resolves forward by the gap; fall-back overlap resolves to the second (standard-time) occurrence; invalid calendar dates are rejected, never rolled over. (7) **Home is now real** — two reactive queries (newest completed-session summary, newest two measurements) replace the demo cards; no weekly dashboard/records/chart previews (Tasks 6/7). (8) **two Compose UI-test lessons recorded in the shared helpers** — a `testTag` on text inside a clickable row is absorbed by the merged semantics tree (tests target the row-level tag), and `setFieldText` now waits for the field node to be composed before typing (a cold first test's top bar composes before the scrollable content, which had burned the old retry budget instantly). Verification: 70/70 JVM + **113/113 instrumentation on EACH of API 24/API 31** (fresh cold-booted emulators, final sources) + lint clean + adb-driven production smoke on both emulators — full §9 checklist: multi-session History ordering (newest `completed_at` first, deterministic tie-break); edit from History persisted through force-stop/relaunch; two sessions from one routine where editing the newer leaves the older session and the routine's own defaults untouched; delete-with-confirmation scoping (cancel writes nothing; delete removes only the named session); bodyweight entered non-chronologically with irregular timestamps — latest/previous/difference correct, edit and delete of the latest recalculate, single measurement falls back to “first measurement”; Home summaries plus tap-through navigation to the session detail; an unfinished workout absent from History and resumable from Train; 0 fatal exceptions). |
| 2026-12-07 | **Task 5 corrective pass implemented and verified — historical edits flush before exit** (19:37 UTC = 11:37 US Pacific; Task 5 scope only — Task 6 not started). Full record in **§7.8**; findings that refine this document: (1) **§7.3's "state is durable before navigation away" is now enforced on every exit path** — the editor's Done (completed-session and summary), the top-bar back, and the system/gesture back all route through `ActiveWorkoutViewModel.requestExit`, which reuses the finish flow's validation (`collectInvalidBuffers`) and flush (`flushAllBuffers` under the write mutex): pending debounced jobs are cancelled, every buffer is written before the navigation runs, completed-session writes go through the `saveCompletedSession` frozen-identity boundary, and invalid text or a failed write keeps the user in the editor with the text intact (retryable exit, synchronous double-tap guard, immediate exit when nothing has loaded). Previously every exit popped the route immediately — the cleared ViewModel cancelled the pending 450 ms commits, silently discarding the last edits of a historical edit session. (2) **No bypassing route** — the system back is intercepted with `BackHandler` (the activity's `OnBackPressedDispatcher`), and the active-workout back uses the same gate. (3) **The gate's validation rules are a pure function** — `collectInvalidBuffers`/`InvalidBuffer` moved to top-level `internal` functions and `MAX_RIR` to `NumericInput.kt`, unit-tested in JVM (`ExitValidationTest`); navigation/flush behavior is proven by instrumentation (`Task5CorrectiveUiTest`), matching the §7.6 pattern (no JVM seam exists for AndroidViewModels in this project). (4) **Schema untouched** — still version 1, no migration, `app/schemas` unchanged. Verification: 77/77 JVM + **119/119 instrumentation on EACH of API 24/API 31** (fresh cold-booted emulators, final sources) + lint clean + adb-driven production smoke on both emulators (immediate Done/Back after editing values and notes persisted through leaving and force-stop/relaunch with identity/timestamps/provenance frozen; invalid input blocked the exit with the buffer retained and unblocked on correction; 0 fatal exceptions). |
| 2026-12-08 | **Task 5 corrective follow-up implemented and verified — the editor is locked while the exit flush is in flight** (00:09 UTC = 2026-12-07 16:09 US Pacific; Task 5 scope only — Task 6 not started). Full record in **§7.9**; findings that refine this document: (1) **§7.3's exit gate now locks the editor for the duration of the flush, in two layers** — the screen disables every editor control while `isExiting` is set (`editable = !state.isExiting`), and the ViewModel guards all 24 input/mutation callbacks (`isEditorLocked`) plus `finish()` as a second line of defense; previously an edit landing mid-flush scheduled a new debounce job that the flush-then-navigate sequence cancelled when the route popped (silent data loss, one window later than §7.8's fix). Exit routes stay enabled (re-entry is idempotent behind the synchronous guard); a failed flush restores editability with the entered text intact. (2) **Deterministic test seams** — a test-only `writeMutex.tryLock()` seam holds the flush suspended mid-flight (kotlinx Mutex has no thread affinity); a debug-only host activity (`app/src/debug`) hosts the Compose rule (MainActivity cannot — it sets content in `onCreate`); UI tests latch on ViewModel state, not snackbars. (3) **New plan KI-11 (open)** — the consume-then-show snackbar `LaunchedEffect` pattern (Task 4, commit `1e04b4a`) cancels the suspended `showSnackbar` on consume (material3 1.5.0 removal semantics verified from sources), so save-error and one-shot messages are effectively invisible; recorded, **not fixed** — outside the authorized scope; fix options in plan §29. (4) **Schema untouched** — still version 1, no migration, `app/schemas` unchanged. Verification: 77/77 JVM + **122/122 instrumentation on EACH of API 24/API 31** (fresh cold-booted emulators, final sources) + lint clean + adb-driven production smoke on both emulators (immediate-Back edit persisted through resume with fields enabled; completed-edit through Done persisted with frozen timestamps; force-stop/relaunch intact; 0 fatal exceptions). |
| 2026-12-08 | **Task 5 final polish implemented and verified — transient overlays dismissed at the exit boundary, and KI-11 resolved** (22:35 UTC = 14:35 US Pacific; Task 5 scope only — Task 6 not started). Full record in **§7.10**; findings that refine this document: (1) **the exit gate now also dismisses every transient overlay** — the exercise picker, set-details sheet, and remove-exercise/remove-set confirmations close the moment `isExiting` becomes true; previously an open overlay could survive the gate while the flush ran and the route popped underneath it. (2) **KI-11 resolved — one-shot messages moved off the consume-before-display latch** — `ActiveWorkoutViewModel` now buffers them in a `Channel<String>(Channel.UNLIMITED)` exposed as a flow and presented by ONE screen-level collector; the `message`/`saveErrorMessage` state fields and their consume functions are gone, so a message can no longer be swallowed by a cancelled `showSnackbar` (§7.9's finding), events queue in order, and nothing replays after navigation (channel cancelled in `onCleared`). The §7.8/§7.9 exit-flush gate is unchanged; `TrainViewModel`'s separate message pattern was not in scope and is untouched. (3) **Test-harness finding** — an on-screen snackbar intercepts Compose test click dispatch even for enabled buttons; post-snackbar clicks now wait with `awaitCondition` until the snackbar text is absent (production unaffected: buttons sit physically above the snackbar bounds). Four pre-existing UI tests whose clicks landed behind a queued snackbar were corrected with this pattern; new `Task5SnackbarUiTest` (4 tests) and `Task5OverlayExitUiTest` (5 tests) cover the two fixes. (4) **Schema untouched** — still version 1, no migration, `app/schemas` unchanged. Verification: 77/77 JVM + **131/131 instrumentation on EACH of API 24/API 31** (fresh cold-booted emulators, final sources) + lint clean (0 errors) + adb-driven production smoke on both emulators (invalid weight blocked the exit with the KI-11 snackbar and the inline error visible in production; corrected value persisted through resume; finish showed the "Workout finished" snackbar with the honest summary; 0 fatal exceptions); emulators shut down after. |
| 2026-12-09 | **Task 5 final corrective pass implemented and verified — the workout snackbar event stream is lifecycle-aware** (01:37 UTC = 2026-12-08 17:37 US Pacific; Task 5 scope only — Task 6 not started). Full record in **§7.11**; findings that refine this document: (1) **§7.10's event channel outlived the screen — closed** — the single NavHost keeps the Workout ViewModel on the back stack when the user switches tabs, and the unlimited `Channel` buffered every message emitted in that window (no collector) and could resurface them on return. The stream is now a `MutableSharedFlow(replay = 0, extraBufferCapacity = 8, BufferOverflow.SUSPEND)`: with no active subscriber an emission is not retained, so events emitted while the screen is inactive are discarded permanently, while ordinary bursts queue in order and an over-capacity burst suspends the producer instead of silently dropping; delivery is suspending `emit()` (never `tryEmit`), launched in `viewModelScope` on the plain-callback `finish`/`requestExit` gate paths. (2) **Collection is lifecycle-aware** — `ActiveWorkoutScreen` collects inside `repeatOnLifecycle(Lifecycle.State.STARTED)` via the existing `LocalLifecycleOwner`: collection stops below STARTED (an in-flight presentation is cancelled with it) and resumes on return; the single collector and single snackbar host are retained. (3) **Obsolete seams removed** — `hasPendingSnackbarEvent()`, the `onCleared()` channel cleanup, and the `ExperimentalCoroutinesApi` opt-in; `Task5ExitLockViewModelTest` proves the no-error-path property with the DB snapshot + no-write window instead. (4) **Schema untouched** — still version 1, no migration, `app/schemas` unchanged. New `Task5SnackbarLifecycleTest` (4 regression tests: discard while inactive, ordered buffering under a busy collector, over-capacity burst backpressure, lifecycle stop/resume with no replay — tests A/B on `Dispatchers.Main` collectors, test C driving a real `LifecycleRegistry` via the `currentState` setter and asserting actual presentation). Verification: 77/77 JVM + **135/135 instrumentation on EACH of API 24/API 31** (final sources) + lint clean (0 errors) + adb-driven production smoke on both emulators (8/8 checks each — inline error + blocked-exit gate snackbar, correction through resume, stale-message guard with finish + tab-switch + BACK return, clean finish; 0 fatal exceptions); emulators shut down after. |
| 2026-12-09 | **Task 6 implemented and verified — analytics and charts, records + estimated 1RM, date filters, and the kg/lb preference (KI-8 resolved)** (06:30 UTC = 2026-12-08 23:30 US Pacific; Task 6 scope only — Tasks 7–8 not started). Full record in **§7.12**; findings that refine this document: (1) **the v1 schema was sufficient a third time** — no migration, no new columns, `app/schemas` untouched; §8's exact aggregation/PR/1RM/filters rules and §8.3's bodyweight analytics are now implemented as pure, JVM-tested code (`ChartAggregator`, `RecordsAnalyzer`, `DateRangeFilter`, `BodyweightAnalytics.periodChangeKg`) over read-only SQL-boundary projections (`AnalyticsDao`/`RoomAnalyticsRepository`). (2) **No persisted PR/1RM table** — everything is recalculated on demand from the authoritative set rows; the Epley estimate is always labelled. (3) **Vico `compose-android` 3.4.0 verified against the real artifact** — minSdk 24 manifest; the `org.jetbrains.compose.*` dependencies are empty redirect shells aliasing AndroidX Compose (**no second theming stack**; the Compose BOM still wins); API surface confirmed via `javap`; colors come only from LiftLog tokens; the `CartesianChartModelProducer` is created once and updated via re-run transactions (re-creation per recomposition violates the library contract — found by the new UI tests). (4) **Canvas-drawn charts are not in the semantics tree** — the selected point is mirrored into a text card and the tooltip content lives in pure functions (`tooltipForPoint`/`bodyweightTooltip`); the legend stays visible in the all-hidden state so a hidden series can never become unreachable. (5) **KI-8 resolved at the UI boundary only** (§5.1's rule) — one shared tested conversion (`domain/model/WeightUnits.kt`), persisted DataStore preference (default KG), real Settings control; every weight-bearing surface displays and parses in the selected unit while canonical kg storage stays unrounded and is never rewritten by a unit switch. (6) **The optional 7-day rolling average is deliberately deferred** (§8.3's rule stays the design of record). (7) **Two non-chart fixes** — suspend DB reads hoisted out of `MutableStateFlow.update` in `ActiveWorkoutViewModel.load` (CAS-retry re-ran queries; cancellation surfaced uncaught executor errors), and manually constructed test ViewModels are now released (`ManualViewModelRegistry` + `@After`) because orphaned `viewModelScope` coroutines queried cleaned-up harness databases and poisoned later test classes. Verification: 127/127 JVM + **150/150 instrumentation on EACH of API 24/API 31** (incl. a 1,200-session synthetic-history performance test) + lint 0 errors + adb-driven production smoke on both emulators (workout → chart/records/1RM; date filters; bodyweight chart; kg → lb → kg with storage unchanged; 0 fatal exceptions); emulators left running for review. |
| 2026-12-09 | **Task 6 final corrective pass implemented and verified — the pending workout-weight lifecycle is race-safe** (20:35 UTC; Task 6 scope only — Tasks 7–8 not started). Full record in **§7.13**; the corrective review of the unit-transition fix (`a3ec628`) found that `ActiveWorkoutViewModel.pendingWeightKg` never retired an entry after a successful commit, so a stale canonical value could override a newer weight written through the stepper or a later flush. Findings that refine this document: (1) **an entry now represents only a genuinely uncommitted edit** — `PendingWeightEdit(version, canonicalKg)` carries a monotonic edit identity, a successful text commit retires only its own entry (an older commit can never clear a newer edit's value), and `persistRow` reports success so a failed commit keeps the edit; (2) **the stepper consumes the buffer** — it cancels the set's debounced text job, retires the pending entry on a successful write (`mutateSet`'s `onWritten` hook, under the same `writeMutex`), and re-renders the buffer from the value just persisted; unit and buffer text are read under the mutex, preserving the transition invariant; non-weight mutations leave pending entries alone; (3) **a successful finish/exit flush clears the map**, a failed flush keeps it for an exact retry; empty/invalid buffer behavior and the original kg/lb corrective behavior are unchanged; (4) **schema untouched** — still version 1, no migration, `app/schemas` unchanged. New `Task6PendingWeightLifecycleTest` (6 regression tests) + a read-only `pendingWeightKgForTesting()` seam. Verification: 127/127 JVM + **164/164 instrumentation on EACH of API 24/API 31** + lint 0 errors + adb-driven production smoke 11/11 checks on each emulator (committed text + stepper survives kg→lb as "181.88 lb", finish/safe-exit/historical-edit retain the stepper value, "82.5 kg" through the full round trip; 0 fatal exceptions); three smoke-script bugs fixed before the final run (documented in §7.13). |
| 2026-12-10 | **Task 6 final corrective pass — defect 2 implemented and verified: stepper writes no longer consume newer text edits** (Task 6 scope only — Tasks 7–8 not started). Full record in **§7.14**. The review of §7.13 found that `adjustWeight`'s `onWritten` callback ran after `mutateSet`'s suspending repository work and UNCONDITIONALLY retired `pendingWeightKg[setId]` and overwrote the text buffer, so a newer valid edit entered while the stepper write was suspended was silently lost. Findings that refine this document: (1) **the stepper consumes only the edit identity it started with** — the identity is captured synchronously before any suspension (absence = the `-1` sentinel, distinguishable from a fresh entry created mid-flight), and `onWritten` retires/rewrites ONLY when no newer identity is present (`current > captured` ⇔ a newer edit arrived; versions are monotonic); the newer edit keeps its exact canonical kilograms and commits through its own debounce job or flush; a failed write never reaches `onWritten`; ordinary no-newer-edit stepper behavior is unchanged, and an entry retired mid-flight by its own succeeding commit is superseded (not treated as newer) so the buffer is always re-rendered; (2) **`load`'s preservation snapshot is now captured inside the write mutex, immediately before the merge** — the previous pre-read snapshot was stale by construction and could revert a stepper-refreshed buffer after the mutex handoff (a stale-value resurrection path into the finish/exit flush); (3) **no second synchronization mechanism** — the existing `writeMutex` + monotonic `PendingWeightEdit.version` do all the work, and the UI is never locked while a repository operation runs; (4) **schema untouched** — still version 1, no migration, `app/schemas` unchanged. New `Task6StepperRaceTest` (5 regression tests; discriminating power proven by temporarily reverting the guard — 3/5 fail against the pre-fix behavior). Verification: 127/127 JVM + **169/169 instrumentation on EACH of API 24/API 31** (final sources; all §7.12/§7.13 suites unchanged) + lint 0 errors + adb-driven production smoke **19/19 checks on each emulator** (text→stepper→newer-edit-during-persistence race converges on the newer value; kg→lb after the race; finish and safe-exit-after-race retain it; 0 fatal exceptions). First-run findings: the first API 31 run caught the pre-existing stale-preservation race (app defect, fixed here, §7.14); one unrelated `ExerciseLibraryUiTest` Compose timeout flaked once on the loaded emulator (passed on rerun and in every later full run). |
| 2026-12-10 | **Timed-exercise architecture PROPOSED (§20) — documentation-only planning update; no implementation, no schema change (schema remains version 1).** KI-9 resolution proposal recorded as a dedicated Task 7 milestone: a `measurement_mode` dimension (`REPS` / `DURATION` / `REPS_AND_DURATION`) decoupled from load handling, first-class duration columns on `exercises` / `routine_exercises` / `set_entries` via an additive Room **v1 → v2 migration** (preserving every existing record's meaning), set rows made self-describing via populated channel + copied targets so later exercise-config edits never reinterpret history, duration analytics mirroring §8.1/§8.2 per channel (never mixed; no 1RM for duration-only exercises), and a `.fitlog` **payload-schema `liftlog-backup-v2`** compatibility policy (§11.2 note, §20.6 — container/crypto unchanged, D4 untouched, v1 reads as NULL/`REPS`). Task renumbering: **7 = timed exercises, 8 = backup/restore/security/exports (formerly "Task 7"), 9 = final QA (formerly "Task 8")** — backup must snapshot the final data model (§17 dependency map updated; forward-looking "Task 7"/"Task 8" references in §4, §9.3, §12, §13, §16 updated; historical records left untouched). Awaiting product-owner approval (plan §24A; open decisions D-T7-1…D-T7-6, plan §28). No application code, entity, DAO, repository, schema export, test, Gradle, or UI file was changed. |
| 2026-12-10 | **Timed-exercise architecture CORRECTED after review (§20) — documentation-only correction pass; no implementation, no schema change (schema remains version 1).** Finding 1: the proposal no longer claims `exercise_type` "remains unchanged as the load-handling dimension" — the model now separates **three independent dimensions**: `measurement_mode` (`REPS`/`DURATION`/`REPS_AND_DURATION`), a new **`load_mode`** (`EXTERNAL_WEIGHT`/`BODYWEIGHT_PLUS_LOAD`/`BODYWEIGHT_ONLY`/`NO_EXTERNAL_LOAD`), and the existing `weight_convention` (now validated against `load_mode`); `exercise_type` is **deprecated as a legacy classification** — retained, never rewritten, every value mapped row-for-row (§20.2; rejected alternatives F1–F3 in plan §24A.3); weighted timed exercises are custom exercises, leaving the frozen-catalog rule untouched. Finding 2: a **`session_exercises.measurement_mode` snapshot** (copied at session-exercise creation, never updated by library edits) freezes the governing mode per session — covering empty/incomplete sets, mode changes after completion, historical edits, resumed workouts, and `REPS_AND_DURATION` (§20.4); validation of new AND historical sets keys on the snapshot, never the current library exercise; analytics route by stored channel only. Migration recalculated: **10 `ALTER TABLE` columns + 3 backfill UPDATEs** (§20.3), including backfill of the session snapshot (`DURATION` for existing sessions of TIMED catalog exercises, `REPS` otherwise); `MigrationTestHelper` fixtures specified. The actual-duration 1…86 400 s band is documented as an **engineering limit** with existing inline-error/exit-block surfacing. Task-sequence wording is consistently **proposed — awaits product-owner approval (D-T7-6)**. D-T7-1 (updated to cover the corrected model), D-T7-6, and KI-9 all remain **OPEN**. No application code, entity, DAO, repository, schema export, test, Gradle, or UI file was changed. |
| 2026-12-10 | **Timed-exercise architecture — final historical load-configuration snapshot review (§20) — documentation-only correction pass; no implementation, no schema change (schema remains version 1).** Finding 3: `session_exercises` now snapshots **all three** governing configuration fields — `measurement_mode` (as before) plus **`load_mode`** and **`weight_convention`** — each copied at session-exercise creation and never updated afterwards, so an exercise edit (e.g. `BODYWEIGHT_PLUS_LOAD` → `BODYWEIGHT_ONLY`, or `PER_ITEM` → `COMBINED_TOTAL`) can never reinterpret or invalidate a historical session (§20.4). The snapshots govern validation of new AND historical sets, whether external weight is permitted, interpretation of historical weight values and their convention, resuming unfinished sessions, and historical configuration display; the current exercise configuration applies only to newly created session exercises, and routine templates still resolve current configuration when a new workout is started; the `REPS_AND_DURATION` per-set channel rules stay keyed on the measurement snapshot alone. Migration recalculated: **12 `ALTER TABLE` operations + 5 backfill UPDATEs** (§20.3) — the three snapshot backfills run after the exercise-level backfills; existing sessions containing all five legacy `ExerciseType` values retain their original configuration; `MigrationTestHelper` fixtures updated. Analytics/validation explicitly distinguish current exercise configuration (future sessions), session-exercise snapshots (existing session behavior), and per-set stored values (analytics/historical records). D-T7-1, D-T7-6, and KI-9 remain **OPEN**. No application code, entity, DAO, repository, schema export, test, Gradle, or UI file was changed. |
| 2026-12-10 | **Timed-exercise architecture (§20) APPROVED by the product owner — documentation-only decision recording; still NOT implemented; schema remains version 1.** D-T7-1 approves the corrected §20 design exactly as specified: independent `measurement_mode` / `load_mode` / `weight_convention` dimensions (§20.2); `exercise_type` deprecated as a legacy classification, retained without rewriting; first-class duration fields instead of seconds in `actual_reps`; immutable `session_exercises` snapshots of all three configuration dimensions, copied at session-exercise creation (§20.4); the existing-session migration/backfill strategy and the additive Room v1 → v2 migration (12 new columns + 5 backfill UPDATEs, §20.3); historical validation and interpretation via the session snapshots; existing stored set values never rewritten or reinterpreted. D-T7-2: all three measurement modes ship in Task 7, including the `REPS_AND_DURATION` per-set channel-selection UI — not reduced to reps-only + duration-only. D-T7-3: DEFER — no running stopwatch in Task 7; numeric duration entry + steppers only. D-T7-4: built-in exercises stay frozen with respect to measurement/load configuration (rename + archive only under the existing rules); existing built-in `TIMED` exercises become duration-loggable through the migration mapping; weighted timed exercises are custom exercises. D-T7-6: milestone sequence 7 → 8 → 9 approved (sequence only — Tasks 8/9 NOT authorized). **D-T7-5 remains OPEN** — the `.fitlog` v2 payload policy (§20.6) is not approved or implemented here; it will be reviewed when Task 8 is considered for authorization. KI-9's proposed resolution is approved for implementation, but KI-9 remains OPEN until Task 7 is implemented and verified. Task 7 implementation remains unauthorized. No application code, entity, DAO, repository, schema export, test, Gradle, or UI file was changed. |

| 2026-12-10 | **Task 7 IMPLEMENTED AND VERIFIED — timed exercise support shipped exactly as approved in §20 (baseline `79fb737`; commits `891154a`/`eb6c8aa`/`1f8b661`/`3797998` + docs).** Findings that refine this document: (1) **the schema is now version 2** — `MIGRATION_1_2` implements §20.3 verbatim (12 `ALTER TABLE` + 5 backfill `UPDATE`s; the legacy `CASE` deliberately has **no `ELSE`** so an unexpected legacy value fails the migration loudly with a NOT NULL violation instead of guessing — `SchemaMigrationTest.unexpectedLegacyExerciseTypeAbortsTheMigrationInsteadOfGuessing` proves it); `app/schemas/.../2.json` committed and asserted by `RoomSchemaTest`; wired via `addMigrations` in `LiftLogDatabaseFactory`; `fallbackToDestructiveMigration` remains forbidden. (2) **the snapshots are real** — every session-exercise creation path (routine start, empty start, copy-from-previous, runtime add) copies the exercise's current `measurement_mode`/`load_mode`/`weight_convention` into the `session_exercises` row; retained rows during reorder/bulk updates keep their stored snapshots; `Validation.requireSetEntryForSnapshot` + the `load_mode ↔ weight_convention` pair rule enforce §20.4 at the repository boundary, keyed exclusively on the snapshots. (3) **duration is first-class** — integer seconds end to end (`m:ss` is display-only), 1…86 400 s band, all-or-nothing target ranges, duration buffers reuse the Task 4/5 debounce/flush/exit-gate machinery, and the finish/exit validation now includes duration buffers; no v1 row ever receives a synthesized duration. (4) **analytics are channel-separated by construction** — a separate `AnalyticsDao.getDurationChartRows` projection (`actual_duration_seconds IS NOT NULL`, no weight requirement), pure `DurationChartAggregator`/`DurationRecordsAnalyzer` (§20.5 rules incl. the tie representative), duration chart + record cards on the progression screen; no 1RM is computed from durations and rep analytics never read duration columns. (5) **Task 6 behavior preserved** — every Task 2–6 suite passes (fixture-construction updates only; no assertion changes). Verification: **148/148 JVM** + **186/186 instrumentation on EACH of API 24/API 31** (incl. `SchemaMigrationTest` on a representative all-five-legacy-types v1 fixture, `Task7WorkoutTest` 11, `Task7UiTest` 3) + lint 0 errors + adb production smokes 11/11 checks on each emulator (typed 38 s + stepper 43 s on catalog Plank, DURATION set shows no reps field, duration progression + longest-duration records, History detail shows 43 s, editor exposes the independent pickers; 0 fatal exceptions). **KI-9 resolved.** D-T7-5 stays OPEN; §20.6's payload policy remains a documented proposal — the Task 8 serialization handoff is recorded in plan §24A.8 (documentation only). |
| 2026-12-10 | **Task 7 FOLLOW-UP CORRECTIVE PASS implemented and verified — newer invalid and empty duration edits preserved** (baseline `eebff0c`; Task 7 follow-up scope only — Tasks 8/9 NOT started). Full record in **§7.15.1**; findings that refine this document: (1) **valid-entry-only identity tracking was insufficient** — the §7.15 stepper guard keyed on the `pendingDurationSeconds` entry's presence, but an empty/invalid text edit REMOVES the entry, so the stepper's callback read "entry absent" as "no newer edit arrived" and overwrote a newer invalid/empty buffer with its saved value (erasing input that must stay visible and block finish/exit, or an intentional clear). (2) **the all-edits per-set text-edit identity closes the gap** — `onDurationTextChange` advances `durationEditTextVersions` on EVERY duration text change (valid, invalid, or empty), kept separate from the valid-value map and never reset by an empty/invalid buffer, a successful commit, or a completing debounce job; `adjustDuration` captures it synchronously with the typed base and re-renders the buffer after its write only while the identity is EXACTLY unchanged (text equality is never the check). A newer edit — valid, invalid, or empty — keeps its buffer verbatim and commits via its own debounce job or the finish/exit flush; the identity map survives the flush (pruned only on structural removal/ViewModel discard) so a late callback can never overwrite after the flush either. Pre-stepper invalid buffers keep the existing stored-value-fallback behavior; failed writes still preserve text and pending state. (3) **finish/exit semantics verified** — a newer empty buffer flushes as `null`, a newer invalid buffer keeps blocking finish/exit until corrected or cleared, and correcting/clearing lets the normal flush complete. New `Task7DurationEditIdentityRaceTest` (5 instrumentation tests; snackbar-event post-stepper barrier, no sleep sampling); the existing `Task7DurationStepperRaceTest` (10 tests) is retained unchanged and passes. Verification: **148/148 JVM** + **201/201 instrumentation on EACH of API 24/API 31** + lint 0 errors (2 pre-existing dependency-version notices) + `assembleDebug` OK + install/launch smoke (0 fatal exceptions). Schema untouched (still version 2); Task 7 architectural decisions unchanged; KI-9 stays resolved; D-T7-5 stays OPEN. |
| 2026-12-10 | **Task 7 CORRECTIVE PASS implemented and verified — duration stepper data loss prevented** (baseline `7a28b40`; Task 7 corrective scope only — Tasks 8/9 NOT started). Full record in **§7.15**; findings that refine this document: (1) **the duration stepper's base is the user's valid typed buffer first** — the pre-fix transform preferred the persisted value over the entered text, so stepping a typed 45 s over a stored 30 s saved 35 instead of 50; the base order is now typed buffer → stored value → zero fallback with the unchanged 1…86 400 s bounds, and invalid/empty typed text is never silently accepted as a duration. (2) **a stale stepper write can no longer overwrite a newer edit** (the §7.14 defect-2 class, duration edition) — `onDurationTextChange` tracks a per-set pending duration edit with a monotonic identity (`pendingDurationSeconds`/`PendingDurationEdit`), `adjustDuration` captures the consumed identity AND the typed base synchronously before any suspension, and `onWritten` retires/re-renders only when no newer identity arrived; the typed base is deliberately captured at operation start rather than re-read in the transform (the weight stepper's live re-read would double-count a newer edit the stepper never consumed). Successful commits and the finish/exit flush retire their entries with the same identity rule; failed writes never discard a pending edit. No new synchronization mechanism; `writeMutex` + monotonic identity as in §7.13/§7.14. (3) **finish/exit guarantees unchanged in structure** — the exit-flush lock, job cancellation, and `collectInvalidBuffers` gate are untouched; the flush now also clears the pending duration map, and an older in-flight stepper write cannot replace a newer edit after the flush (same-mutex ordering as §7.14). New `Task7DurationStepperRaceTest` (10 instrumentation tests: typed-base increment/decrement, invalid-buffer fallback, newer-edit survival in both race variants, failed-write preservation + retry, finish/exit flush with and without an in-flight stepper write). Verification: **148/148 JVM** + **196/196 instrumentation on EACH of API 24/API 31** + lint 0 errors (2 pre-existing dependency-version warnings) + adb production smokes on each emulator (typed 45 s + immediate `+5` shows and persists 50; newer edit during the stepper's persistence window survives and is what exit/finish persists; finish/exit flush the latest pending duration and History shows it; 0 fatal exceptions). Schema untouched (still version 2); Task 7 architectural decisions unchanged; KI-9 stays resolved; D-T7-5 stays OPEN. |

| 2026-12-10 | **Task 8 planning pass — documentation-only design specification (baseline `4ebaaec`; Task 7 accepted; NO implementation, no schema change, no dependency added).** The complete Task 8 design is now decision-ready in this document: (§1) **container-header length correction** — the §11.1 field sizes sum to **42 bytes**, not the previously stated 40 (arithmetic error; the 12-byte nonce at offset 30 ends at 42); no `.fitlog` ever shipped, so zero compatibility impact — pending owner ratification as **D-T8-3**. (§2) **v1→v2 payload upgrade corrected** (§11.2.2): the earlier blanket "v1 reads as `measurementMode = REPS`" contradicted the shipped `MIGRATION_1_2` (TIMED → DURATION); the authoritative per-`exerciseType` mapping now applies to payload upgrades, with NULL duration fields for TIMED (never invented) and in-file snapshot derivation — full v2 field spec in §11.2.3 (millisecond ISO-8601 timestamps; strict decoding; built-in-exercise restore rules §11.2.4; portable-preferences scope with `appLockEnabled` excluded). (§3) Versioning made unambiguous (§11.2.1): the container `formatVersion` byte and the payload JSON `formatVersion` are distinct layers with an explicit reader/writer matrix; a future v3 payload keeps the container at `0x01`. (§4) Writer/reader pipelines finalized (§11.3/§11.4): staged private temp files, stream encrypt/decrypt, verify-by-re-read before success, 200 MB guard with memory analysis, full-restore and merge semantics (per-record UUID resolution proven safe; the single-active-workout invariant preserved; conflict report before apply). (§5) **Bouncy Castle DoS-property claims corrected and artifact-verified** (§2.2/§11.6, checked 2026-12-10 against the real `bcprov-jdk15to18-1.87.jar` from Maven Central): the builder enforces a memory ceiling via `org.bouncycastle.argon2.max_memory_exp` (default exponent 24, validated 3…30), but `max_passes`/`max_parallelism` are NOT enforced as configurable ceilings in 1.87 — LiftLog's own reader ceilings are the authoritative t/p guard. (§6) JSON/CSV export specification finalized for Task 7 fields (§12: six CSV files with exact columns incl. duration + snapshot columns; JSON export = payload v2 unencrypted, proposed export-only as D-T8-2). (§7) Android backup/D2D policy re-verified against the official Auto Backup guide (URL + date in §13) — the shipped manifest/XML require no change. (§8) App-lock implementation specification added (§10.1: biometric 1.4.0 re-verified as latest stable on Google Maven, not yet in the version catalog; gating/lifecycle/fallback/anti-lock-out behavior). (§9) Threat/abuse-case table added (§15.1). **D-T7-5 remains PROPOSED — AWAITING PRODUCT OWNER APPROVAL** (decision-ready options + recommendation in plan §28); new open owner items D-T8-1 (passphrase floor), D-T8-2 (JSON export importability), D-T8-3 (header-length ratification) recorded in plan §28. No application code, entity, DAO, repository, schema, test, Gradle, manifest, or UI file was changed. |

| 2026-12-10 | **Task 8 design-correction pass — documentation-only (baseline `f1a61c4`; Task 7 accepted; NO implementation).** Five reviewed findings corrected before owner approval of the Task 8 design. **(1) Legacy v1 payload compatibility (§11.2.2.1, new):** traced the pre-Task-7 code (`5a0956c`) — `requireSetEntry` was numeric-only, the set-row UI hid weight input for non-loaded types and reps input for TIMED, but routine slot defaults offered rep ranges for ANY slot (copied into TIMED sets) and custom exercises were fully re-typeable — proving **two normal-flow anomaly classes (L1: rep targets under a DURATION snapshot; L2: weight under a non-weight load snapshot)** that survive the configuration mapping but fail v2 snapshot validation, and that already exist in live migrated databases via the shipped `MIGRATION_1_2`. Strict lossless Option A is impossible without a schema change; the recommended resolution is **Option A′ — verbatim preservation of L1/L2 with mandatory pre-import disclosure (mirroring migration semantics), strict rejection of every other failure (`actualReps` on DURATION sets, any duration field in a v1 payload, any non-snapshot rule violation); v2 payloads stay strict.** Full per-type table, option comparison (A/B/C), and the owner-facing known limitation recorded in §11.2.2.1 and folded into D-T7-5 (plan §28). **(2) Backup/restore memory made credible (§11.3/§11.4):** streaming the encoder alone does not bound memory if tables are materialized first — the writer now uses keyset-paged reads inside ONE consistent SQLite read transaction (peak heap O(chunk)); the "preferences in the same transaction" claim is corrected (Room and DataStore share no transaction — the preferences snapshot is documented as non-atomic, harmless for three independent UI settings); SQLite snapshot semantics described accurately (no queueing assumption; the app's own write mutex serializes the snapshot phase). The reader counts actual bytes while reading (SAF sizes untrusted) against a **64 MiB initial import ceiling** (reassessed down from 200 MB; raising it is a measured Task 8 gate on API 24); parsing is streaming with a lightweight validation index (O(unique IDs + one record)), not a full object graph; stale-stage-file sweep policy added (`finally` is not crash-safe); `cacheDir` storage precheck specified. **(3) Graph-aware merge (§11.4.2):** per-record UUID resolution rejected as insufficient (FK validity ≠ semantic integrity — same-ID session exercises with different immutable snapshots); resolution is now grouped (routine→slots, session→session-exercises→sets), snapshots preserved exactly, retained/replaced parents validated against the exact governing snapshot, whole-subtree skips, complete merged-graph revalidation, one transaction, non-double-counted reporting, and explicit single-active-workout validation of the UNTRUSTED payload (≤1 unfinished session in file AND in merged result). **(4) Seventh CSV export (§12):** `liftlog_session_exercises.csv` added (the sets CSV could not represent zero-set session exercises and dropped `SessionExercise.notes`); a coverage review now documents that the seven files represent every Room record/field, with preferences documented as a deliberate CSV omission. **(5) Bouncy Castle memory-ceiling exponent corrected (§11.6):** re-verified against the real `bcprov-jdk15to18-1.87-sources.jar` — `withMemoryAsKB` enforces `memory ≤ (1 << exponent)` **KiB**, so the previously specified `max_memory_exp = 21` was a 2 GiB ceiling mislabeled as a guard below the 256 MiB reader ceiling; corrected to **`org.bouncycastle.argon2.max_memory_exp = 18` (262144 KiB = 256 MiB)**, matching LiftLog's own reader ceiling; D4 writer parameters and reader ceilings unchanged. **Format clarification (§11.2.1/§11.2.3):** payload `formatVersion` is a required top-level property; JSON member order is not significant and readers must not rely on field position. D-T7-5, D-T8-1, D-T8-2, D-T8-3 all remain **OPEN — PROPOSED — AWAITING PRODUCT OWNER APPROVAL**; no D1–D5 or Task 7 decision was altered. No application code, entity, DAO, repository, schema, test, Gradle, dependency, manifest, XML, or UI file was changed. |
| 2026-12-10 | **Task 8 design-correction FOLLOW-UP — documentation-only (baseline `c5d99ea`; Task 7 accepted; NO implementation).** Six reviewed findings resolved in the Task 8 design before owner decisions. **(1) v2 backup round-trip (§11.2.2.1, §11.2.3, §11.4, §20.6):** the earlier pass allowed the L1/L2 legacy anomalies for v1-upgraded payloads but declared v2 payloads strict — contradictory, because the §11.3 writer serializes the LIVE schema-v2 database verbatim (no transformation or filtering is specified) and the shipped `MIGRATION_1_2` already produces L1/L2 rows in live databases (verified: `MIGRATION_1_2` never clears stored rep targets/weights; the current validation boundary never rewrites existing rows). A strict-v2 reader would therefore reject the app's own backups. The design now evaluates **Option A (RECOMMENDED) — the exact enumerated L1/L2 allowance applies to BOTH payload versions, verbatim preservation + disclosure counts, everything else rejects in both (incl. `actualReps` under a DURATION snapshot, which has no legitimate provenance in either version)**, Option B (explicit user-confirmed normalization — rejected as default: contradicts the D-T7-1 never-rewrite principle and makes own-history restore lossy), and Option C (versioned provenance marker / schema v3 — investigated with full migration/payload/compatibility costs; NOT introduced). D-T7-5 updated accordingly and remains **OPEN — PROPOSED**. Seven mandatory round-trip regression scenarios added (§11.4.4; mirrored in plan §25.5/§25.6). **(2) Bounded import plan (§11.4 step 5, new §11.4.3):** the "lightweight in-memory index" AND "complete import plan in memory" statements were mutually contradictory and both unbounded; replaced by a **multi-pass replay of the authenticated stage file with a disk-backed index file and decision log** (heap O(fixed buffers + one record + one parent group + counters); cross-record facts via the sorted on-disk index; graph-aware merge and complete merged-graph validation one parent group at a time; decision log applied in one Room transaction; temp-storage precheck ≥ 3× decrypted size). The 64 MiB ceiling is explicitly **PROVISIONAL** until the API 24 near-limit instrumentation test records actual peak heap. **(3) Stage-file concurrency (§11.3):** fixed stage filenames plus a start-of-operation sweep are NOT concurrency-safe; an **application-wide backup/restore operation mutex** is now acquired BEFORE the stale-stage sweep by every backup/import/restore/verify operation, with fail-fast refusal of concurrent requests, `finally` release, process-death safety, and required concurrency tests. **(4) Writer consistency-lock claim corrected (§11.3 step 1):** codebase inspection 2026-12-10 proved the only mutex is `ActiveWorkoutViewModel.writeMutex` (private, UI-ViewModel-scoped, workout-screen writes only — no repository/DAO path shares it); the backup writer makes NO mutex claim and must not hold it — the single consistent SQLite read transaction across all seven tables is the entire (and sufficient) snapshot guarantee. **(5) Restore preference semantics (§11.4.1, §15.1 T3):** Room and DataStore have no shared transaction; the three portable preferences are applied AFTER the DB commit, failures are reported as an honest partial outcome ("data restored, preferences not applied"), and the DB is never rolled back for a preference failure — no cross-store atomicity is claimed. **(6) Current-status corrections:** §0 addendum and §5.4 now state Task 7 is implemented/accepted and the schema is version 2 (the stale "not implemented / still version 1" wording is gone); §17 dependency map updated; §20.3 SQL marked implemented; plan §24A.4/§24A.9/§24A.10 and README layout corrected in the same pass. D-T7-5, D-T8-1, D-T8-2, D-T8-3 all remain **OPEN — PROPOSED — AWAITING PRODUCT OWNER APPROVAL**; no D1–D5 or Task 7 decision was altered. No application code, entity, DAO, repository, schema, test, Gradle, dependency, manifest, XML, or UI file was changed. |
| 2026-12-10 | **Task 8 design-correction FINAL pass — documentation-only (baseline `18830a5`; Task 7 accepted; NO implementation).** Six remaining reviewed findings resolved before product-owner decisions. **(1) Merge concurrency (§11.4.2/§11.4.3):** Pass C now computes the merge plan against ONE internally consistent local snapshot (ONE Room read transaction) and the disk-backed plan records an expected-local-state baseline — per-relevant-row 8-byte SHA-256 content fingerprints over complete row serialization, ordered per-group local-child UUID lists, and global counters (an `updatedAt` timestamp alone is explicitly NOT relied on); after confirmation Pass D re-verifies the entire baseline AND re-validates the merged graph INSIDE its one Room write transaction before the first mutation — any relevant local change aborts with zero writes and the typed message "Your workout data changed while reviewing this import. Please review the import again." No write lock is ever held across the confirmation dialog. Six stale-plan test scenarios + the no-change control added (§11.4.4). **(2) Strictly bounded heap (§11.4.3):** the "one parent group in heap" bound was not strict (a single session exercise can carry arbitrarily many sets) — parent groups are now processed as O(1)-heap streaming state machines over disk-backed index runs; two exact index layouts are specified (I1 `(typeTag, uuid)` for duplicate detection/FK lookup/replay; I2 `(typeTag, parentKey, orderOrdinal, uuid)` for parent grouping and child-order validation; parent snapshots resolved by one stage-file seek per group) with a fixed-4 MiB-budget external merge sort; conflict lists, batch choices, and the finalized decision log all live on disk (batch choices fold into an immutable final decision log before Pass D). Temp-storage precheck recomputed: the 3× estimate is WITHDRAWN; worst-case simultaneous use ≈ 7.8 × decrypted size, precheck now requires ≥ 8 × P + 16 MiB. The 64 MiB ceiling stays PROVISIONAL pending the API 24 measurement. **(3) L1 allowlist tightened (§11.2.2.1):** the blanket "rep targets under ANY DURATION snapshot" allowance is replaced by the provenance-scoped L1 — DURATION/`NO_EXTERNAL_LOAD`/`NONE` snapshot triple + frozen built-in TIMED exercise identity (`isCustom = false`, legacy `exerciseType = TIMED`, one of the six fixed catalog UUIDs) + original numeric rep-range rules; `actualReps` under DURATION stays rejected; rep targets on any other DURATION exercise (incl. custom) are rejected; the residual structural-indistinguishability limit is stated. L1 provenance test scenarios added (§11.4.4). **(4) L2 limitation made explicit (§11.2.2.1, §11.4 step 6):** with no migration marker in schema or payload, Option A permits ANY structurally valid L2 record — including external/third-party records whose historical provenance cannot be verified; the user disclosure now describes these as legacy-compatible anomalies whose origin cannot be distinguished by the current schema, and D-T7-5 must explicitly acknowledge the limitation (Option C's provenance marker remains an alternative, not introduced). **(5) DataStore atomicity (§11.4.1/§15.1 T3):** the three portable preferences are applied in ONE DataStore `edit { }` update — all three change together or none do — atomic WITHIN DataStore but explicitly NOT atomic with the preceding Room transaction; five preference tests added (§11.4.4). **(6) Stale migration comment corrected** (plan §24A.4 SQL block now reads IMPLEMENTED AND SHIPPED; leftover "proposed" wording in plan §2 requirement lists fixed; historical planning records preserved). D-T7-5/D-T8-1/D-T8-2/D-T8-3 all remain **OPEN — PROPOSED — AWAITING PRODUCT OWNER APPROVAL**; no D1–D5 or Task 7 decision was altered. No application code, entity, DAO, repository, schema, test, Gradle, dependency, manifest, XML, or UI file was changed. |
| 2026-12-10 | **Task 8 design-correction TECHNICAL CORRECTION — documentation-only (baseline `a1c7e1c`; Task 7 accepted; NO implementation).** Two remaining reviewed findings resolved in `ARCHITECTURE.md` §11.4/§11.4.2/§11.4.3/§11.4.4/§15.1 before product-owner decisions. **(1) Local-baseline storage bound corrected (§11.4.3 "Temp-storage sizing", §11.4 step 1):** the FINAL pass's `8 × P + 16 MiB` precheck assumed the local-state baseline is bounded by the incoming payload size — NOT established: Pass C captures local rows and ordered child identities for affected parent groups, so a small incoming backup conflicting with a very large existing local session makes the baseline `B` arbitrarily larger than `P`. The bound is now computed phase by phase from separate terms (decrypted stage; I1/I2 indexes; external-sort runs + merge output; base decision log; conflict list; batch-choice log; final decision log; local-state baseline including expected-absent preconditions; 16 MiB file-system margin): Pass A 4.2·P; Pass B 3.0·P; Pass C 5.4·P + B; **finalization 6.2·P + B (global worst case)**; Pass D 1.8·P + B — total staging requirement `6.2 × P + B + 16 MiB`. Because `B` cannot be predicted before Pass C, the check strategy is DYNAMIC: a step-1 payload-bound floor precheck (`6.2 × P + 16 MiB`) before any stage file, free-space rechecks before every ≤ 1 MiB append batch during Pass C (typed "insufficient storage" failure with full stage-file cleanup — fail-safe, the live DB is never opened for writing before Pass D), and a known-`B` recheck (`1.8 × P + B + 16 MiB`) at confirmation before Pass D. The earlier `8 × P + 16 MiB` figure is explicitly NOT claimed to cover arbitrarily large local conflict groups. The 64 MiB ceiling stays PROVISIONAL pending the API 24 measured gate. **(2) Expected-absent preconditions + full digest (§11.4.2/§11.4.3):** the stale-plan baseline now records, in addition to existing-row digests and per-group child-lists, an explicit expected-absent key for EVERY incoming primary key whose decision relies on local absence (all seven entity types planned for insertion, plus any other relied-upon absence) — global row counts are insufficient because a concurrent insert+delete leaves counts unchanged. Pass D streams the expected-absent keys from disk inside its write transaction, queries the current DB for each key, and requires every key still absent BEFORE the first mutation, aborting with the same typed stale-plan message. The per-row fingerprint is upgraded from the first 8 bytes of SHA-256 to the FULL 32-byte digest (correctness over 24 bytes/row; a truncated digest is explicitly NOT equivalent to full SHA-256 collision resistance); canonical serialization remains deterministic over every column in schema order. Three new stale-plan test scenarios added (§11.4.4 scenarios 19–21: expected-absent ID inserted after Pass C; count-neutral disguise still detected; all-seven-entity coverage with no partial writes) and scenario 11 extended to cover deletion of a conflicting session. D-T7-5/D-T8-1/D-T8-2/D-T8-3 all remain **OPEN — PROPOSED — AWAITING PRODUCT OWNER APPROVAL**; no D1–D5 or Task 7 decision was altered. No application code, entity, DAO, repository, schema, test, Gradle, dependency, manifest, XML, or UI file was changed. |
| 2026-12-10 | **Task 8 design-correction FINAL DESIGN CORRECTION — documentation-only (baseline `5f22b56`; Task 7 accepted; NO implementation).** Two remaining reviewed findings resolved in `ARCHITECTURE.md` §11.4/§11.4.3/§11.4.4 and plan §17/§25/§30 + README before product-owner decisions. **(1) P-determination / pre-staging sequencing fixed (§11.4 step 1/step 4, §11.4.3 "Temp-storage sizing"):** the earlier requirement — verify free space against `6.2 × P + 16 MiB` before creating ANY stage file — was unexecutable: the container header carries no plaintext-length field, SAF-reported sizes are untrusted, and `P` (decrypted payload size) is not measurable before the whole container has been read. Chosen approach: the **revised staging sequence** — the SAF source is read exactly ONCE into a private encrypted stage file (`cacheDir/liftlog_import_stage.enc`, covered by the §11.3 mutex/sweep) with byte-counted ceiling checks and incremental per-batch free-space checks (`StatFs` unavailable ⇒ typed failure before any file is created; free ≥ `2 × batch + 16 MiB` per ≤ 1 MiB append); `P` is then derived EXACTLY from the staged container length (`P = C − 58` after validating the minimum container length `42 + 16`); and the P-based floor `6.2 × P + 16 MiB + C` is enforced BEFORE the decrypted stage file and every later temp file is created — explicitly revising the "no stage file exists before the P-based check" claim. The decrypt pass must consume exactly `C` and produce exactly `P` bytes (second-pass consistency; mismatch fails closed); GCM authentication and all rejection behavior are unchanged; reported sizes are never used; the byte-counted 64 MiB ceiling stays PROVISIONAL. Rejected alternatives documented: count-only first pass with URI reopen (providers may not support a reliable second read; doubled remote transfer; TOCTOU) and maximum-ceiling precheck (~414 MiB on every import — unacceptable for realistic < 25 MB backups). **(2) Staging storage explicitly separated from transaction-time database storage (§11.4 step 8, §11.4.3, §11.4.4 scenario 22):** the `6.2 × P + B + 16 MiB` formula is relabeled the TEMPORARY STAGING-FILE storage requirement only — it does not bound SQLCipher/SQLite journal/WAL growth, database-page changes from inserts/deletes/replacement of large local groups, or any other Pass D transaction-time storage; no bound is invented for those. The Pass D `1.8 × P + B + 16 MiB` recheck covers the remaining staging-file working set only. A transaction-time storage/write failure (`SQLITE_FULL` / disk-I/O error) rolls the Pass D transaction back with the pre-existing live dataset UNCHANGED (all-or-nothing guarantee = transaction rollback, not a storage reservation), with a typed insufficient-storage error and §11.3 stage cleanup; new required regression scenario 22 mandates a deterministic fault-injected write failure after ≥ 1 attempted mutation with before/after live-dataset comparison — explicitly a SIMULATED failure, distinguished from any future real-ENOSPC test. D-T7-5/D-T8-1/D-T8-2/D-T8-3 all remain **OPEN — PROPOSED — AWAITING PRODUCT OWNER APPROVAL**; no D1–D5 or Task 7 decision was altered. No application code, entity, DAO, repository, schema, test, Gradle, dependency, manifest, XML, or UI file was changed. |

## 20. Timed-exercise architecture — IMPLEMENTED AND VERIFIED (Task 7 shipped 2026-12-10; KI-9 resolved)
> **Status of this section:** designed 2026-12-10 in a documentation-only planning session (baseline `5a0956c`; Task 6 accepted), **corrected the same day after architecture review** (baseline `d3acff4`) — load handling and measurement behavior separated into three independent dimensions (§20.2) — and **corrected again the same day after the final load-configuration snapshot review** (baseline `acd5539`): the per-session snapshot now covers all three governing configuration fields (`measurement_mode`, `load_mode`, `weight_convention`; §20.4). The product owner **approved** this design and the gating decisions on 2026-12-10 (D-T7-1…D-T7-4 and D-T7-6 — plan §28; **D-T7-5 remains OPEN**, a Task 8 decision). **IMPLEMENTED AND VERIFIED 2026-12-10** (authorized in-session; baseline `79fb737`; commits `891154a`/`eb6c8aa`/`1f8b661`/`3797998` + docs) exactly as specified: the database is schema **version 2** via the additive §20.3 migration (`2.json` committed; `MigrationTestHelper`-proven incl. loud failure on unexpected legacy values), the §20.4 snapshot semantics are enforced at the repository boundary, §20.5's analytics/records rules ship channel-separated, and KI-9 is resolved. §20.6 remains a **documented proposal awaiting D-T7-5** — the Task 8 serialization handoff is recorded there and in plan §24A.8; nothing in it is implemented.

### 20.1 Problem and investigation

The product requirement: timed exercises (Spanish squats 30–45 s, planks, wall sits, dead hangs, isometric holds, timed rehab — not a fixed exercise list) must record **actual duration in seconds per individual set** as a first-class measurement, with optional external weight independent of the measurement type. Findings against the implemented model:

- The v1 `ExerciseType` enum conflates **load handling** (`WEIGHTED` / `BODYWEIGHT_PLUS_LOAD` / `BODYWEIGHT_ONLY`) with **measurement behavior** (`REP_ONLY` / `TIMED`), and validation couples `TIMED` → weight convention `NONE` — incompatible with weighted timed exercises. `REP_ONLY` is also **user-selectable for custom exercises** today, so those rows are real user data, and `Validation.requireWeightConventionMatchesType` derives the convention from `exercise_type` — one column currently drives both dimensions on the write path.
- `set_entries` has no duration column; storing seconds in `actual_reps` was deliberately rejected in Task 4 (it would misrepresent records and poison the accepted Task 6 analytics/PR/1RM semantics) — plan KI-9.
- Task 6 analytics bucket exclusively on `(target_rep_min, target_rep_max)` and plot weight; a rep-count-as-seconds mapping would corrupt buckets, PRs, and 1RM estimates.

### 20.2 Recommended measurement model (corrected 2026-12-10 after architecture review)

**Three independent dimensions: `measurement_mode`, a new `load_mode`, and the existing `weight_convention`. `exercise_type` becomes a deprecated legacy classification.** (Full rationale, the legacy-value mapping table, and the rejected alternatives B1–B5/F1–F3 are recorded in plan §24A.3.)

- New enum **`MeasurementMode { REPS, DURATION, REPS_AND_DURATION }`** on a new **`exercises.measurement_mode`** column, `NOT NULL DEFAULT 'REPS'`, stored as TEXT names via the existing `@TypeConverter` convention (§5.1).
- New enum **`LoadMode { EXTERNAL_WEIGHT, BODYWEIGHT_PLUS_LOAD, BODYWEIGHT_ONLY, NO_EXTERNAL_LOAD }`** on a new **`exercises.load_mode`** column, `NOT NULL` — the authoritative load-handling dimension for new and edited exercises. `NO_EXTERNAL_LOAD` is the neutral value for rows whose v1 validation never recorded external weight (legacy `REP_ONLY` — "weight is never recorded" — and legacy `TIMED`; a treadmill is not naturally "bodyweight-only", so the neutral value is the truthful backfill).
- **`exercise_type` is deprecated, not removed:** it stays in the database (removal would force a destructive table rebuild and break v1 readers), is **never rewritten** (migration, edits, or renames), and is not authoritative for validation, UI, or analytics. New exercises get a deterministic **frozen legacy alias** from `load_mode` (`EXTERNAL_WEIGHT`→`WEIGHTED`, `BODYWEIGHT_PLUS_LOAD`→`BODYWEIGHT_PLUS_LOAD`, `BODYWEIGHT_ONLY`→`BODYWEIGHT_ONLY`, `NO_EXTERNAL_LOAD`→`REP_ONLY`) purely to keep the `NOT NULL` column populated for legacy readers/exports. Every existing value maps as: `WEIGHTED` → REPS/`EXTERNAL_WEIGHT`; `BODYWEIGHT_PLUS_LOAD` → REPS/`BODYWEIGHT_PLUS_LOAD`; `BODYWEIGHT_ONLY` → REPS/`BODYWEIGHT_ONLY`; `REP_ONLY` → REPS/`NO_EXTERNAL_LOAD`; `TIMED` → DURATION/`NO_EXTERNAL_LOAD` (built-in **and** custom rows migrate identically — v1 validation guarantees the pairings; no stored value is reinterpreted).
- **Duration columns (nullable, INTEGER seconds):** `exercises.default_duration_min/max_seconds`, `routine_exercises.default_duration_min/max_seconds`, `set_entries.actual_duration_seconds`, `set_entries.target_duration_min/max_seconds`. Target values are **copied at set creation** (manual override > session > routine default > exercise default) and never inferred later — the existing rep-range rule (plan §7.2) extended verbatim to seconds, including the all-or-nothing range rule (both NULL = Unspecified, or min ≤ max).
- **Weight stays independent of measurement type:** `weight_kg` remains optional on any set; the `TIMED → NONE` convention coupling is replaced by a **`load_mode ↔ weight_convention`** rule — `EXTERNAL_WEIGHT` / `BODYWEIGHT_PLUS_LOAD` require `PER_ITEM`/`COMBINED_TOTAL`; `BODYWEIGHT_ONLY` / `NO_EXTERNAL_LOAD` require `NONE`. Built-ins stay frozen (rename + archive only — D-T7-4), so **weighted timed exercises are custom exercises** (`EXTERNAL_WEIGHT`/`BODYWEIGHT_PLUS_LOAD` + `DURATION`); the frozen-catalog rule is untouched.
- **Per-set channel semantics** (repository validation, KI-7 pattern, keyed on the session exercise's **snapshot** mode — §20.4): `REPS` → duration columns NULL; `DURATION` → rep columns NULL; `REPS_AND_DURATION` → a completed set records at least one channel, either or both may be populated (incomplete sets may leave channels empty in every mode). Every set is therefore **self-describing for its values**: populated channel + copied targets.

### 20.3 Schema migration (Room v1 → v2) — IMPLEMENTED as specified 2026-12-10 (recalculated 2026-12-10 — final load-configuration snapshot review)

Additive-only (plan §10 / §5.4 rules; never destructive): **12 `ALTER TABLE` operations + 5 backfill UPDATEs**.

```sql
-- Migration 1 → 2 (IMPLEMENTED 2026-12-10)
ALTER TABLE exercises          ADD COLUMN measurement_mode TEXT NOT NULL DEFAULT 'REPS';
ALTER TABLE exercises          ADD COLUMN load_mode TEXT NOT NULL DEFAULT 'NO_EXTERNAL_LOAD';
ALTER TABLE exercises          ADD COLUMN default_duration_min_seconds INTEGER;
ALTER TABLE exercises          ADD COLUMN default_duration_max_seconds INTEGER;
ALTER TABLE routine_exercises  ADD COLUMN default_duration_min_seconds INTEGER;
ALTER TABLE routine_exercises  ADD COLUMN default_duration_max_seconds INTEGER;
ALTER TABLE set_entries        ADD COLUMN actual_duration_seconds INTEGER;
ALTER TABLE set_entries        ADD COLUMN target_duration_min_seconds INTEGER;
ALTER TABLE set_entries        ADD COLUMN target_duration_max_seconds INTEGER;
-- session_exercises: the historical measurement/load-configuration snapshots (3 columns)
ALTER TABLE session_exercises  ADD COLUMN measurement_mode TEXT NOT NULL DEFAULT 'REPS';
ALTER TABLE session_exercises  ADD COLUMN load_mode TEXT NOT NULL DEFAULT 'NO_EXTERNAL_LOAD';
ALTER TABLE session_exercises  ADD COLUMN weight_convention TEXT NOT NULL DEFAULT 'NONE';

UPDATE exercises SET measurement_mode = 'DURATION' WHERE exercise_type = 'TIMED';
-- every other exercise row keeps the column default 'REPS'

UPDATE exercises SET load_mode = CASE exercise_type
  WHEN 'WEIGHTED'             THEN 'EXTERNAL_WEIGHT'
  WHEN 'BODYWEIGHT_PLUS_LOAD' THEN 'BODYWEIGHT_PLUS_LOAD'
  WHEN 'BODYWEIGHT_ONLY'      THEN 'BODYWEIGHT_ONLY'
  WHEN 'REP_ONLY'             THEN 'NO_EXTERNAL_LOAD'
  WHEN 'TIMED'                THEN 'NO_EXTERNAL_LOAD'
END;

-- Backfills 3–5 — initialize the three session snapshots from the (already backfilled)
-- exercise rows; run AFTER the two exercise backfills. Every existing session exercise
-- copies its exercise's configuration verbatim, so existing sessions containing ANY of
-- the five legacy ExerciseType values retain their original configuration: measurement_mode
-- is 'DURATION' for sessions of TIMED catalog exercises and 'REPS' otherwise (the exact
-- truth for v1 data), and load_mode / weight_convention are exact copies of the backfilled
-- exercise values, which only declare what v1 validation already guaranteed (§20.2 mapping).
UPDATE session_exercises
SET measurement_mode = (
  SELECT e.measurement_mode FROM exercises e
  WHERE e.exercise_id = session_exercises.exercise_id
);
UPDATE session_exercises
SET load_mode = (
  SELECT e.load_mode FROM exercises e
  WHERE e.exercise_id = session_exercises.exercise_id
);
UPDATE session_exercises
SET weight_convention = (
  SELECT e.weight_convention FROM exercises e
  WHERE e.exercise_id = session_exercises.exercise_id
);
```

- **Data preservation:** all new columns are nullable or defaulted; no existing value — including `exercise_type` and `weight_convention` — is rewritten or reinterpreted. Every existing workout, set, timestamp, target range, weight, and repetition value survives with identical meaning — the backfills only declare what v1 validation already guaranteed for every row (§20.2 mapping), and the three session-snapshot backfills copy configuration only, never touching a stored set value.
- Room `exportSchema = true` exports `app/schemas/com.liftlog.app.data.db.LiftLogDatabase/2.json` (committed); a `MigrationTestHelper` test proves 1 → 2 on a real v1 database with representative pre-seeded data — a WEIGHTED exercise + completed session (targets/weights/reps/warm-up/completion flags intact), custom `REP_ONLY` and `BODYWEIGHT_ONLY` rows, a `BODYWEIGHT_PLUS_LOAD` row, a seeded `TIMED` catalog exercise with an existing completion-only session (its `session_exercises` snapshots must read `DURATION`/`NO_EXTERNAL_LOAD`/`NONE`), and an in-progress session — with **all three snapshot columns asserted on every session exercise** (coverage of all five legacy `ExerciseType` values; each retains its original configuration). `fallbackToDestructiveMigration` remains forbidden. Representative fixture list: plan §24A.4.
- No index additions are proposed in the first cut (duration analytics reuse the existing `set_entries(session_exercise_id)` / `(is_completed, is_warmup)` indexes); revisit only if the performance test demands it.

### 20.4 Historical-data semantics: the session measurement/load-configuration snapshots (Finding 2 correction + Finding 3 extension)

The earlier draft validated sets against the exercise's **current** library mode and relied on populated set fields alone — insufficient for empty/incomplete sets (no channel data) and it would let a library edit silently change the rules an old session is judged by. The corrected mechanism freezes the governing configuration per session exercise; the final snapshot review extended it from `measurement_mode` alone to **all three** governing fields, because `load_mode` and `weight_convention` equally govern load validation and interpretation and must never change underneath an existing session:

- **`session_exercises.measurement_mode`, `session_exercises.load_mode`, and `session_exercises.weight_convention` are snapshots** copied from the corresponding `exercises` fields when the session exercise is created (session start, copy-from-routine, or runtime add) and **never updated afterwards**. Together they govern every set of that session exercise for the row's lifetime. A per-set snapshot was rejected as redundant/drift-prone (plan §24A.3, alternative B5).
- **The snapshots are the only source of truth for an existing session exercise's behavior:** validation of new sets and edits to historical sets; whether external weight is permitted (`load_mode`); interpretation of historical weight values and their convention (`weight_convention`); resuming an unfinished session; and displaying the session exercise's historical configuration. The **current** exercise configuration applies only to newly created session exercises; routine templates continue to resolve the current exercise configuration when a new workout is started.
- **The measurement snapshot alone governs per-set channel rules** — the `REPS_AND_DURATION` per-set channel semantics are unchanged and never conflated with the load snapshots.
- Case coverage: sets created before any measurement entry and incomplete sets (NULL channels are valid; "at least one channel" applies only to completed sets); an exercise's mode changing after a completed session (the session keeps its snapshots); an exercise changing `load_mode` after a completed session (e.g. `BODYWEIGHT_PLUS_LOAD` → `BODYWEIGHT_ONLY` — external weight stays permitted under the frozen configuration and no historical set is rejected or reinterpreted); an exercise changing `weight_convention` after a completed session (e.g. `PER_ITEM` → `COMBINED_TOTAL` — historical weight values keep their original interpretation; no stored weight is rewritten or rescaled); editing an old completed session after a configuration change (validated against the snapshots — a previously valid set is never rejected because the library configuration differs); an unfinished workout resumed after a config change (existing rows keep their snapshots; new sets added within that session also use them — adopting a changed configuration requires a new session); `REPS_AND_DURATION` (mode uniform per session exercise; an individual set may populate reps, duration, or both).
- **Exercise/routine edits never reinterpret history.** Set values remain self-describing (populated channel + copied targets); analytics route by the stored channel, never by any mode field. Routine duration defaults are copied at session start exactly like rep defaults.
- **Validation invariants at the repository boundary** (Room cannot express CHECKs — KI-7), with the new-vs-historical split explicit — both paths validate against the **session snapshots**, never against the current library exercise:
  - Channel exclusivity per the snapshot measurement mode (§20.2); incomplete sets may leave channels empty in every mode.
  - External-weight permission and convention come from the **load snapshots**: a set may record external weight only when the `load_mode` snapshot is `EXTERNAL_WEIGHT`/`BODYWEIGHT_PLUS_LOAD`; a `BODYWEIGHT_ONLY`/`NO_EXTERNAL_LOAD` session exercise never accepts an external weight value; the `load_mode ↔ weight_convention` rule (§20.2) is enforced at session scope against the snapshots.
  - `actual_duration_seconds` NULL or an integer in the sanity band **1…86 400 s** — an **engineering limit**, not a product rule (rejects 0/negative, unit mistakes, a 24 h ceiling); duration target ranges follow the rep all-or-nothing rule with bounds in the same band. Invalid values surface through the existing machinery: inline per-field errors, values never written while unparsable/out-of-range, completion/exit blocked with an actionable message (plan §7.8 / §7.3 exit gate).
  - The `load_mode ↔ weight_convention` consistency rule (§20.2) also applies at exercise level when the exercise itself is created/edited, replacing the `exercise_type` coupling; target resolution never mixes channels.
- **Frozen-identity editing is unchanged:** `saveCompletedSession` semantics extend to duration fields without new rules — identity, timestamps, and provenance stay frozen; duration fields are ordinary editable set columns like `actual_reps`.

### 20.5 Analytics and workout-behavior rules (IMPLEMENTED 2026-12-10)

- **Duration chart** mirrors §8.1 per channel: eligibility = completed session + completed set + working set + `actual_duration_seconds IS NOT NULL` (**no weight requirement**); bucket = exact `(target_duration_min_seconds, target_duration_max_seconds)` pair with an explicit Unspecified series; x = local calendar day of `started_at`; y = **maximum** duration in the group (per-set durations never summed); deterministic tie representative = greatest `updated_at`, then lexicographically smallest `set_id`, tie count retained.
- **Records:** longest duration per duration bucket and per actual-duration variant; recalculated on demand, never persisted (§8.2 policy). **No estimated 1RM for duration-only exercises** (Epley is repetition-based); weight/1RM analytics stay weight-channel-only.
- **Never mix channels:** duration and repetition values never share a chart or record calculation; mixed-channel exercises get separate per-channel views routed by the **stored channel** — never by the exercise's current mode and never by the session snapshot (the snapshots govern validation, UI defaults, and interpretation, not analytics routing). A session whose snapshot is `DURATION` keeps charting durations even after the library exercise switches to `REPS`.
- **Weight analytics keep reading per-set stored values**, but the convention applied to them (and the chart/records grouping by convention) comes from the session exercise's `weight_convention` **snapshot**, never the current exercise row — an exercise's convention change can never re-bucket or reinterpret historical weight values. The three data layers stay explicitly distinct: **current exercise configuration** (future sessions), **session-exercise snapshots** (existing session behavior and validation), and **per-set stored values** (analytics and historical records).
- **Workout UI:** numeric-seconds entry (plain integer seconds stored/parsed; `m:ss` is display formatting only) + ± steppers (±5 s — shipped in Task 7) reusing the existing debounced/serialized autosave, write-mutex, exit-flush, and editor-lock machinery; completion/warm-up semantics unchanged; prefill/previous-session copies duration **plan data** (targets, weight, warm-up) and never actuals/completion. A running stopwatch is an **optional enhancement, not a prerequisite** (D-T7-3 **APPROVED: DEFER** 2026-12-10 — no stopwatch in Task 7; numeric entry + steppers only; a future milestone may reconsider). The repetition workflow is unchanged.

### 20.6 Backup / export implications (Task 8 owns implementation)

> SUPERSEDED by BACKUP.md (simplified Task 8, 2026-12-10). Retained for history only; not authorized.

- **Container and crypto unchanged** (§11.1): magic, `formatVersion = 0x01`, KDF/cipher ids and parameters, AAD convention, and reader ceilings are untouched — approved decision D4 is not affected.
- **Payload schema evolves to `liftlog-backup-v2`** (§11.2 proposed revision): optional fields for `measurementMode` and the duration columns on `exercises` / `routineExercises` / `sets`, the `measurementMode`/`loadMode`/`weightConvention` snapshots on `sessionExercises`, plus the `MeasurementMode` and `LoadMode` enum values.
- **Compatibility policy (CORRECTED 2026-12-10 — Task 8 planning pass):** readers accept v1 and v2 and reject unknown versions; writers emit v2. **The earlier "v1 payload reads with `measurementMode = REPS`" wording was WRONG for TIMED exercises and is superseded by §11.2.2:** the v1 upgrade applies the exact shipped `MIGRATION_1_2` / §24A.3 mapping per legacy `exerciseType` — `WEIGHTED`/`BODYWEIGHT_PLUS_LOAD`/`BODYWEIGHT_ONLY`/`REP_ONLY` → `REPS`, **`TIMED` → `DURATION`** — with all duration fields NULL (v1 never logged durations; nothing historical is invented) and session-exercise snapshots derived from the upgraded exercise inside the same file (the migration-backfill analogue). The upgrade happens in memory; the original file is never rewritten. **Value-preservation boundary (2026-12-10 correction pass; EXTENDED by the 2026-12-10 follow-up):** preserving every stored v1 value is NOT unconditionally compatible with v2 snapshot validation — two normal-flow anomaly classes (L1/L2) require the §11.2.2.1 resolution rules and are a prominent D-T7-5 known limitation. **The follow-up established that the same L1/L2 shapes exist in live migrated v2 databases and the Task 8 writer serializes them verbatim with no transformation or filtering — so a strict-v2 reader would reject the app's own backups. The recommended §11.2.2.1 Option A therefore allows exactly those two enumerated shapes in BOTH payload versions (verbatim preservation + disclosure counts; L1 carries the frozen built-in TIMED provenance conditions added by the 2026-12-10 final pass; L2 carries the external-provenance limitation; everything else — including `actualReps` under a DURATION snapshot — rejects in both).** Since no LiftLog build ever shipped a `.fitlog` writer, no v1 payload files exist in the wild — v1 reader support protects the documented design (and any future third-party v1 writer), not real legacy files. This remains a payload-format change requiring documented compatibility impact and **fresh owner approval** per the D4 policy — **D-T7-5 is PROPOSED — AWAITING PRODUCT OWNER APPROVAL** (decision-ready options and recommendation in plan §28); nothing in this proposal is implemented or decided until then. The related container-header length correction (40 → 42 bytes, an arithmetic error in the pre-Task-8 doc; no compatibility impact because no file ever shipped) is open item **D-T8-3** (§11.1).
- **CSV exports** (§12): the sets CSV gains `actual_duration_seconds`, `target_duration_min_seconds`, `target_duration_max_seconds`; the exercises CSV gains `measurement_mode` and `load_mode`; the sets CSV also carries the frozen session-exercise `measurement_mode`/`load_mode`/`weight_convention` snapshots; a dedicated `liftlog_session_exercises.csv` (added by the 2026-12-10 correction pass) covers session-exercise records — including zero-set exercises and `SessionExercise.notes` — so the seven CSV files represent every Room record. Exact files and columns are specified in §12 (finalized for Task 8).

### 20.7 Dependencies and sequencing

In the **approved** sequence (D-T7-6 — APPROVED 2026-12-10; milestone sequence only — Tasks 8/9 remain unauthorized), Task 7 (this proposal) is scheduled **before** backup/restore (Task 8, renumbered from "Task 7") because the `.fitlog` payload and CSV exports must serialize the final, stable data model; implementing backup against the v1 model would force an immediate `liftlog-backup-v2` rework of a just-shipped format. Task 9 (final QA, renumbered from "Task 8") would follow. Rationale recorded in plan §24A / §27 decision log; approval is D-T7-6 (**APPROVED** 2026-12-10 — sequence only).

---
