# LiftLog

Local-first, offline Android strength-training tracker: Kotlin + Jetpack Compose (Material 3),
single-activity MVVM. No account, no cloud, no analytics — you own your data.

**Current state:** Task 2 complete — encrypted persistence foundation (Room 2.8.5 + SQLCipher
4.21.0 + Android Keystore-wrapped database key, schema v1 for exercises / routines / sessions /
sets / bodyweight, schema JSON exported and committed under `app/schemas/`), on top of the Task 1
navigation shell and Modern Utility design system. Screens still show clearly-labeled demo
placeholder content — no screen touches the database yet; real data features arrive in Tasks 3–8.

## Documentation (source of truth)

- [`LIFTLOG_PROJECT_PLAN.md`](LIFTLOG_PROJECT_PLAN.md) — product requirements, task plan, living status, decision log.
- [`ARCHITECTURE.md`](ARCHITECTURE.md) — approved technical architecture (decisions D1–D5 recorded 2026-12-05).

## Supported Android versions

| | Value | Notes |
|---|---|---|
| `minSdk` | **24** (Android 7.0) | Approved decision **D1** (2026-12-05); Stack A. API 23 is not targeted. |
| `compileSdk` | **37** (+ `compileSdkMinor = 2` → platform `android-37.2`) | Compose UI 1.13.1 requires compiling against API ≥ 37.1; AGP build directive, recorded in Task 1. |
| `targetSdk` | **37** | Per documented policy (latest stable). |
| Tested on | API 24 emulator (arm64), API 31 / Android 12 emulator (arm64) | Install + launch + navigation + dark-preference persistence verified 2026-12-05; no physical device used. |

## Toolchain (verified 2026-12-05 on macOS 27, Apple Silicon)

| Component | Version |
|---|---|
| JDK | 17 (Homebrew `openjdk@17`; AGP 9.5 minimum is 17) |
| Gradle | **9.6.0 via the committed wrapper** (`gradlew`) — AGP-blessed default |
| Android Gradle Plugin | 9.5.3 (built-in Kotlin; KGP aligned to 2.5.0 via the compose/serialization plugin declarations) |
| Android SDK | cmdline-tools; `platform-tools`, `platforms;android-37.2` (+ `android-37.0`), `build-tools;36.0.0` |

All dependency versions are managed in [`gradle/libs.versions.toml`](gradle/libs.versions.toml)
and sourced from `ARCHITECTURE.md` §2 (approved Stack A).

## Prerequisites

1. **JDK 17+** — e.g. `brew install openjdk@17`. The Gradle wrapper uses `JAVA_HOME`; if your
   shell has no default Java, export it first:
   ```bash
   export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
   ```
2. **Android SDK** — e.g. `brew install --cask android-commandlinetools`, then:
   ```bash
   sdkmanager "platform-tools" "platforms;android-37.2" "build-tools;36.0.0"
   ```
3. **`local.properties`** in the repository root (git-ignored, machine-specific):
   ```properties
   sdk.dir=/opt/homebrew/share/android-commandlinetools
   ```
   (or your SDK root; `ANDROID_HOME` also works).

## Build, test, run — commands verified in this repository

All commands run from the repository root with `JAVA_HOME` set (see prerequisites).

```bash
./gradlew assembleDebug        # ✅ VERIFIED 2026-12-05 (Task 2) — BUILD SUCCESSFUL;
                               #    APK at app/build/outputs/apk/debug/app-debug.apk
                               #    (includes libsqlcipher.so for all 4 ABIs)
./gradlew testDebugUnitTest    # ✅ VERIFIED 2026-12-05 (Task 2) — 21/21 JVM unit tests pass
                               #    (repository validation 13 + dark-theme resolution 3 +
                               #     palette WCAG contrast guards 5)
./gradlew lintDebug            # ✅ VERIFIED 2026-12-05 (Task 2) — no errors/warnings
                               #    (2 informational notes: Gradle 9.9.3 available — 9.6.0 is
                               #     the AGP-9.5-blessed wrapper version, intentional;
                               #     androidx.sqlite 2.7.1 available — 2.7.0 is the documented
                               #     SQLCipher pairing, intentional)
./gradlew connectedDebugAndroidTest
                               # ✅ VERIFIED 2026-12-05 (Task 2) — 24/24 instrumentation tests
                               #    on EACH of the API 24 (7.0) and API 31 (12) arm64 emulators:
                               #    SQLCipher encryption proof, Keystore key lifecycle +
                               #    RecoveryRequired behavior, Room schema contract vs the
                               #    committed schema JSON, FK cascade/restrict + transaction
                               #    rollback, CRUD for all entities, reopen read-back.
                               #    Requires a booted emulator (see below); emulators were
                               #    shut down after the Task 2 verification run.
```

