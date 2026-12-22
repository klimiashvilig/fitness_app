# LiftLog

LiftLog is a local-first Android workout tracker: a personal project with no network access,
no accounts, and no sync. All data lives in an encrypted on-device database, and the only way
data leaves the device is an explicit JSON backup export you choose to save.

## Features

- **Routines** — create and edit workout routines: ordered exercises with target sets and
  target rep-range or duration ranges, plus a per-exercise "No weights" flag in the slot's
  defaults sheet (the slot records no external weight when a workout starts from it).
- **Workouts** — start a session from a routine, by repeating a previous session, or empty:
  starting an empty workout asks for a name first (blank keeps "Empty workout"), and a live
  workout's overflow menu renames it or aborts it outright (with confirmation); the resume
  card discards an unfinished workout without opening it. One active session at a time.
  Adding an exercise to a live workout opens a "Set up exercise" step (set count 1–10, target
  rep or duration ranges) prefilled from the exercise's defaults; confirming creates the
  exercise and all of its sets in one transaction, cancelling adds nothing — and the list then
  scrolls to the new card and focuses its first input (weight, reps dropdown, or duration).
  Exercise names wrap in full — never truncated — in the workout card and the routine editor.
- **Set entry** — log weight, reps, RIR, and duration per set, with warm-up sets (an
  "Add warm-up set" row inserts one above the first working set): weight and duration are
  typed (weight has a kg/lb selector right in the field that declares the typed number's
  unit), reps are chosen from a dropdown; the active workout autosaves as you type. Each
  set shows a derived status — not logged / logged, met target / failed: below target — as
  an icon with an explicit label, never a manual completion button. "Add set" and
  "Add warm-up set" live in the individual-sets view; "Add set" prefills the previous working
  set's weight (warm-ups are never a prefill source), and an empty weight row under a set with
  the same kind and a stored weight offers a “Copy 40 kg”-style tonal button (the unit stated
  once) that copies the weight and its entered unit through the normal save path. The
  per-exercise "No weights" switch (confirming first, then clearing the stored weights of that
  exercise) lives in the exercise's Adjust sheet. Typed fields always show the database truth
  after a programmatic change (prefill from previous, no-weights toggle) unless you are
  mid-edit.
- **Exercise-level entry** — an exercise card shows exactly ONE aggregate line — the status
  line ("N of M sets logged", failed count, common target) — in BOTH summary and
  individual-sets modes. The summary row types weight/reps (or duration) once for every
  working set; mixed channels show a "Mixed" placeholder that expands on tap; warm-ups appear
  as a count line. Each card also carries ONE compact previous-performance line — a single
  summary of the last completed session's working sets ("4 sets · 100 kg · 5 reps", ranges
  with an en dash, warm-ups excluded) — next to the "Prefill from previous" action. An adjust
  icon at the end of the "All N sets" / "Hide individual sets" row
  opens the Adjust sheet: working-set count (1–10), target rep/duration ranges, rest between
  sets (seconds — stored only, no timer) and the No-weights switch, applied atomically —
  increasing appends sets carrying the common values, decreasing removes the last working sets
  (confirming when they hold data).
- **History** — browse completed sessions and edit a finished session (sets, targets, notes).
- **Exercise library** — 56 predefined exercises (seeded at first launch, never overwritten by
  seeding), custom exercises, and archive-only removal (exercises are never deleted, so history
  stays intact). Built-in exercises edit through the same full editor as custom ones (their
  identity never changes), with a "Restore original values" action that re-copies the frozen
  seed; push-ups are bodyweight-only, and installs carrying the old seed get a one-time
  conditional correction that never touches owner edits.
- **Exercise picker** — adding an exercise to a routine or an active workout offers a
  "＋ Custom exercise" row first: an inline create form (name, category, measures, load, and
  the weight convention when weighted) with live duplicate-aware suggestions — typing a name
  similar to an existing one offers up to five matches to pick instead of creating a duplicate.
  Built-in exercises are also findable by common abbreviations (RDL, OHP, BSS, CGBP …) through
  a seeded alias table.
- **Progress charts** — weight-over-time and duration-over-time charts per exercise, grouped
  by exact target rep range, plus all-time records and Epley-estimated 1RM (always labelled as
  an estimate), and a bodyweight chart. The y axis is fitted to the data (never anchored at 0)
  with visible numeric tick labels, tick marks, and guidelines that follow the theme; every
  logged point is drawn as a visible marker, and a 1M–1Y range shows one window at a time
  with the newest data at the right edge — drag horizontally (or use the ◀ ▶ buttons) to scroll
  back through earlier history; a text line under each chart reports the visible dates and the
  y range.
- **Bodyweight tracking** — log bodyweight measurements over time; the date is chosen from
  year/month/day dropdowns and the weight field carries the same declaring kg/lb selector.
