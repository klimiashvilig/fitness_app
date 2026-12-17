# AGENTS.md — guide for AI coding agents

LiftLog is a local-first, offline Android workout tracker (Kotlin, Compose, Room + SQLCipher),
single `:app` module, no network and no accounts. Start with `README.md` (features/stack),
`ARCHITECTURE.md` (current design), `BACKUP.md` (backup/restore source of truth).

## Environment

- Gradle requires a **JDK 25** daemon (`gradle/gradle-daemon-jvm.properties`,
  `toolchainVersion=25`). Android Studio's bundled JBR works. Source compatibility is Java 17.
- SDK location comes from `local.properties` (`sdk.dir`). On this machine it points at
  `/opt/homebrew/share/android-commandlinetools`; `~/Library/Android/sdk` has no system
  images, so set `ANDROID_SDK_ROOT=/opt/homebrew/share/android-commandlinetools` when using
  emulator/adb tooling from the command line.

Headless emulator workflow that worked in this repo's verification runs (API 24 and API 31
AVDs, e.g. `liftlog_api24`, `liftlog_api31`):

```
$ANDROID_SDK_ROOT/emulator/emulator -list-avds
$ANDROID_SDK_ROOT/emulator/emulator -avd liftlog_api24 -no-window -no-audio -no-boot-anim &
adb wait-for-device
# poll until boot completes:
adb shell getprop sys.boot_completed        # repeat until "1"
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
# multiple devices: target one explicitly with ANDROID_SERIAL=<serial>
ANDROID_SERIAL=emulator-5556 ./gradlew :app:connectedDebugAndroidTest
```

## Commands

```
./gradlew :app:assembleDebug               # debug APK
./gradlew :app:testDebugUnitTest           # JVM unit tests
./gradlew :app:lintDebug                   # lint
./gradlew :app:connectedDebugAndroidTest   # instrumentation tests (device/emulator)
```

## Context rules

- `docs/archive/*` are very large (300–400 KB each). NEVER `cat` or read them whole. Use
  `grep -n 'pattern' FILE` to locate, then `sed -n 'A,Bp' FILE | cut -c1-400` for ranges;
  some lines are thousands of characters long.
- `§` section numbers in Kotlin comments refer to `docs/archive/ARCHITECTURE_FULL.md`.
- Never `cat` `LIFTLOG_*_PROMPT.md` either — they are the owner's task prompts.

## Working rules

- Check `git status --short` before doing anything; stage **explicit paths only**.
  Never `git add -A` or `git add .`.
- Never stage, reset, stash, revert, or overwrite: `gradle.properties`,
  `settings.gradle.kts`, `gradle/gradle-daemon-jvm.properties`, `LIFTLOG_*_PROMPT.md`,
  `screenshots/`, `local.properties` — these are the owner's local files unless the task
  explicitly says otherwise.
- Never amend, rebase, force-push, or skip hooks. Preserve history.

## Data-safety rules

- NEVER change an `@Entity` without: a Room migration, an exported schema committed under
  `app/schemas/`, and a migration test (see `SchemaMigrationTest` for the pattern).
- NEVER use `fallbackToDestructiveMigration` — it does not exist in this codebase for a
  reason; keep it that way.
- The database is at schema **v4**: `session_exercises.rest_seconds` is the rest-between-sets
  plan — STORED ONLY, no timer reads it. Backup export writes schemaVersion 4; restore accepts
  2–4 and validates `restSeconds` as null or 0..86,400 (`BACKUP.md` is the source of truth).
- NEVER weaken, delete, or `@Ignore` a test to make a build pass.
- NEVER invent test results. Report only what you actually ran, with counts and dates.
- The database is user data behind SQLCipher + a device-bound Keystore key. Any change that
  could create a database over inaccessible data, or lose the wrapped key, is a critical bug.

## Code conventions

- Comments describe CURRENT behavior. No task numbers, no review history, no "see
  ARCHITECTURE.md §..." citations in new code (legacy comments still carry them; the §
  numbers resolve in `docs/archive/ARCHITECTURE_FULL.md`).
- Keep files focused: soft limit ~400 lines for new files. (`ActiveWorkoutViewModel.kt`
  at ~1800 lines is known debt, not a precedent.)
- Follow existing naming and use the theme tokens from `ui/theme/` — never hardcode colors.
- Weight is always stored in kg; convert only at the UI boundary using the existing
  weight-unit helpers (`domain/model/WeightUnits.kt`).
- Repositories are the only code touching DAOs; domain types never carry Room entities
  past the repository boundary.
- Editor saves pop the editor route and deliver their one-shot confirmation through the
  shell-level snackbar host in `LiftLogAppShell`; sheets with scrolling content keep
  `sheetGesturesEnabled = false` plus an explicit Close button.

## Definition of done

- `./gradlew :app:testDebugUnitTest`, `:app:lintDebug` (0 errors), and
  `:app:assembleDebug` all pass.
- If UI or data code changed: the instrumentation suite passes on at least one emulator.
- Docs updated if behavior changed: `README.md` (features), `ARCHITECTURE.md` (design),
  `BACKUP.md` (backup behavior). Never edit `docs/archive/*` except the one banner line.