Install and launch on a connected device/emulator:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.liftlog.app/.MainActivity
```
✅ Verified on API 24 and API 31 (arm64) emulators: app installs, launches, resumes, all five
navigation tabs render, no fatal exceptions in logcat; dark appearance preference persisted
across force-stop and reinstall (DataStore).

Create a local test emulator (verified 2026-12-05):

```bash
sdkmanager "emulator" "system-images;android-31;google_apis;arm64-v8a"
avdmanager create avd -n liftlog_api31 -k "system-images;android-31;google_apis;arm64-v8a" -d medium_phone
$ANDROID_HOME/emulator/emulator -avd liftlog_api31   # add -no-window for headless CI-style use
```

Release builds (`./gradlew assembleRelease`) are **not** part of Tasks 1–2; release hardening
(minify/shrinking, signing) is a Task 8 gate (`ARCHITECTURE.md` §15).

## Project layout

```
app/schemas/                            # Committed Room schema exports (v1 = schema contract)
app/src/main/java/com/liftlog/app/
├── LiftLogApp.kt / MainActivity.kt     # Application + AppContainer (manual DI); single activity
├── data/prefs/                         # SettingsRepository (DataStore: appearance, visual style)
├── data/db/                            # LiftLogDatabase (v1), entities, DAOs, LiftLogDatabaseFactory
│                                       #   (SQLCipher SupportOpenHelperFactory + safe-open probe),
│                                       #   DatabaseUnusableException (RecoveryRequired contract)
├── data/crypto/                        # KeystoreKeyManager (AES-256-GCM wrap key), WrappedDbKeyStore
│                                       #   (files/db_key.enc), DatabaseKeyProvider (§9.2 lifecycle)
├── data/repo/                          # Repository interfaces + Room implementations + Validation
│                                       #   (§5.3 invariants; Room cannot express SQLite CHECKs — KI-7)
├── domain/model/                       # Pure domain models + enums (Exercise, Routine, Session,
│                                       #   SetEntry, Bodyweight, preferences, record IDs)
└── ui/
    ├── theme/                          # Design tokens: colors (Modern/Retro × light/dark),
    │                                   #   typography (tabular numerals), spacing, shapes, theme resolver
    ├── nav/                            # Type-safe routes + bottom-nav app shell (5 destinations)
    ├── components/                     # Shared composables (SectionCard, DemoBadge)
    └── home/ train/ progress/ history/ settings/   # Screens (+ SettingsViewModel)
app/src/test/                           # JVM unit tests (validation, theme resolution, palette contrast)
app/src/androidTest/                    # Instrumentation tests (encryption proof, key lifecycle,
                                        #   schema contract, FK/transaction behavior, CRUD)
```

## Notes

- Demo/placeholder content on screens is explicitly badged "DEMO DATA" and is removed or put
  behind an explicit demo mechanism in Task 8 (plan §26).
- `android:allowBackup="false"` + fully-excluding backup/data-extraction rules are already in
  place (`ARCHITECTURE.md` §13); the portable encrypted `.fitlog` backup (Task 7) is the only
  supported cross-device migration path.
- Known accessibility finding KI-6 (plan §29): the approved secondary-text token `#737970`
  measures 4.06:1 on the approved background — below WCAG AA 4.5:1 for normal text; a fix is
  pending user decision.
- The database is encrypted at rest with SQLCipher; its 32-byte key is wrapped by an Android
  Keystore AES-256-GCM key and stored (wrapped) in app-private `files/db_key.enc` — never in
  plaintext, never logged (`ARCHITECTURE.md` §9). If the Keystore wrap key is ever lost while a
  database exists, LiftLog raises a `RecoveryRequired` state rather than creating a new database
  over inaccessible data; the portable `.fitlog` backup (Task 7) is the user-controlled recovery
  path. The database is opened lazily, so this state can never crash app startup.
- Room's annotation DSL cannot express SQLite CHECK constraints, so the §5.3 value invariants are
  enforced at the repository validation boundary (`data/repo/Validation.kt`) — see plan KI-7 /
  §27 decision log.