- **kg / lb** — weights are always stored in kilograms. The in-field kg/lb selector on every
  weight entry (workout sets, bodyweight) DECLARES the unit of the typed number: flipping it
  never converts the digits and never touches the app-wide preference. Single values render
  in their own entered unit; charts, records, and aggregates use the one app-wide preference
  (Settings). Entries recorded before per-entry units existed (NULL unit) display in the
  app-wide preference.
- **Editors** — saving a routine or an exercise editor returns to the screen it was opened
  from and shows a one-shot confirmation ("Routine created", "Routine saved", "Exercise
  saved"); leaving an editor with unsaved changes asks "Discard changes?" first (top-bar
  back, in-app back, system back, and tapping another bottom-bar tab all guard).
- **Themes** — light / dark / system appearance, plus Modern and Retro visual styles.
- **Backup / restore** — export everything to a plain JSON file and restore it on this or
  another device. See [BACKUP.md](BACKUP.md) — it is the source of truth for this feature.

## Not implemented yet

- Rest timer (routines store a rest-seconds value, but nothing counts it down).
- Volume-per-session analytics.
- App lock / biometrics (a placeholder row exists in Settings).
- CSV export, encrypted backups, merge restore, scheduled/automatic backups, cloud sync.

## Tech stack

Versions read from `gradle/libs.versions.toml` and `app/build.gradle.kts`:

- Kotlin 2.5.0, Android Gradle Plugin 9.5.3 (KSP 2.3.15 for Room).
- Jetpack Compose (BOM 2026.12.00), navigation-compose 2.10.2, Material 3.
- Vico 3.4.0 for charts.
- Room 2.8.5 over SQLCipher (`net.zetetic:sqlcipher-android` 4.21.0, AndroidX SQLite 2.7.0).
- DataStore Preferences 1.3.0, kotlinx.serialization 1.13.0, coroutines 1.11.0.
- minSdk 24, targetSdk 37, compileSdk 37 (minor 2). Java source/target compatibility 17
  (`jvmToolchain(17)`).

## Build, run, and test

```
./gradlew :app:assembleDebug          # debug APK
./gradlew :app:testDebugUnitTest      # JVM unit tests
./gradlew :app:lintDebug              # lint
./gradlew :app:connectedDebugAndroidTest   # instrumentation tests (device/emulator needed)
```

Setup notes (observed on the machine where this project is developed; other machines may differ):

- `gradle/gradle-daemon-jvm.properties` pins the Gradle daemon to a **Java 25** toolchain
  (`toolchainVersion=25`); a JDK 25 is needed to run Gradle (Android Studio's bundled JBR works).
- The Android SDK location comes from `local.properties` (`sdk.dir`). On this machine it points
  at `/opt/homebrew/share/android-commandlinetools`, while `~/Library/Android/sdk` has no system
  images — emulators need `ANDROID_SDK_ROOT` set to the Homebrew SDK path accordingly.

## Data and privacy

The database is SQLCipher-encrypted with a device-bound Android Keystore key; Android auto
backup is disabled (`allowBackup=false` plus data-extraction rules that exclude everything).
The ONLY way to move or save your data is **Settings → Export backup** — a plain, UNENCRYPTED
JSON file. Uninstalling the app or losing the device without a backup loses all data.
Details: [BACKUP.md](BACKUP.md).

## Project layout

Single `:app` module, package root `com.liftlog.app`:

- `LiftLogApp.kt` — Application + `AppContainer` (manual DI service locator; lazy graph).
- `MainActivity.kt` — single activity hosting the Compose navigation shell.
- `data/` — Room database (`db/`, `db/entity`, `db/dao`), SQLCipher key handling (`crypto/`),
  repositories (`repo/`), DataStore preferences (`prefs/`), backup export/restore (`backup/`).
- `domain/` — pure models (`domain/model`) and analytics (`domain/analytics`: records, Epley
  1RM, chart aggregation, date-range filtering).
- `ui/` — Compose screens per feature (`home`, `train`, `workout`, `history`,
  `exerciselibrary`, `progress`, `bodyweight`, `settings`), navigation (`nav`), shared
  components/charts (`components`), theming (`theme`).

## Docs map

- `README.md` — this file: features, stack, commands.
- `ARCHITECTURE.md` — current-state architecture note.
- `BACKUP.md` — source of truth for backup/restore.
- `AGENTS.md` — guide for AI coding agents working in this repo.
- `docs/archive/` — archived design history (old full README, architecture, and project
  plan). Historical only; section numbers cited in source comments refer to
  `docs/archive/ARCHITECTURE_FULL.md`.

## Roadmap (all not started)

- Rest timer.
- Encrypted backup files.
- Merge-restore (instead of replace-all).
- Scheduled/automatic backups.
- CSV export.
- App lock / biometrics.
- Cloud sync (would end the local-first model).