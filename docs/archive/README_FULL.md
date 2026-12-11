> ARCHIVED design history. Not current. See /README.md, /ARCHITECTURE.md and /BACKUP.md for the current docs.
# LiftLog

Local-first, offline Android strength-training tracker: Kotlin + Jetpack Compose (Material 3),
single-activity MVVM. No account, no cloud, no analytics — you own your data.

**Status:** Task 8 revised: simple JSON backup/restore — see [BACKUP.md](BACKUP.md).

**Current state:** Task 7 complete, corrective passes complete, verified (2026-12-10), and
**formally accepted by the product owner**. A **Task 8 design proposal (documentation-only)
was prepared 2026-12-10, corrected by a design-correction pass the same day, corrected again by
a design-correction FOLLOW-UP pass, then a FINAL design-correction pass, then a TECHNICAL
CORRECTION pass, and then a FINAL design-correction pass the same day, and awaits owner review** — the full
backup/restore/export/app-lock implementation specification is decision-ready
(plan §25; `ARCHITECTURE.md` §10–§15). The correction pass resolved five reviewed findings: the
legacy v1 payload compatibility analysis (two normal-flow anomaly classes preserved verbatim with
mandatory disclosure — `ARCHITECTURE.md` §11.2.2.1), bounded-memory backup/restore pipelines with
a byte-counted 64 MiB import ceiling (§11.3/§11.4), graph-aware merge semantics that preserve
immutable session-exercise snapshots (§11.4.2), a seventh CSV export
(`liftlog_session_exercises.csv`) so the exports cover every Room record (§12), and the corrected
Bouncy Castle memory-ceiling setting (`org.bouncycastle.argon2.max_memory_exp = 18` = 256 MiB,
artifact-verified, §11.6). The follow-up pass resolved six more: the **v2 backup round-trip
contradiction** — the shipped migration already produces the L1/L2 anomaly shapes in live v2
databases and the writer serializes them verbatim, so the recommended option now allows exactly
those shapes in **both payload versions** with disclosure counts (§11.2.2.1; D-T7-5 revised, still
PROPOSED); a **bounded import plan** that keeps every cross-record structure on disk (multi-pass
replay with a disk-backed index and decision log — the 64 MiB ceiling stays provisional until the
API 24 near-limit heap measurement, §11.4.3); **stage-file concurrency safety** via an
application-wide backup/restore operation mutex acquired before the stale-stage sweep (§11.3);
the **writer write-mutex claim corrected** (the codebase's only mutex is the workout screen's
private ViewModel lock — the single consistent SQLite read transaction is the entire snapshot
guarantee, §11.3); **full-restore preference failure semantics** (preferences applied after the DB
commit with honest partial reporting — no cross-store atomicity, §11.4.1); seven mandatory
round-trip regression scenarios (§11.4.4); and current-status corrections (Task 7 implemented and
accepted; schema version 2 throughout). The FINAL design-correction pass the same day resolved the
six remaining findings: **merge concurrency** (Pass C computes the plan against ONE consistent
local read-transaction snapshot and records baseline full-digest fingerprints on disk; Pass D
re-verifies them and re-validates the merged graph inside the write transaction before the first
write — any relevant local change aborts with zero writes and a typed "data changed while
reviewing" message; no lock is held across the confirmation dialog, §11.4.2/§11.4.3);
**strictly bounded heap** (parent groups — including huge session subtrees and set collections —
process as O(1)-heap streaming state machines over two exact disk-backed index layouts with a
fixed-budget external sort; the temp-storage precheck was recomputed: the old 3× estimate is
withdrawn, §11.4.3); **L1 allowlist tightened** (rep targets
are allowed ONLY under the frozen built-in TIMED provenance conditions — DURATION/
NO_EXTERNAL_LOAD/NONE snapshot triple, `isCustom = false`, legacy `exerciseType = TIMED`, fixed
catalog UUID — rep targets on any other DURATION exercise reject the file); **L2 limitation made
explicit** (no migration marker exists, so any structurally valid L2 record may be an
unverifiable third-party record; the disclosure describes them as legacy-compatible anomalies,
never definitely-migrated data); **DataStore-atomic preference restore** (the three portable
settings apply in ONE DataStore update — all three together or none — atomic within DataStore but
not with the Room transaction, §11.4.1); and the stale §24A.4 migration comment fixed (now reads
IMPLEMENTED AND SHIPPED). The TECHNICAL CORRECTION pass the same day then resolved two remaining
findings: **the temp-storage bound no longer assumes the local-state baseline is bounded by the
incoming payload** — a small backup can conflict with a very large existing local session, so the
baseline size `B` is a separate term: worst-case staging is `6.2 × P + B + 16 MiB`, enforced by
dynamic free-space checks (a payload-bound floor before staging — later resequenced by the final
design-correction pass below, per-batch rechecks during Pass C
with a typed insufficient-storage failure and full cleanup, and a known-`B` recheck before Pass
D); the earlier `8 × P + 16 MiB` figure is explicitly not claimed to cover arbitrarily large local
conflict groups (§11.4.3). And the **stale-plan baseline now records explicit expected-absent
preconditions** for every incoming key planned as an insert (all seven entity types — table row
counts alone are blind to a count-neutral concurrent insert+delete) and uses **full 32-byte
SHA-256 digests** instead of 8-byte truncations; Pass D queries the current database for every
expected-absent key and aborts before the first mutation if any has appeared (§11.4.2/§11.4.3;
§11.4.4 scenarios 19–21). The final design-correction pass the same day then resolved the last
two findings: **the pre-staging storage check was resequenced so `P` is actually knowable when
it is checked** — the container header has no plaintext-length field and SAF sizes are untrusted,
so the SAF source is now read exactly ONCE into a private encrypted stage file (byte-counted
ceiling + incremental per-batch free-space checks), `P` is derived exactly from the staged
container length (`P = C − 58`), and the `6.2 × P + 16 MiB + C` floor is enforced before the
decrypted stage file and every later temp file is created — the earlier "no stage file before
the P-based check" wording is withdrawn (§11.4 step 1/§11.4.3); **and the staging formula is
explicitly relabeled the temporary staging-file storage requirement only** — it does not bound
SQLCipher/SQLite journal/WAL growth or database-page changes during Pass D, which instead rely
on the all-or-nothing transaction rollback, with a required fault-injection regression test for
a transaction-time write failure after at least one attempted mutation (§11.4.3/§11.4.4
scenario 22 — a simulated write failure, explicitly distinct from any real-ENOSPC test).
**Task 8 implementation has NOT started and is NOT
authorized**.
Open owner decisions: **D-T7-5** (the `.fitlog` v2 payload policy — PROPOSED with the dual-version
anomaly-allowance recommendation, including the corrected v1 upgrade rule: legacy `TIMED`
exercises import as `DURATION` with NULL durations, matching the shipped migration, the
§11.2.2.1 legacy-anomaly limitations the owner must acknowledge, and the final-pass narrowing:
L1 allowed only under the frozen built-in TIMED provenance conditions, with the explicit L2
external-provenance limitation — unverifiable third-party L2 records are accepted by shape —
which the owner must explicitly acknowledge), **D-T8-1** (passphrase
minimum-length policy — 12 Unicode code points recommended), **D-T8-2** (JSON export
importability — recommended export-only),
and **D-T8-3** (container header length correction: the approved spec's field sizes sum to 42
bytes, not 40 — arithmetic fix, zero compatibility impact since no `.fitlog` file ever shipped).
Task sequence (7 = timed exercises, 8 = backup/restore, 9 = final QA) is **approved** (D-T7-6 —
milestone sequence only); Tasks 8/9 are not authorized. Task 9 remains unauthorized.

**Task 7 (accepted) — timed exercise support ships**
(record actual duration in seconds per set, e.g. planks, wall sits, Spanish squats; resolves plan
KI-9). The schema is now **version 2** via an additive, `MigrationTestHelper`-proven migration
(12 new columns + 5 backfills — no existing value is ever rewritten). Every exercise now carries
three independent dimensions — measurement mode (`REPS` / `DURATION` / `REPS_AND_DURATION`), load
handling (`load_mode`), and weight convention — with `exercise_type` retained only as a
deprecated legacy classification, and each session exercise freezes its measurement/load
configuration in immutable `session_exercises` snapshots so historical sessions are never
reinterpreted by later library edits. The workout screen logs durations as plain integer seconds
with ±5 s steppers (no stopwatch — deferred by D-T7-3), per-set target ranges, and honest
per-channel hints; routine templates carry duration defaults; History displays and edits
durations; and Progress gains a duration progression chart (exact target-duration buckets +
explicit Unspecified series) and longest-duration records — fully separated from rep/weight
analytics (no channel mixing, no 1RM from durations). Existing built-in TIMED exercises (Plank,
cardio machines) became duration-loggable through the backfill without being renamed or re-typed.

Earlier: Task 6 complete, including the corrective pass (pending workout weight buffers
survive kg/lb preference changes; commit a3ec628) and the final corrective pass (the pending
weight lifecycle is race-safe — a committed/stepper-flushed weight can never be overridden by a
stale pending value; commit 2c99c34) — analytics and charts on real persisted data
(schema was version 1 at that milestone). The Progress tab now has a real exercise-progression view: pick any exercise you have
logged (archived/custom included) and see its history as a multi-series line chart — one series per
exact target rep-range bucket, with `(null, null)` target ranges kept as an explicit, separately
labeled "Unspecified" series (never merged into a range). Every point is the **highest completed
working-set weight** for that bucket on that session's local day — warm-up sets, incomplete sets,
and weightless sets are excluded — and tapping a point shows date, weight in your selected unit,
the range, actual reps, and a "+N tied sets" note (also mirrored as a text card, since the chart
itself is canvas-drawn). An always-visible text legend (theme-token colors, stable order) toggles
each series' visibility. Below the chart: personal records per rep-range bucket and per actual-reps
count, plus **estimated 1RM values that are clearly labelled as Epley estimates, not actual lifts**
— recalculated on demand, never persisted. 1M/3M/6M/1Y/ALL date filters (calendar-correct month
boundaries) work independently on the exercise and bodyweight charts; the bodyweight chart plots
your actual irregular measurement instants, reports the change over the selected period (last −
first), and always computes latest/previous/difference from the FULL dataset. Personal records,
1RM, and charts are computed from the authoritative set rows — there is no separate PR table.
**The kg/lb display preference is now real (resolves plan KI-8):** Settings switches between
kilograms (default) and pounds, the choice persists, and every weight-bearing surface — workout
entry and steppers, session detail, Home, bodyweight, Progress, history — displays and accepts
input in the selected unit. Conversion happens only at the UI boundary: the database keeps
canonical unrounded kilograms and switching units never rewrites stored values. The optional
7-day rolling average on the bodyweight chart is deliberately deferred (documented in plan §24.1).
Task 6 was reviewed and formally accepted (baseline `5a0956c`).

Earlier: Task 5 complete **and corrected** — history, historical editing, bodyweight
tracking, and real Home summaries on persisted data. The History tab lists completed workouts
newest-first with duration, exercise count, and completed-set counts (unfinished sessions never
appear); every session opens into a compact logbook detail showing every set, target range,
warm-up flag, and completed state; **any completed workout can now be edited or deleted from
History** (resolves plan KI-10) — editing reuses the Task 4 autosave editor but can never reopen
the session, move its `started_at`/`completed_at`, or re-point its routine provenance, and
deletion requires an explicit confirmation and removes only the session and its owned rows. The
authorized corrective pass (2026-12-07) hardened historical editing: **every way of leaving the
editor — Done, top-bar back, summary Done, and the system/gesture back — flushes pending debounced
edits to the database before navigating**, so the last edit can never be silently discarded;
invalid text blocks the exit (inline error, buffer kept) and a failed write keeps you in the
editor with your text intact. The authorized corrective follow-up (2026-12-07) closed the window
that fix left open: **the editor is locked while the exit flush is in flight** — every control
disables (`isExiting`) and every mutation callback is guarded, so an edit landing mid-flush can
no longer schedule a debounce job the exit would cancel; exit routes stay tappable (re-entry is
idempotent) and a failed flush restores editability with your text intact. The authorized final
polish pass (2026-12-08) completed the Task 5 workout-screen UX: transient overlays (exercise
picker, set-details sheet, removal confirmations) are dismissed as soon as an exit starts, and
one-shot messages (save errors, blocked-exit validation, "Workout finished") now actually
present — they are queued through a single event stream collected by one screen-level effect, in
order (resolves plan KI-11). The authorized final corrective pass (2026-12-08) then made that
stream lifecycle-aware: a `replay = 0` SharedFlow with suspending delivery, collected only while
the workout screen is at least STARTED, so a message emitted while the screen is inactive (e.g.
after switching tabs) is discarded for good and can never resurface when you come back. Progress has a real
bodyweight section: add/edit/delete measurements with irregular local date/times preserved at
millisecond precision, latest-vs-previous difference by timestamp (never insertion order), and
"first measurement" instead of a fake zero. Home shows the last completed workout and the latest
bodyweight from reactive database queries — no demo data. Schema was version 1 at that milestone
(Task 7 moved it to version 2 — see above). Weights are
stored in kilograms (the kg/lb display preference landed in Task 6 — see above).

Earlier: Task 4 complete **and corrected** — workout execution on real persisted data:
start a workout from a routine, empty, or a previous session; log sets with direct entry or ±
steppers; explicit completion and warm-up distinction; per-set target range and RIR; autosave
straight to the encrypted database with recovery after process death; finish to an honest summary.
The authorized corrective review (2026-12-06) hardened three verified behaviors:
**reordering exercises never destroys logged set data**, **finishing flushes every pending edit
before completing**, and **the one-active-workout policy is enforced at the database transaction
boundary**.

Earlier: Task 3 — exercise library and routine templates on real persisted
data. The frozen 53-exercise built-in catalog (fixed UUIDs, idempotent seeding, schema stays
version 1), the exercise library (search + category filtering, custom-exercise
create/edit/archive, built-ins rename/archive-only), and routine templates (create/rename/
edit/reorder/duplicate/delete-with-confirmation, per-exercise default sets / target rep range /
rest, add-exercise picker) are implemented and verified on the API 24 + API 31 emulators.
Routine edits never touch completed sessions (provenance-only `routine_id` + frozen name
snapshot). LiftLog keeps **one** in-progress workout: starting another while one is unfinished
prompts you to resume or finish it instead of silently creating a second active session.
Exercise-progression charts, bodyweight charts, backup/restore, and the retro style remained
later tasks at that point (charts arrived in Task 6; backup/restore and the retro style are later
tasks).

## Backup and restore

LiftLog can export your complete data — workouts, exercises, routines, bodyweight
measurements, and preferences — to a user-chosen JSON file, and restore from such a file by
replacing all data on the device. **Backup files are not encrypted**: anyone with the file
can read your workouts, so store it somewhere you trust. Format, sequences, and validation
rules: [BACKUP.md](BACKUP.md).

## Documentation (source of truth)

- [`LIFTLOG_PROJECT_PLAN.md`](LIFTLOG_PROJECT_PLAN.md) — product requirements, task plan, living status, decision log.
- [`ARCHITECTURE.md`](ARCHITECTURE.md) — approved technical architecture (decisions D1–D5 recorded 2026-12-05).

## Supported Android versions

| | Value | Notes |
|---|---|---|
| `minSdk` | **24** (Android 7.0) | Approved decision **D1** (2026-12-05); Stack A. API 23 is not targeted. |
| `compileSdk` | **37** (+ `compileSdkMinor = 2` → platform `android-37.2`) | Compose UI 1.13.1 requires compiling against API ≥ 37.1; AGP build directive, recorded in Task 1. |
| `targetSdk` | **37** | Per documented policy (latest stable). |
| Tested on | API 24 emulator (arm64), API 31 / Android 12 emulator (arm64) | Install + launch + navigation + dark-preference persistence verified 2026-12-05; Task 3 flows + instrumentation suites (50/50) verified 2026-12-06 UTC; Task 4 workout flows + full suites (75/75) and a force-stop/relaunch recovery smoke verified 2026-12-06 UTC; Task 4 corrective review — suites (86/86 on each emulator, fresh cold-booted) + production smoke (lossless reorder, type-then-finish persistence, double-start refusal) verified 2026-12-06 UTC; Task 5 — suites (**113/113 on each emulator**, fresh cold-booted, final sources) + adb-driven production smoke (multi-session History order, edit-from-History persistence through force-stop/relaunch, routine-provenance and sibling-session invariants, delete scoping, bodyweight add/edit/delete with non-chronological irregular timestamps, Home summaries, unfinished-workout exclusion/resume) verified 2026-12-06/07 UTC; Task 5 corrective pass — suites (**119/119 on each emulator**, fresh cold-booted, final sources) + production smoke (immediate Done/Back/system-back after editing persisted, invalid-input exit blocking) verified 2026-12-07 UTC; Task 5 corrective follow-up — suites (**122/122 on each emulator**, fresh cold-booted, final sources) + production smoke (immediate-Back edit persisted through resume, editor locked only while the flush is in flight, completed-edit through Done with frozen timestamps) verified 2026-12-07/08 UTC; Task 5 final corrective pass (lifecycle-aware snackbar event stream) — 77/77 JVM unit tests, suites (**135/135 on each emulator**, final sources) + adb-driven production smoke (**8/8 checks each emulator**: invalid-weight inline error and blocked-exit gate snackbar, corrected value flushed on exit and surviving resume, stale-message guard after finish + tab-switch with no resurfaced snackbar, clean finish with summary; 0 fatal exceptions) verified 2026-12-09 UTC; Task 6 (analytics and charts, then its corrective pass) — 127/127 JVM, suites 150/150 then **158/158 on each emulator** including Task6WeightUnitTransitionTest 8 + adb-driven production smoke, verified 2026-12-09 UTC; Task 6 final corrective pass (pending-weight lifecycle made race-safe) — 127/127 JVM, suites (**164/164 on each emulator**, final sources) + adb-driven production smoke (**11/11 checks each emulator**: a committed text edit followed by a stepper update survives the kg→lb switch, finish / safe-exit / historical-edit flushes retain the stepper value, the exact canonical kilogram value survives the full kg→lb→kg round trip; 0 fatal exceptions) verified 2026-12-09 UTC; Task 6 final corrective pass defect 2 (stepper writes protected from newer text edits) — 127/127 JVM, suites (**169/169 on each emulator**, final sources, incl. new `Task6StepperRaceTest` 5) + adb-driven production smoke (**19/19 checks each emulator**: newer edit typed during the stepper's persistence window survives and is committed, kg→lb after the race, finish and safe-exit-after-race retain the newer value; 0 fatal exceptions) verified 2026-12-10 UTC; Task 7 (timed exercise support) — **148/148 JVM**, suites (**186/186 on each emulator**, final sources, incl. `SchemaMigrationTest` on a representative all-five-legacy-types v1 fixture, `Task7WorkoutTest` 11, `Task7UiTest` 3) + adb-driven production smoke (**11/11 checks each emulator**: catalog Plank logs typed 38 s + stepper 43 s, no reps field on a DURATION set, duration progression chart + longest-duration records, History detail shows 43 s, the exercise editor exposes the independent load/measurement pickers; 0 fatal exceptions) verified 2026-12-10 UTC; Task 7 corrective pass (duration stepper data loss prevented — typed-input base + stale-callback guard) — **148/148 JVM**, suites (**196/196 on each emulator**, final sources, incl. new `Task7DurationStepperRaceTest` 10) + adb-driven production smoke on each emulator (typed 45 s over stored 30 s + immediate `+5` shows and persists 50; newer edit typed during the stepper's persistence window survives and is what exit/finish persists; finish/exit flush the latest pending duration edit and History shows it; 0 fatal exceptions) verified 2026-12-10 UTC; Task 7 follow-up corrective pass (newer invalid and empty duration edits preserved — all-edits per-set text-edit identity in the duration stepper guard) — **148/148 JVM**, suites (**201/201 on each emulator**, final sources, incl. new `Task7DurationEditIdentityRaceTest` 5; existing `Task7DurationStepperRaceTest` 10 retained unchanged and passing) + lint 0 errors (2 pre-existing dependency-version notices) + `assembleDebug` OK + install/launch smoke on the API 24 emulator (0 fatal exceptions; the invalid/empty races are reproduced deterministically by the instrumentation suite through the real production path rather than by adb-latency UI smoke) verified 2026-12-10 UTC; schema is now **version 2** (additive migration, `2.json` committed); release build not run (remains a Task 9 gate — renumbered 2026-12-10, formerly "Task 8"); no physical device used. |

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
./gradlew assembleDebug        # ✅ VERIFIED 2026-12-06 UTC (Task 3) — BUILD SUCCESSFUL;
                               #    APK at app/build/outputs/apk/debug/app-debug.apk
                               #    (includes libsqlcipher.so for all 4 ABIs)
./gradlew testDebugUnitTest    # ✅ VERIFIED 2026-12-09 UTC (Task 6 final corrective pass) — 127/127
                               #    JVM unit tests pass (repository validation 21 + chart
                               #     aggregation 13 + records/1RM 9 + date-range filters 8 +
                               #     weight-unit conversion 9 + chart tooltip content 6 +
                               #     bodyweight analytics 6 + bodyweight input/DST conversion
                               #     11 + workout domain/prefill 8 + workout input parsing 8 +
                               #     finish/exit validation gate 7 + seed-catalog contract 7 +
                               #     exercise filtering 6 + dark-theme resolution 3 + palette
                               #     WCAG contrast guards 5)
./gradlew lintDebug            # ✅ VERIFIED 2026-12-09 UTC (Task 6 final corrective pass) — 0 errors
                               #    (known intentional informational notes unchanged: Gradle 9.9.3
                               #     available — 9.6.0 is the AGP-9.5-blessed wrapper version;
                               #     androidx.sqlite 2.7.1 available — 2.7.0 is the documented
                               #     SQLCipher pairing)
./gradlew connectedDebugAndroidTest
                               # ✅ VERIFIED 2026-12-09 20:30 UTC (Task 6 FINAL corrective pass,
                               #    commit 2c99c34) — 164/164 instrumentation tests on EACH of
                               #    the API 24 (7.0) and API 31 (12) arm64 emulators:
                               #    the previous 158 (below) + Task6PendingWeightLifecycleTest 6
                               #    (ViewModel-level, real DataStore settings flow and harness
                               #    database: a committed text edit followed by a stepper update
                               #    survives the kg→lb→kg switch with the stored value untouched,
                               #    the stepper value survives finish, safe exit, and the
                               #    historical-edit flush with frozen session identity/timestamps,
                               #    an older commit queued on the write mutex cannot clear a
                               #    newer edit's pending canonical value (asserted directly via
                               #    the pendingWeightKgForTesting seam) and the system converges
                               #    on the newer value, and the bit-exact canonical kilogram value
                               #    stays authoritative through unit transitions after commit
                               #    retirement).
                               #    Task 6 corrective-pass record (2026-12-09 17:05 UTC,
                               #    commit a3ec628) — 158/158 instrumentation tests on EACH of
                               #    the API 24 (7.0) and API 31 (12) arm64 emulators:
                               #    the previous 150 (below) + Task6WeightUnitTransitionTest 8
                               #    (ViewModel-level, real DataStore settings flow: valid pending
                               #    weight edit preserved across kg→lb and lb→kg with bit-exact
                               #    canonical kilogram persistence, invalid and empty buffers kept
                               #    verbatim with their validation state, debounce job racing a
                               #    unit change converges on the typed kilograms in both
                               #    interleavings, rapid consecutive kg→lb→kg changes converge
                               #    deterministically, transition alters no stored value and no
                               #    unrelated set/session field or timestamp; verified to fail
                               #    against the pre-fix buffer-rebuild behavior).
                               #    Task 6 record (2026-12-09 06:30 UTC) —
                               #    150/150 instrumentation tests on EACH of
                               #    the API 24 (7.0) and API 31 (12) arm64 emulators:
                               #    all Task 2–5 suites (below) + Task 6
                               #    (AnalyticsTask6Test 7: SQL-boundary eligibility, exact-pair
                               #    bucket isolation, Unspecified series, tie handling,
                               #    archived/custom exercises; AnalyticsPerformanceTest 1:
                               #    1,200-session synthetic history over 3 years; Task6UiTest 7:
                               #    chart + legend toggles incl. all-hidden recovery, records +
                               #    labelled 1RM, date filters, bodyweight chart + full-dataset
                               #    summary, kg→lb→kg with canonical kilograms unchanged,
                               #    workout entry in pounds persisting canonical kilograms).
                               #    Task 5 corrective-follow-up record (2026-12-08 00:09 UTC):
                               #    122/122 on EACH of
                               #    the API 24 (7.0) and API 31 (12) arm64 emulators (fresh
                               #    cold-booted):
                               #    Task 2 foundation (SQLCipher encryption proof, Keystore key
                               #    lifecycle + RecoveryRequired, Room schema contract, FK
                               #    cascade/restrict + transaction rollback, CRUD, reopen
                               #    read-back) + Task 3 (catalog seeding idempotency, routine
                               #    templates, history-preservation invariants) + Task 4
                               #    (WorkoutTask4Test 15, ActiveWorkoutUiTest 10) + Task 4
                               #    corrective (Task4CorrectiveTest 8, Task4CorrectiveUiTest 3)
                               #    + Task 5 (HistoryTask5Test 10: history ordering/counts,
                               #    edit identity + provenance + sibling-session invariants,
                               #    delete scoping, encrypted close/reopen; BodyweightTask5Test
                               #    7: CRUD, irregular-timestamp precision, timestamp-ordered
                               #    latest/previous, validation; Task5UiTest 10 Compose UI flows:
                               #    history/detail/edit/delete, bodyweight CRUD + summary,
                               #    Home summaries, recreation persistence) + Task 5 corrective
                               #    (Task5CorrectiveUiTest 6: immediate-Done flush for values and
                               #    notes, top-bar + system-back flush, invalid-input exit
                               #    blocking, persistence-failure blocking, identity/timestamp/
                               #    provenance preservation) + Task 5 corrective follow-up
                               #    (Task5ExitLockUiTest 2: every editor control locked and
                               #    immutable while the exit flush is in flight while exit
                               #    routes stay enabled, failed flush restores editability with
                               #    the text intact and a corrected retry persists;
                               #    Task5ExitLockViewModelTest 1: all 24 callbacks guarded while
                               #    the write mutex is held). Requires a booted
                               #    emulator (see below); emulators were shut down after the run.
```

Install and launch on a connected device/emulator:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.liftlog.app/.MainActivity
```
✅ Verified on API 24 and API 31 (arm64) emulators: app installs, launches, resumes, all five
navigation tabs render, no fatal exceptions in logcat; dark appearance preference persisted
across force-stop and reinstall (DataStore). Task 4 production smoke (2026-12-06 UTC, adb-driven
against the **production** app and database): start an empty workout, add a catalog exercise, add
three sets, log weight/reps, mark a warm-up and complete a set, leave the screen, `am
force-stop`, relaunch → the unfinished workout is offered for resume and every logged value, the
warm-up flag, and the completion flag are intact; finish → summary with duration and
completed/incomplete counts; relaunch again → "No workout in progress" and the finished session
is offered as previous-session history — 0 fatal exceptions.
Task 5 production smoke (2026-12-06/07 UTC, adb-driven against the **production** app and
database, fresh installs on fresh cold-booted emulators): two completed workouts appear in
History newest-first; a workout is edited from History (weight persisted) and survives
`am force-stop`/relaunch with the same identity; two further sessions started from one routine —
editing the newer one leaves the older one and the routine's defaults untouched; deleting one
session removes only it (cancel performs no write); two bodyweight measurements with irregular
dates inserted non-chronologically produce the correct latest/previous/difference, and editing
and deleting the latest recalculate the summary; Home shows the last workout and bodyweight and
both tap targets navigate; an unfinished workout is absent from History and offered for resume in
Train — 0 fatal exceptions.
Task 5 corrective-pass smoke (2026-12-07 UTC, adb-driven against the **production** app and
database, fresh installs on fresh cold-booted emulators): a finished workout is edited from
History and **Done tapped immediately** after a weight change → the new weight persists and the
Started/Finished timestamps stay frozen; reps changed and the **top-bar Back tapped immediately**
→ persisted; weight changed and the **system back** used → persisted; an invalid weight **blocks
the exit** with the inline error and the buffer retained, and correcting it unblocks the exit with
the corrected value stored; `am force-stop`/relaunch reloads every edited value — 0 fatal
exceptions.
Task 5 corrective-follow-up smoke (2026-12-08 00:09 UTC, adb-driven against the **production** app
and database, fresh installs on fresh cold-booted emulators): an empty workout's weight/reps were
typed and the **top-bar Back tapped immediately** → the exit flush persisted them and Train
offered the workout for resume; **resume showed the typed values in enabled fields** (the editor
is locked only while the flush is in flight — normal editing is never locked); the finished
workout was edited from History (**weight → 88, Done tapped immediately**) → the detail reloaded
88 with the Started/Finished timestamps unchanged; `am force-stop`/relaunch reloaded the corrected
weight — 0 fatal exceptions.
Task 6 production smoke (2026-12-09 UTC, adb-driven against the **production** app and database,
fresh installs on both emulators): Settings switched kilograms → pounds → kilograms; an empty
workout logged Bench Press 80 kg × 5, the set was completed, and the session finished; Progress
offered the exercise in the picker and rendered its progression chart with the "Best working-set
weight" record and the "Estimated 1RM (Epley estimate — not an actual lift)" card; all five date
filters (1M/3M/6M/1Y/ALL) applied to the exercise chart; a bodyweight measurement (82.5 kg) was
saved, charted, and filtered; switching to pounds converted every display (82.5 kg → 181.9 lb) and
back **without changing the stored kilogram value**; the History detail showed the logged set in
the selected unit — 0 fatal exceptions on both devices.
Task 6 corrective-pass production smoke (2026-12-09 17:15 UTC, adb-driven against the **production** app
and database, fresh installs + `pm clear` on both emulators): an empty workout's Bench Press set
was given a typed weight (137 kg), Settings switched kilograms → pounds, and re-entering the
unfinished workout showed the typed value intact — converted to "302.03 lb" with the stepper
labels switched to pounds (the pending/just-typed weight was never replaced by the previously
stored value); finishing the workout showed "Set 1 · 302 lb" in the History detail; switching
back to kilograms showed "Set 1 · 137 kg" — the canonical kilogram value survived the full
kg→lb→kg round trip — 0 fatal exceptions on both devices.
Task 6 final-corrective-pass production smoke (2026-12-09 20:30 UTC, adb-driven against the
**production** app and database, fresh installs + `pm clear` on both emulators, **11/11 checks
each**): an empty workout's Bench Press set was given a typed weight (80 kg) and the debounced
commit persisted it; the stepper then updated the same set to 82.5 kg; switching Settings
kilograms → pounds and re-entering the workout rendered **"181.88 lb"** — the stepper value, never
the stale committed text (which would have rendered "176.37 lb"); finishing the workout showed
"Set 1 · 181.9 lb" in the History detail and switching back to kilograms showed **"82.5 kg"** —
the canonical kilogram value intact through the full round trip; a second workout (typed 60 kg,
committed, stepper to 62.5 kg) was left with the **system back** — the safe-exit flush retained
62.5 kg on resume (the stale typed 60 never overwrote it) and the workout then finished cleanly;
0 fatal exceptions on both devices. Three smoke-script bugs (not app defects) were found and fixed
before the final pass: an ERE-unescaped `(` in the picker pattern, a stale `uiautomator dump`
being re-read after a failed dump, and — on the API 24 emulator only — the soft keyboard staying
open over the bottom nav after stepper taps (swallowed tab taps; now detected via `dumpsys
input_method`). The API 31 emulator's first two smoke runs failed the last check on a
script-side misclick (tapping a wide clickable container's center instead of the button label);
the corrected script passed 11/11 on the first run on both emulators.
Task 6 final-corrective-pass defect-2 production smoke (2026-12-10, adb-driven against the
**production** app and database, fresh `pm clear` on both emulators, **19/19 checks each**):
an empty workout's Bench Press set was given a typed weight (80 kg, debounced commit persisted),
the stepper updated it to 82.5 kg, and a NEWER weight (85 kg) was typed immediately while the
stepper's persistence window was open (guest CPU burners stretch the window so the entry lands
mid-flight) — the field converged on **85** and stayed there; switching Settings kilograms →
pounds rendered **"187.39"** (85 kg) — never the stepper's 82.5 kg ("181.88") — and back to
kilograms showed **"85"**; finishing showed **"85 kg"** in the History detail (the stored canonical
kilogram value proven through the lb rendering and the detail view); a second workout (typed 60,
stepper to 62.5, raced to 65) was left with the **system back** — the safe-exit flush retained
**65** on resume (never 62.5 or 60) and the workout then finished cleanly; 0 fatal exceptions on
both devices. The deterministic interleaving itself (stepper suspended at a controlled point, newer
edit entered, stepper released) is covered by `Task6StepperRaceTest`, whose discriminating power
was proven against the pre-fix behavior (3/5 tests fail with the guard reverted). Smoke-script
issues found and fixed along the way (not app defects): the keyboard covering the bottom nav
before tab taps, the Train tab showing the resume card instead of the live editor after a Settings
round trip, and the finish button needing a list scroll on the smaller/slower API 24 window.

Create a local test emulator (verified 2026-12-05):

```bash
sdkmanager "emulator" "system-images;android-31;google_apis;arm64-v8a"
avdmanager create avd -n liftlog_api31 -k "system-images;android-31;google_apis;arm64-v8a" -d medium_phone
$ANDROID_HOME/emulator/emulator -avd liftlog_api31   # add -no-window for headless CI-style use
```

Release builds (`./gradlew assembleRelease`) are **not** part of Tasks 1–3; release hardening
(minify/shrinking, signing) is a Task 9 gate (`ARCHITECTURE.md` §15; renumbered 2026-12-10 —
formerly "Task 8").

## Project layout

```
app/schemas/                            # Committed Room schema exports (v1 + v2 = schema contract)
app/src/main/java/com/liftlog/app/
├── LiftLogApp.kt / MainActivity.kt     # Application + AppContainer (manual DI; internal test
│                                       #   seam swaps isolated containers in UI tests); activity
├── data/prefs/                         # SettingsRepository (DataStore: appearance, visual style,
│                                       #   weight units — Task 6)
├── data/db/                            # LiftLogDatabase (v2), entities, DAOs, LiftLogDatabaseFactory
│                                       #   (SQLCipher SupportOpenHelperFactory + safe-open probe),
│                                       #   DatabaseUnusableException (RecoveryRequired contract),
│                                       #   SeedExercises (frozen 53-exercise catalog, fixed UUIDs)
├── data/crypto/                        # KeystoreKeyManager (AES-256-GCM wrap key), WrappedDbKeyStore
│                                       #   (files/db_key.enc), DatabaseKeyProvider (§9.2 lifecycle)
├── data/repo/                          # Repository interfaces + Room implementations + Validation
│                                       #   (§5.3 invariants + Task 3 type/convention consistency +
│                                       #    Task 4 workout workflows and ordering invariants;
│                                       #    Room cannot express SQLite CHECKs — KI-7)
├── domain/model/                       # Pure domain models + enums (Exercise, Routine, Session,
│                                       #   SetEntry, Bodyweight, preferences, record IDs) +
│                                       #   Task 4 pure logic (prefill merge, summary/counts,
│                                       #   duration, target-range resolution)
├── domain/analytics/                   # Pure bodyweight analytics (sortedNewestFirst,
│                                       #   latestAndPrevious, differenceKg, periodChangeKg —
│                                       #   Tasks 5–6) + chart aggregation (ChartAggregator),
│                                       #   records/Epley 1RM (RecordsAnalyzer), calendar
│                                       #   date-range filters (DateRangeFilter) — Task 6
└── ui/
    ├── theme/                          # Design tokens: colors (Modern/Retro × light/dark),
    │                                   #   typography (tabular numerals), spacing, shapes, theme resolver
    ├── nav/                            # Type-safe routes + bottom-nav shell + Task 3/5 sub-destinations
    │                                   #   (incl. SessionDetail + EditCompletedWorkout on the History tab)
    ├── components/                     # Shared composables (SectionCard, DemoBadge, MiniTag,
    │                                   #   BackTopBar, ScreenStates, ExerciseLabels, ExerciseFilter,
    │                                   #   charts/LiftLogChart — the single Vico adapter + legend)
    ├── home/                           # Home over real data (Task 5): last-workout + bodyweight
    │                                   #   summary cards, reactive; demo cards removed
    ├── progress/                       # Progress (Tasks 5–6): bodyweight CRUD + latest/previous
    │                                   #   summary + bodyweight chart with date filters; exercise
    │                                   #   progression screen (picker, multi-series Vico chart,
    │                                   #   legend toggles, records + labelled 1RM estimates)
    ├── history/                        # History list, session detail, delete confirmation (Task 5);
    │                                   #   completed-session editing reuses ui/workout via a History
    │                                   #   route that never touches the active-workout flow
    ├── train/                          # Routine list over real persisted data (Task 3)
    ├── routines/                       # Routine editor: slots, defaults, reorder, duplicate, delete
    ├── exerciselibrary/                # Library browser + exercise editor (create/edit/archive)
    ├── bodyweight/                     # Bodyweight input parsing + local↔UTC conversion (Calendar-based,
    │                                   #   DST gap/overlap documented — Task 5)
    └── settings/                       # Settings (+ SettingsViewModel); exercise-library row real
app/src/test/                           # JVM unit tests (validation incl. seed-catalog contract,
                                        #   theme resolution, palette contrast, exercise filtering,
                                        #   workout prefill/summary rules, numeric-input parsing,
                                        #   bodyweight analytics + local↔UTC/DST conversion,
                                        #   chart aggregation/records/date filters/weight units/
                                        #   tooltip content — Task 6)
app/src/androidTest/                    # Instrumentation tests (encryption proof, key lifecycle,
                                        #   schema contract, FK/transaction behavior, CRUD, catalog
                                        #   seeding, routine templates, history preservation,
                                        #   workout execution, history summary queries, bodyweight
                                        #   CRUD/ordering rules, exit-flush/exit-lock regression,
                                        #   Compose UI flows on isolated test databases, analytics
                                        #   queries + 1,200-session performance test — Task 6)
app/src/debug/                          # Debug-variant-only host activity (DebugTestHostActivity)
                                        #   giving Compose UI tests a clean window — the production
                                        #   MainActivity sets content in onCreate and cannot be
                                        #   composed over; merged into the debug manifest only,
                                        #   never in release
```

## Notes

- **Seeding lifecycle (Task 3):** the built-in catalog ships as a frozen constant table
  (`data/db/SeedExercises.kt` — fixed UUIDs, frozen timestamp) and is populated by
  `ExerciseRepository.ensureCatalogSeeded()`, an idempotent `INSERT OR IGNORE` that runs when a
  feature first needs the catalog. The schema was at **version 1** when seeding landed (no
  migration, no `onCreate`-only seeding), so databases created during earlier development are
  populated too; re-running seeding never overwrites user edits, archived state, or custom
  exercises (Task 7's v1 → v2 migration backfills the new configuration columns for seeded
  rows without touching names/flags). Details:
  `ARCHITECTURE.md` §5.4/§5.5 and plan §27 decision log.
- Demo/placeholder content on screens is explicitly badged "DEMO DATA" and is removed or put
  behind an explicit demo mechanism in Task 9 (plan §26). Workout execution is real since Task 4;
  Home, Progress, and History are real since Task 5. The only remaining demo content is the
  exercise-progression chart card on Progress (Task 6). Plan KI-10 (finished workouts could not be
  edited/deleted from History) is resolved: every completed session can be opened, edited, and
  deleted from its History detail.
- **Units:** the database stores canonical unrounded kilograms; the kg/lb display preference
  (Task 6, resolves plan KI-8) converts at the UI boundary only — Settings switches kilograms
  (default) and pounds, and switching units never rewrites stored values. Durations are stored as
  canonical integer seconds with display-only `m:ss`-style formatting (Task 7).
- **Timed exercises (Task 7 — shipped 2026-12-10, resolves plan KI-9):** duration logging is
  first-class. The measurement model has three independent dimensions (`measurement_mode`,
  `load_mode`, the existing `weight_convention`; `exercise_type` is a deprecated legacy
  classification that is never rewritten), sets carry first-class duration columns (integer
  seconds, 1…86 400 s band), and every session exercise freezes its measurement/load
  configuration in immutable `session_exercises` snapshots. Shipped via the additive Room
  v1 → v2 migration (12 columns + 5 backfills), documented in plan §24A and
  `ARCHITECTURE.md` §20. The stopwatch is deferred (D-T7-3) — numeric entry + ±5 s steppers;
  `REPS_AND_DURATION` sets offer both channels with honest captions. The `.fitlog` v2 payload
  policy (D-T7-5) is specified and awaiting owner approval for Task 8 (the serialization
  handoff is documented in plan §24A.8; the Task 8 design proposal is in plan §25 and
  `ARCHITECTURE.md` §10–§15).
- `android:allowBackup="false"` + fully-excluding backup/data-extraction rules are already in
  place and re-verified against the official Auto Backup guide (2026-12-10; `ARCHITECTURE.md`
  §13); the portable encrypted `.fitlog` backup (Task 8 — renumbered 2026-12-10, formerly "Task
  7", sequence approved per D-T7-6) is the only supported cross-device migration path. Its
  payload-schema v2 design (optional duration and measurement/load configuration fields; v1
  payloads upgrade in memory using the shipped migration's per-`exerciseType` mapping — `TIMED`
  → `DURATION` with NULL durations; the 2026-12-10 correction pass added the §11.2.2.1
  legacy-anomaly rules, bounded-memory pipelines, graph-aware merge, seven CSV exports, and the
  corrected BC memory-ceiling constant; the 2026-12-10 follow-up pass extended the §11.2.2.1
  anomaly allowance to BOTH payload versions (the writer serializes live migrated databases that
  already contain those shapes) and added the disk-backed bounded import plan, the backup/restore
  operation mutex, and the §11.4.4 round-trip regression scenarios; the 2026-12-10 FINAL pass
  tightened the L1 allowance to the frozen built-in TIMED provenance conditions, made the L2
  external-provenance limitation explicit, added Pass C/D merge concurrency (stale-plan
  detection), strictly bounded heap for large parent groups, and DataStore-atomic preference
  application) is **specified and awaiting
  owner approval (D-T7-5 — PROPOSED)**; the complete Task 8 design is documented in plan §25 and
  `ARCHITECTURE.md` §10–§15/§20.6, and implementation is not authorized.
- Known accessibility finding KI-6 (plan §29): the approved secondary-text token `#737970`
  measures 4.06:1 on the approved background — below WCAG AA 4.5:1 for normal text; a fix is
  pending user decision.
- Known finding KI-11 (plan §29) is **resolved** (Task 5 final polish, 2026-12-08): save-error
  and one-shot confirmation snackbars were removed within ~1 frame by the consume-then-show
  `LaunchedEffect` pattern (material3 cancels the suspended `showSnackbar` when the caller is
  cancelled — verified from the library sources), so the messages were effectively invisible to
  users and tests. The workout screen now queues one-shot events through a `replay = 0`
  `SharedFlow` (finite buffer with suspending overflow) and collects it inside
  `repeatOnLifecycle(STARTED)` with ONE screen-level collector: every message presents in order
  while the screen is active, consecutive messages queue instead of cancelling the first, an
  over-capacity burst suspends the producer instead of dropping it, and a message emitted while
  the screen is inactive is discarded for good — no stale resurfacing after navigating away and
  back (hardened by the Task 5 final corrective pass, 2026-12-08).
- The database is encrypted at rest with SQLCipher; its 32-byte key is wrapped by an Android
  Keystore AES-256-GCM key and stored (wrapped) in app-private `files/db_key.enc` — never in
  plaintext, never logged (`ARCHITECTURE.md` §9). If the Keystore wrap key is ever lost while a
  database exists, LiftLog raises a `RecoveryRequired` state rather than creating a new database
  over inaccessible data; the portable `.fitlog` backup (Task 8 — renumbered 2026-12-10, formerly
  "Task 7") is the user-controlled recovery
  path. The database is opened lazily, so this state can never crash app startup.
- Room's annotation DSL cannot express SQLite CHECK constraints, so the §5.3 value invariants are
  enforced at the repository validation boundary (`data/repo/Validation.kt`) — see plan KI-7 /
  §27 decision log.