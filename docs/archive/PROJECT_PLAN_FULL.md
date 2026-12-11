> ARCHIVED design history. Not current. See /README.md, /ARCHITECTURE.md and /BACKUP.md for the current docs.
# LiftLog — Product Specification, Development Plan & Living Status

> **Purpose of this document**  
> This is the authoritative source of truth for LiftLog's product requirements, development workflow, task definitions, acceptance criteria, and living project status. The AI development agent must read this file at the start of every development session and update its status sections as work is completed.  
>  
> The repository also maintains `ARCHITECTURE.md` for the approved technical design and `README.md` for setup/build/use instructions. These documents have distinct responsibilities; see Part B. The agent must keep them consistent.

**Product:** LiftLog  
**Platform:** Android  
**Primary language:** Kotlin  
**UI:** Jetpack Compose + Material 3  
**Minimum Android version:** Android 7.0 (API 24) — approved decision D1 (2026-12-05), superseding the original API 23 requirement after dependency-compatibility validation found the current Compose/Navigation/DataStore/Biometric/Vico stack requires API 24 (see §27/§28 and `ARCHITECTURE.md` §2.3)  
**Initial user's test device:** Android 12  
**Data model:** Local-first, offline-capable  
**Working rule:** Implement one milestone at a time. Build, test, review, and commit each milestone before proceeding.

---

# PART A — PRODUCT REQUIREMENTS

## 1. Product vision

LiftLog is a polished personal strength-training and bodyweight tracker. It should combine the speed of a simple gym logbook with useful long-term performance analytics.

The user must be able to:

- Choose exercises from a built-in library or create custom exercises.
- Create reusable workout routines or start an empty workout.
- Log each set individually, with its own weight, actual repetitions, target repetition range, and completion state.
- Review and edit historical workouts.
- Track bodyweight measurements over time.
- View progression charts for individual exercises.
- Plot distinct target-repetition ranges as separate, color-coded series on the same exercise chart.
- Export and transfer all data without relying on a cloud account or the original phone.

The application must work offline. The user owns their data. No account, subscription, cloud service, advertising, or analytics service is required for core functionality.

## 2. Product principles and priorities

Use these priorities to resolve trade-offs, in this order:

1. **Data integrity:** never lose, silently alter, or misrepresent historical workout data.
2. **Fast workout logging:** make entering a set quick, comfortable, and reliable during training.
3. **Meaningful analytics:** preserve target rep ranges and display comparable performance accurately.
4. **Data ownership and portability:** the user must be able to create a portable backup and restore it on another device.
5. **Security and privacy:** protect the database, encryption keys, backups, and exported data.
6. **Visual quality:** deliver a deliberate, cohesive, accessible interface.
7. **Optional enhancements:** add convenience features only after the core experience is reliable.

Do not sacrifice requirements above to implement optional features sooner.

## 3. Visual design language

### 3.1 Overall direction

The default design is **Modern Utility**: an understated, editorial fitness journal / premium training instrument. It should feel deliberately designed, functional, legible, and calm—not like a generic AI-generated dashboard or SaaS template.

The app should also support an optional **Retro Gym Logbook** visual style. This must be implemented as a second theme using the same screens, layouts, behavior, and reusable components. Do not fork the application or maintain two separate sets of screens.

Expose two independent preferences:

- **Visual style:** Modern / Retro.
- **Appearance:** System / Light / Dark.

Implement Modern first. Establish a token-based theme architecture that allows Retro to be added later without rewriting screens. Retro is scheduled for the refinement phase.

### 3.2 Modern Utility palette and treatment

Light palette:

| Token | Value |
|---|---|
| Background | `#F5F4F0` |
| Main surface | `#FFFFFF` |
| Primary text | `#252925` |
| Secondary text | `#737970` |
| Primary accent | `#35634E` |
| Secondary accent | `#A4B69A` |
| Divider | Subtle warm gray |

Dark mode should use deep charcoal/green-tinted backgrounds, restrained surface elevation, and readable off-white text. Avoid pure-black surfaces as the default aesthetic. Maintain accessible contrast.

Visual rules:

- System sans-serif / Roboto typography unless a strong technical reason supports a bundled font.
- Use tabular numerals for weights, reps, sets, dates, and other numerical values.
- Consistent 4dp-based spacing scale, favoring 4dp and 8dp increments.
- Mostly 8–12dp corner radii; avoid making every element a pill or highly rounded card.
- Clear typographic hierarchy, subtle dividers, restrained surfaces, and compact data-dense layouts where useful.
- Solid, understated buttons with clear labels.
- Use meaningful icons from a maintained icon set; do not use emoji as interface icons.

### 3.3 Retro Gym Logbook palette and treatment

Light palette:

| Token | Value |
|---|---|
| Background | `#F1E8D6` |
| Main text | `#28251F` |
| Primary accent | `#C2633C` |
| Secondary accent | `#68734B` |
| Additional accent | `#416A7C` |

Visual rules:

- Warm paper-like surfaces, restrained ink-like text, earthy accents.
- Condensed or characterful headings where practical, paired with a highly readable body typeface.
- Tabular or monospaced numeric treatment for logged values.
- More squared corners, approximately 4–8dp.
- Fine notebook-inspired divider/rule treatments used sparingly.
- Muted chart grid lines and controlled data-series colors.
- No faux paper textures or visual effects that reduce legibility.

### 3.4 Avoid

Do not use:

- Purple/blue AI-style gradients.
- Glassmorphism or translucent floating panels.
- Glowing/neon elements.
- Excessive pill-shaped controls or rounded cards.
- Huge decorative numbers that displace useful information.
- Unnecessary animations or illustrations.
- A dashboard made entirely of floating cards.
- Excessive color variation without semantic meaning.

### 3.5 Accessibility and responsive behavior

- Support Android font scaling and screen readers.
- Aim for touch targets of at least 48dp.
- Do not communicate chart-series identity using color alone; include a legend and labels.
- Ensure chart text and input values remain legible at larger font settings.
- Adapt to narrow and larger screens without clipping essential controls.

## 4. Android compatibility and technology constraints

### 4.1 Android versions

- **Minimum SDK: API 24 (Android 7.0)** — per approved decision D1 (2026-12-05; `LIFTLOG_APPROVAL_AND_TASK1_PROMPT.md`). This supersedes the original API 23 requirement: the review audit (AAR-manifest-verified) found the current Compose UI 1.13.x, Navigation Compose 2.10.x, DataStore 1.3.0, Biometric 1.4.0, and Vico 3.4.0 stack all require API 24; the product owner approved the all-latest stack at minSdk 24 (Stack A, `ARCHITECTURE.md` §2.3). Do not target API 23.
- The application must run on the user's Android 12 device.
- Use the latest stable `compileSdk` and `targetSdk` available in the development environment, unless a documented compatibility or build constraint prevents it.
- Do not confuse `minSdk`, `compileSdk`, and `targetSdk`. A recent target SDK must not accidentally raise the minimum supported Android version.
- Validate the minimum SDK requirements of every dependency before adding it.
- If a required dependency does not support API 24, investigate a maintained alternative and document the trade-off before changing the minimum SDK.
- Test minimum-SDK (API 24) compatibility where an emulator is available, plus Android 12 on a representative emulator or physical device.

### 4.2 Preferred stack

| Area | Preferred technology |
|---|---|
| Language | Kotlin |
| UI | Jetpack Compose |
| Design system | Material 3, customized with LiftLog design tokens |
| Navigation | AndroidX Navigation for Compose or a suitable maintained alternative |
| Local database | Room / SQLite |
| Database encryption | SQLCipher using a maintained Room-compatible integration |
| App preferences | DataStore |
| App architecture | MVVM with unidirectional data flow; keep boundaries pragmatic |
| Background work | WorkManager only when genuinely required |
| Key protection | Android Keystore |
| Biometric prompt | AndroidX Biometric |
| File import/export | Android Storage Access Framework |
| Charts | A maintained Compose-compatible chart library, selected and verified in Task 0 |

Do not add libraries merely for fashion. Prefer a small, maintainable dependency set. Confirm current APIs, Gradle compatibility, Kotlin compatibility, minimum SDK, and maintenance status before selecting dependencies. Do not invent APIs or Gradle coordinates.

## 5. Main navigation and screens

Use five primary destinations:

1. **Home**
2. **Train**
3. **Progress**
4. **History**
5. **Settings**

### 5.1 Home

Provide a useful overview without turning the screen into a cluttered dashboard:

- Prominent Start Workout action.
- Quick access to saved workout routines.
- Last workout summary.
- Most recent bodyweight and measurement date.
- Small bodyweight trend preview.
- Recent personal records or training highlights.
- Weekly activity summary.

### 5.2 Train

Allow the user to:

- Start a saved routine.
- Start an empty workout.
- Start a workout based on a previous session.
- Continue an unfinished workout.
- Create or manage routines.

### 5.3 Progress

Provide two primary sections:

- Exercise progression.
- Bodyweight progression.

The user must be able to select an exercise and inspect its charts and history.

### 5.4 History

Show completed sessions in reverse chronological order. Each list entry should show date, workout/session name, exercise count, set count, and duration if available. Selecting an entry opens its full details, including all individual sets. Historical sessions can be edited or deleted with appropriate confirmation.

### 5.5 Settings

Include:

- Weight units (kg / lb).
- Appearance (System / Light / Dark).
- Visual style (Modern / Retro).
- Optional app lock and biometric authentication.
- Backup and restore.
- Data import/export.
- Exercise library management.
- Data deletion controls.
- About/version information.

## 6. Exercise library and workout routines

### 6.1 Exercise library

Ship with a useful but not enormous predefined exercise list, grouped into categories:

- Chest.
- Back.
- Shoulders.
- Biceps.
- Triceps.
- Legs.
- Glutes.
- Core.
- Cardio.
- Other.

Examples include Bench Press, Incline Bench Press, Dumbbell Fly, Pull-ups, Lat Pulldown, Seated Row, Shoulder Press, Lateral Raises, Barbell Curl, Hammer Curl, Triceps Pushdown, Squat, Leg Press, Leg Extension, Leg Curl, Hip Thrust, Romanian Deadlift, Plank, Crunches, and Hanging Leg Raise.

### 6.2 Custom exercises

Allow users to create, edit, and archive custom exercises. An exercise should contain:

- Stable ID.
- Name.
- Category.
- Optional equipment.
- Exercise type.
- Weight-tracking convention.
- Creation/update timestamps.
- Active/archived state.

Exercise behavior is described by **three independent dimensions** (measurement-model
revision 2026-12-10 — corrected after architecture review; specified in §24A and
`ARCHITECTURE.md` §20 — IMPLEMENTED and verified 2026-12-10 (schema version 2)):

1. **Load handling** — external weight; bodyweight plus optional external load (e.g. weighted
   pull-ups); bodyweight only; or no external load recorded. This is a dedicated `load_mode`
   field (shipped in Task 7) — the existing `exercise_type` column is NOT the load-handling
   dimension (see below).
2. **Measurement mode** — repetitions; duration (seconds); or, where appropriate, both
   (the `measurement_mode` field, shipped in Task 7).
3. **Weight convention** — per-item (dumbbell) versus combined-total (barbell/machine) weight,
   where applicable (the existing `weight_convention` field, unchanged).

The existing `exercise_type` column **mixes dimensions 1 and 2**: `WEIGHTED` /
`BODYWEIGHT_PLUS_LOAD` / `BODYWEIGHT_ONLY` describe load handling, while `REP_ONLY` /
`TIMED` encode measurement behavior ("reps, weight never recorded" / "duration, reps stay
null"). Under the proposal `exercise_type` is retained as a **deprecated legacy
classification** — never rewritten, never authoritative for new data, fully mapped in §24A.3.

Timed-exercise support — recording actual duration in seconds per individual set (e.g.
Spanish squats 30–45 s, planks, wall sits, dead hangs, isometric holds, timed
rehabilitation exercises) — **shipped as Task 7 (§24A) on 2026-12-10 (KI-9 resolved)**:
every exercise is configurable, and duration sets record actual seconds as a first-class
measurement. The feature must not be limited to a fixed exercise list. Optional external
weight stays independent of the measurement mode: a timed exercise may be performed
weighted (e.g. a weighted plank or weighted dead hang), so duration and weight are
orthogonal, not alternatives.

For dumbbell exercises, make the weight convention clear: weight of one dumbbell or combined weight. Do not mix conventions in analytics.

### 6.3 Workout routines / templates

A routine is a reusable template, not a completed workout. Example Push Day:

| Exercise | Default sets | Target reps |
|---|---:|---:|
| Bench Press | 3 | 6–8 |
| Incline Dumbbell Press | 3 | 8–10 |
| Shoulder Press | 3 | 8–10 |
| Lateral Raises | 3 | 12–15 |
| Triceps Pushdown | 3 | 10–12 |

Users can create, edit, duplicate, rename, reorder, and delete routines; add/remove exercises; and set default set counts, rep ranges, and optional rest intervals. Editing a routine must never modify previous completed sessions.

## 7. Active workout and set logging

This is one of the highest-priority experiences. Keep it quick and usable during a workout.

### 7.1 Starting a session

Support:

- Start from a routine.
- Start an empty session.
- Start based on a previous session.
- Resume an unfinished session.

The user can add/remove exercises and change their order while training. Runtime changes should not rewrite the original routine unless the user explicitly edits the routine separately.

### 7.2 Individual set logging

Every set is its own record. Do not assume that all sets of an exercise use the same load or repetitions.

For each set, support:

- Set number/order.
- Weight (nullable for non-weighted exercises).
- Actual repetitions (nullable for timed exercises).
- Target minimum repetitions (nullable).
- Target maximum repetitions (nullable).
- Completed state.
- Warm-up flag.
- Optional RIR (reps in reserve).
- Creation/update time as needed.

A set should visually distinguish target reps from actual completed reps.

Example:

| Set | Target range | Actual reps | Weight |
|---|---|---:|---:|
| 1 | 4–6 | 6 | 70 kg |
| 2 | 4–6 | 5 | 70 kg |
| 3 | 6–8 | 8 | 65 kg |

Users must be able to configure a target range at exercise level and override it for individual sets. The target range actually used must be copied into the historical set record. Do not infer the target range later from actual repetitions.

**Duration logging (Task 7, §24A — shipped 2026-12-10).** Timed exercises record the actual duration of each set in seconds as a first-class measurement — never as repetition counts stored in a differently-interpreted field. Duration sets support: a target duration range at exercise/routine level including ranges such as 30–45 seconds (same rules as rep ranges — both bounds or neither, min ≤ max), an actual duration per set that may differ across sets, the same optional external weight, completion state, and warm-up flag as repetition sets. The resolved target duration range is copied into the historical set record exactly like rep ranges. The fastest practical input for the first implementation is direct numeric-seconds entry with increment/decrement controls; a running stopwatch timer is an optional enhancement, not a prerequisite (§24A.6). The existing repetition workflow is unchanged for repetition-based exercises.

### 7.3 Fast input and recovery

- Show previous performance for the exercise.
- Offer to prefill the current exercise using the previous session's values.
- Provide convenient increment/decrement controls for weight and reps.
- Tapping a value should allow direct numeric entry.
- Save changes promptly and reliably; no separate save action for every set.
- Recover an unfinished workout after process death, app closure, or device interruption.
- Do not mark a set completed merely because values were entered.
- Clearly distinguish working sets from warm-up sets.
- Allow optional notes on the session and individual exercises.

### 7.4 Finishing a session

Record start and completion timestamps. Calculate duration where possible. Present a concise summary with exercises, sets, and newly detected records. Allow an optional final note. Completed sessions remain editable.

## 8. Progress charts and analytics

Use interactive, date-based charts with legible axes, labels, tooltips, and selectable ranges. Provide 1 month, 3 months, 6 months, 1 year, and all-time views where practical.

### 8.1 Exercise progression — mandatory behavior

For a selected exercise:

- Plot weight lifted over time.
- Plot different target rep ranges as separate series on the same chart.
- Maintain consistent colors for each range throughout the app.
- Display a legend; allow series to be hidden/shown if supported by the selected chart library.
- Show an explicit **Unspecified** series for working sets without a target range. Do not silently combine them with a defined range.
- Exclude warm-up sets from the main progression chart.
- Include completed working sets only.

**Aggregation rule:** for each exercise, workout date, and target rep-range bucket, plot the highest weight used in a completed working set. If multiple completed working sets belong to the same range on a date, use the maximum load. Preserve every underlying set in the database.

A chart point tooltip must display at least:

- Date.
- Weight and unit.
- Target rep range (or Unspecified).
- Actual repetitions for the set that produced the plotted maximum.

If two or more sets tie for the maximum, choose a deterministic representative for the tooltip or show the tied sets. Document the choice and test it.

Do not compare different dumbbell weight conventions or incompatible exercise variants as if they were equivalent. If exercise data is not comparable, keep it separate or clearly label the convention.

### 8.2 Additional exercise analytics

Secondary analytics may include:

- Personal best working-set weight per target rep range.
- Estimated one-repetition maximum, clearly labeled as an estimate.
- Training volume over time.
- Working-set count.

Do not let estimated 1RM replace or obscure the primary actual-weight chart.

### 8.3 Bodyweight tracking

Allow manual measurements with:

- Stable measurement ID.
- Actual measurement date/time.
- Weight.
- Optional note.
- Creation/update timestamps.

Display the latest measurement, date, change from previous measurement, change over selected period, and a date-based chart. Optionally provide a seven-day rolling average. Do not assume measurements occur at the same time of day. Allow editing/deleting measurements.

### 8.4 Timed-exercise analytics (IMPLEMENTED — Task 7, §24A; shipped 2026-12-10)

Duration-based exercises get progression analytics that mirror §8.1 without mixing units:

- A duration chart plots the longest completed working-set duration per exact target-duration bucket `(min, max)` per local day, with the same explicit "Unspecified" series, legend, tooltip mirror, and date filters as the weight chart.
- Aggregation is the maximum duration in the group — per-set durations are never summed, mirroring the max-weight rule; the tie-breaking representative rule is identical (§8.1).
- Personal records include the longest duration per duration bucket and per actual-duration variant.
- Estimated 1RM and weight-progression analytics do NOT apply to duration-only exercises (Epley is repetition-based); weight charts remain weight-only.
- Duration and repetition values are never mixed in the same chart or record calculation; an exercise with data on both channels gets separate per-channel views.

## 9. History, records, and optional features

### 9.1 History

Every session and exercise detail view must preserve the original sets, loads, target ranges, actual reps, notes, and timestamps.

### 9.2 Personal records

Detect records such as:

- Highest working-set weight within a target rep range.
- Highest weight for a particular actual rep count, if useful.
- Estimated 1RM.
- Longest duration within a target duration range, and for a particular actual duration (Task 7, §24A — shipped 2026-12-10).

Keep records specific to exercise and weight convention. Define record calculation rules and test them. Duration records are computed only from duration-channel sets; repetition and duration records are never mixed.

### 9.3 Optional enhancements — lower priority

After the core experience is complete:

- Rest timer; offer to start it when a set is marked complete, without interrupting the user.
- Configurable rest intervals.
- Superset grouping.
- Workout reminders; notifications must be opt-in.
- More advanced records and training summaries.

Do not implement social networking, nutrition, cloud synchronization, AI training advice, wearable integration, subscriptions, or public workout databases in the initial release.

## 10. Database and historical data requirements

Use a relational database. The final schema may be improved during Task 0, but it must represent at least these concepts:

### Exercise

- `exercise_id` (UUID, primary key).
- `name`.
- `category`.
- `equipment` (nullable).
- `exercise_type` — retained but **deprecated** (Task 7 — shipped 2026-12-10): a legacy classification of pre-Task-7 rows, never rewritten and not authoritative for new data (§24A.3).
- `load_mode` — `EXTERNAL_WEIGHT` / `BODYWEIGHT_PLUS_LOAD` / `BODYWEIGHT_ONLY` / `NO_EXTERNAL_LOAD` (Task 7, §24A.3 — shipped 2026-12-10).
- `weight_convention`.
- `measurement_mode` — `REPS` / `DURATION` / `REPS_AND_DURATION` (Task 7, §24A.3 — shipped 2026-12-10).
- `default_duration_min_seconds` / `default_duration_max_seconds` (nullable; Task 7 — shipped 2026-12-10).
- `is_custom`.
- `created_at`.
- `updated_at`.
- `is_archived`.

### WorkoutRoutine

- `routine_id` (UUID, primary key).
- `name`.
- `description` (nullable).
- `created_at`.
- `updated_at`.

### RoutineExercise

- `routine_exercise_id` (UUID or stable primary key).
- `routine_id` (foreign key).
- `exercise_id` (foreign key).
- `exercise_order`.
- `target_sets`.
- `default_rep_min` (nullable).
- `default_rep_max` (nullable).
- `default_duration_min_seconds` / `default_duration_max_seconds` (nullable; Task 7 — shipped 2026-12-10).
- `default_rest_seconds` (nullable).

### WorkoutSession

- `session_id` (UUID, primary key).
- `routine_id` (nullable reference/snapshot strategy defined in Task 0).
- `session_name`.
- `started_at`.
- `completed_at` (nullable for in-progress session).
- `notes` (nullable).
- `created_at`.
- `updated_at`.

### SessionExercise

- `session_exercise_id` (UUID, primary key).
- `session_id` (foreign key).
- `exercise_id` (foreign key or robust historical reference strategy).
- `exercise_order`.
- `notes` (nullable).
- `measurement_mode` / `load_mode` / `weight_convention` snapshots — each copied from the corresponding exercise field when the session exercise is created and frozen for the session's lifetime, so library edits never change the governing configuration of an existing session (Task 7, §24A.5 — shipped 2026-12-10).

### SetEntry

- `set_id` (UUID, primary key).
- `session_exercise_id` (foreign key).
- `set_number` / order.
- `weight_kg` (nullable; canonical storage unit to be confirmed in Task 0).
- `actual_reps` (nullable for timed exercises).
- `target_rep_min` (nullable).
- `target_rep_max` (nullable).
- `actual_duration_seconds` (nullable; Task 7, §24A.4 — shipped 2026-12-10). A first-class measurement, never a rep count in disguise.
- `target_duration_min_seconds` / `target_duration_max_seconds` (nullable; copied at set creation like rep ranges; Task 7 — shipped 2026-12-10).
- `is_warmup`.
- `is_completed`.
- `rir` (nullable).
- Relevant timestamps.

### BodyweightMeasurement

- `measurement_id` (UUID, primary key).
- `measured_at`.
- `weight_kg` (or a documented canonical unit).
- `notes` (nullable).
- `created_at`.
- `updated_at`.

### Database rules

- Use stable UUIDs for portable record identity.
- Use a consistent timestamp representation; UTC storage with local-time display is preferred. Preserve the actual measurement/session time.
- Store measurements in a canonical unit and convert only for display/input boundaries. Do not lose precision through unnecessary rounding.
- Use appropriate foreign keys, indexes, constraints, and transactions.
- Archive exercises referenced by historical data rather than deleting them and breaking history.
- Historical records must not depend on mutable routine definitions.
- Decide and document how exercise-name/category changes or exercise archival affect historical display.
- Use versioned Room migrations. Never use destructive migration in production.
- Derived analytics may be recalculated; source set records are authoritative.

## 11. Local storage, backup, restore, and portability

> SUPERSEDED by BACKUP.md (simplified Task 8, 2026-12-10). Retained for history only; not authorized.

This is a core requirement, not an optional future convenience.

### 11.1 Local-first behavior

- The database resides in private app storage.
- All core features work without internet access.
- No mandatory account, cloud database, or sync provider.
- Do not upload data automatically.
- Do not include third-party analytics or advertising SDKs.
- Request no unnecessary permissions.

### 11.2 Encrypted portable backup

Provide a single portable backup file, with a documented extension such as `.fitlog`, containing all user data needed to reconstruct the app:

- Custom and predefined exercise definitions as appropriate.
- Workout routines.
- Workout sessions.
- Every individual set.
- Bodyweight measurements.
- User preferences where appropriate.
- Backup format version and required metadata.
- Duration data, measurement/load configuration, and the per-session-exercise measurement/load-configuration snapshots (`measurement_mode`, `load_mode`, `weight_convention`) — timed exercises shipped in Task 7 (2026-12-10), so the payload schema `liftlog-backup-v2` (optional duration and configuration fields; v1 payloads remain readable with those fields absent — see §24A.8 and `ARCHITECTURE.md` §20.6) is now a Task 8 deliverable: PROPOSED, awaiting D-T7-5 owner approval; the Task 7 serialization handoff is documented in §24A.8.

The portable backup must **not** depend on the source phone's Android Keystore keys. It must be restorable on a different device or future desktop tool using the user's backup passphrase.

Preferred cryptographic design, subject to Task 0 verification:

- Argon2id for passphrase-based key derivation, using a maintained implementation.
- AES-256-GCM for authenticated encryption.
- Cryptographically secure random salt and nonce for each backup.
- KDF parameters, algorithm identifiers, and format version stored in a clearly specified header.
- No custom cryptographic algorithms.
- No password or derived key written to logs or stored in plaintext.

If the preferred KDF cannot be implemented reliably on the minimum Android version, propose and document a suitable well-maintained alternative before implementation. Do not silently substitute a weak KDF.

The backup format should be documented well enough for an independent Windows/macOS utility to implement an importer without reverse-engineering the Android app. Prefer a stable, simple, versioned serialization format and a clear distinction between header, encrypted payload, and integrity/authentication data.

### 11.3 Restore and merge

Support:

**Full restore:** Replace the current dataset only after a clear warning and explicit confirmation.

**Merge/import:** Merge records without duplicating matching UUIDs. Define conflict behavior for the same UUID with differing content; do not silently discard data. Present a summary and require user confirmation for destructive/conflicting choices.

Before changing the database:

- Validate the complete backup structure and version.
- Authenticate/decrypt the complete payload.
- Validate schema, record relationships, sizes, and field values.
- Ensure the operation is transactional or uses a safe staging-and-swap strategy.
- Ensure failed/corrupt imports leave the existing dataset unchanged.

Display a pre-restore summary: backup date, workout count, set count, exercise count, and bodyweight measurement count.

### 11.4 Standard exports

Provide explicit user-initiated:

- Complete JSON export.
- CSV export of workout sessions/exercises/sets.
- CSV export of bodyweight measurements.
- CSV export of exercises and routines where practical.

JSON schema and export format must be versioned/documented. CSVs should open in spreadsheet software. Clearly warn users when they create unencrypted exports.

### 11.5 Transfer mechanism

Use Android's Storage Access Framework / system document picker for creating and opening files. This permits user-selected local folders, USB storage, and optional third-party file providers without the app independently uploading data.

Direct phone-to-phone transfer is not required for the first release. File-based encrypted backup/restore is sufficient.

### 11.6 Backup reminders and data-loss warning

An optional reminder may encourage periodic backups but must not interrupt an active workout. Explain during onboarding/settings that uninstalling, losing, or damaging a device can cause data loss if the user has not exported a backup.

## 12. Security and privacy requirements

> SUPERSEDED by BACKUP.md (simplified Task 8, 2026-12-10). Retained for history only; not authorized.

Security is a first-class requirement. Do not claim that encryption alone makes the app completely secure.

### 12.1 Database protection

- Use a maintained SQLCipher implementation integrated properly with Room.
- Generate a cryptographically secure random database key.
- Protect that key with Android Keystore.
- Never hardcode keys or store the database key in plaintext.
- Never log the key, passphrase, decrypted backup content, or sensitive workout data.
- Understand key invalidation, device credential changes, backup/restore, and app reinstall behavior.
- Provide a safe and clearly documented recovery/migration story; portable backups are the user-controlled recovery path.

### 12.2 App lock and biometrics

Offer optional app locking using AndroidX Biometric / BiometricPrompt and Android device credential fallback where supported. Use Keystore-backed cryptographic authorization where appropriate.

Biometrics are an access-control mechanism, not an encryption algorithm. Do not make biometric enrollment the sole way to recover data. Handle devices without suitable biometric hardware and API-level differences gracefully.

### 12.3 Android backup and device transfer

Explicitly configure Android cloud backup and device-to-device data-extraction rules. Do not accidentally copy a device-bound encrypted database without a usable corresponding key. Do not assume `android:allowBackup="false"` alone covers all OEM transfer behavior. Verify the manifest and backup/data-extraction XML rules for supported Android versions and document the behavior.

The app's documented portable encrypted backup is the supported cross-device migration mechanism.

### 12.4 Network and component security

- Core app should not require the Internet permission.
- Disallow cleartext network traffic.
- Do not expose database or internal components through exported activities/services/providers.
- Use narrowly scoped, user-selected document access.
- If direct transfer is added later, use authenticated encrypted communication and temporary pairing credentials.

### 12.5 Import safety

Treat all imported files as untrusted:

- Validate file sizes before parsing.
- Validate format/version and all fields.
- Reject malformed, corrupted, or unsupported inputs safely.
- Prevent path traversal if archive/container formats are used.
- Do not execute imported content or construct arbitrary SQL from it.
- Validate numeric ranges, dates, identifiers, relationships, and duplicate IDs.
- Do not let imports write arbitrary files.

### 12.6 Privacy and release hygiene

- Avoid sensitive data in logs, analytics, and crash reports.
- Avoid unencrypted temporary exports; remove temporary files when safe.
- Consider hiding sensitive app previews in the recent-apps screen.
- Release builds must not expose debugging interfaces or secrets.
- Keep dependencies maintained and review security fixes.
- No advertising SDKs or user tracking.

## 13. Performance and reliability

- Remain responsive with years of workout history.
- Query only the data needed for the current screen/chart; avoid loading an unlimited history into memory unnecessarily.
- Index commonly queried foreign keys, timestamps, and exercise/session relationships.
- Persist set changes reliably.
- Recover in-progress sessions after process death.
- Use transactions for multi-record operations.
- Keep migrations tested and non-destructive.
- Failed imports must not partially alter live data.
- Do not introduce background services unless required.
- Avoid unnecessary architecture complexity.

## 14. Out of scope for initial release

Do not implement unless explicitly requested later:

- Social networking or sharing feeds.
- Online accounts.
- Cloud database or automatic synchronization.
- AI workout recommendations.
- Nutrition/calorie tracking.
- Wearable integration.
- Automatic exercise detection.
- Subscription/payment systems.
- Public workout database.
- Full desktop application.

Design the portable backup/data format so future desktop tooling is possible, but do not build that desktop tool in the Android project.

## 15. Project documentation and source-of-truth rules

Maintain these three primary project documents in the repository root:

### `LIFTLOG_PROJECT_PLAN.md` — product requirements and living project status

This document defines **what** the product must do and **what state development is in**. It contains the product requirements, constraints, milestone definitions, acceptance criteria, user approval gates, decision log, known issues, and milestone history.

Do not move or delete product requirements from this file merely to shorten the agent's context. Do not duplicate the full product specification in other documents.

### `ARCHITECTURE.md` — approved technical implementation design

Task 0 must create this document in the repository root. It defines **how the approved product requirements will be implemented**. It must be specific enough that a different developer or a fresh AI-agent session can continue implementation without reverse-engineering prior conversations.

At minimum, `ARCHITECTURE.md` must contain:

1. Document status: `DRAFT — AWAITING USER APPROVAL`, `APPROVED`, or `SUPERSEDED`; approval date and the plan revision/task that it implements.
2. System overview and architecture principles.
3. Confirmed toolchain and dependency table, including versions, official documentation/release references, minSdk/API compatibility, and verification status. Distinguish verified facts from assumptions.
4. Module/package and source-directory structure, with responsibility boundaries.
5. UI architecture, navigation, screen/component ownership, state flow, and Modern/Retro theme-token approach.
6. Data architecture and a database schema/ER diagram (Mermaid is acceptable), including entity fields, primary/foreign keys, indexes, constraints, immutable historical snapshots, and migration strategy.
7. Repository/domain/use-case boundaries and important interfaces.
8. Workout session lifecycle, autosave, process-death recovery, and set-logging flow.
9. Exact exercise chart aggregation rules, rep-range bucket representation, tie handling, and bodyweight calculations.
10. Database encryption and Android Keystore key lifecycle, including creation, wrapping, unwrapping, invalidation, app reinstall, device migration, and recovery behavior.
11. Optional biometric/app-lock design and API-level fallbacks.
12. Portable `.fitlog` format specification: byte/container layout, metadata/header, serialization, schema/version strategy, KDF parameters and upgrade policy, cipher/authentication, random salt/nonce handling, validation, restore staging/transaction behavior, merge conflict rules, and cross-platform implementation considerations.
13. JSON/CSV export schemas and compatibility/versioning.
14. Android cloud backup/data-extraction policy and the exact manifest/XML configuration strategy.
15. File import/export and Storage Access Framework flows.
16. Error handling, logging/privacy rules, permissions, exported components, and network-security posture.
17. Testing layers, test fixtures, emulator/device matrix, build/lint/test commands, and release verification.
18. Architecture decisions, alternatives considered, known limitations, and unresolved risks.

The architecture document must explain important trade-offs and record why each significant choice was made. Link to relevant official documentation or dependency release notes where available. Do not invent versions, APIs, compatibility claims, or test results.

After Task 0 approval, `ARCHITECTURE.md` is the implementation reference for technical decisions. The project plan remains authoritative if an architectural choice conflicts with an explicit product requirement. The agent must not silently resolve such conflicts: record the conflict and request user direction if it materially affects behavior, security, portability, compatibility, or stored data.

Update `ARCHITECTURE.md` whenever an approved technical decision, schema, interface, backup format, dependency, or module boundary materially changes. Include a short change history. Do not rewrite it for trivial implementation details.

### `README.md` — developer and user-facing entry point

Maintain the practical project entry point: project purpose, supported Android versions, prerequisites, exact build/install/run commands, how to run tests, how to create an APK, and links to `LIFTLOG_PROJECT_PLAN.md` and `ARCHITECTURE.md`. Only document commands that have been verified in the current repository/environment. Keep detailed architecture and the full product requirements in their dedicated documents.

### Document precedence and consistency

Use this precedence:

1. Explicit, latest user instruction/approval.
2. `LIFTLOG_PROJECT_PLAN.md` for product requirements, constraints, task scope, and status.
3. Approved `ARCHITECTURE.md` for technical implementation decisions that satisfy the plan.
4. `README.md` for operational instructions and project overview.

If two documents conflict, do not guess. Identify the conflict, preserve existing work, and update the documents only after the correct resolution is established. Keep the plan's decision log and the architecture document's change history synchronized for material decisions.

---

# PART B — DEVELOPMENT WORKFLOW

## 16. Mandatory agent operating rules

These rules apply to every task and every development session.

### 16.1 One milestone at a time

- Execute only the next task marked `READY` in Part C, unless the user explicitly requests another task.
- Never start the next task automatically after completing one.
- Task 0 is planning only; do not write application code in Task 0.
- Task 0 requires explicit user approval before Task 1 begins.
- If a task is blocked by an unresolved decision, stop at that decision and explain the options rather than guessing about a security- or data-integrity-critical behavior.
- For non-critical ambiguity, make a reasonable assumption, record it in the decision log, and continue.

### 16.2 Inspect before changing

At the start of every task:

1. Read this entire project file, especially current status, decisions, and the relevant task.
2. Inspect repository status with Git before editing.
3. Inspect the existing project structure and relevant source files.
4. Read the current README and development notes.
5. Identify existing user changes. Never overwrite or discard them.
6. Confirm the actual available build/test commands and SDK/emulator environment.
7. Briefly state the task scope, implementation plan, dependencies, and risks.

Do not assume the repository is empty, the branch name is `main`, or that a particular emulator/SDK is installed.

### 16.3 Make focused changes

- Keep changes limited to the current task.
- Prefer small, reviewable changes over giant rewrites.
- Preserve working functionality.
- Do not perform unrelated refactoring.
- Do not introduce placeholder implementations and report them as complete.
- Do not silently alter previously approved architecture, schema, minimum SDK, backup format, or security behavior.
- If an approved decision must change, explain why, document the impact, and obtain user approval when material.
- Add or update tests with the implementation, not as an afterthought.

### 16.4 Build and test after every milestone

A milestone is not complete just because code has been written.

After implementation:

1. Run the relevant Gradle build using the repository's Gradle wrapper (do not assume a system Gradle installation).
2. Run relevant unit tests.
3. Run instrumentation/UI tests where available and applicable.
4. Run Android lint or the project's equivalent where practical.
5. Install/run the app on an emulator or device when available, especially for UI, lifecycle, storage, and compatibility work.
6. Review the build output and test results.
7. Fix regressions caused by the current task.
8. Re-run the failing checks after fixes.

Do not say a build, test, lint check, or device test passed unless it was actually run and its result inspected. If an environment limitation prevents a check, report it explicitly as **NOT RUN**, explain why, and do not represent the milestone as fully verified.

### 16.5 Git workflow and commits

Use Git to create safe checkpoints between milestones.

**Initial repository baseline:** Before Task 0 work begins, ensure the two planning documents (`LIFTLOG_PROJECT_PLAN.md` and `LIFTLOG_AGENT_PROMPT.md`) are committed as a baseline if they are not already committed. If the directory is not yet a Git repository, initialize Git only after confirming the repository root. Stage only these two named planning files for the baseline commit; do not stage the entire directory. Use `docs: add LiftLog project plan and agent instructions`. If either file has pre-existing user modifications, inspect and preserve them rather than assuming they are disposable. If the repository already has an appropriate baseline commit, do not create a duplicate. Never amend or rewrite existing commits.

At the beginning of a task:

- Run `git status --short` and inspect the current branch and recent commits.
- Do not discard, reset, clean, stash-overwrite, or amend the user's existing work.
- If there are pre-existing uncommitted changes, identify them and preserve them. Do not include unrelated files in your commit.
- If the repository has no Git history, initialize Git only if appropriate and explain what you are doing. Do not overwrite an existing repository configuration.

At the end of a successfully verified milestone:

- Review `git diff` and `git diff --cached`.
- Ensure no secrets, credentials, local machine files, build outputs, generated APKs, or unrelated changes are committed unless explicitly intended.
- Update `.gitignore` where necessary.
- Stage only files belonging to the completed task.
- Create a descriptive commit, for example:
  - `feat: establish Android app foundation and design system`
  - `feat: add encrypted Room database and core entities`
  - `feat: implement exercise library and routines`
  - `feat: add active workout set logging`
  - `feat: add workout history and bodyweight tracking`
  - `feat: add rep-range and bodyweight analytics`
  - `feat: add encrypted backup and data export`
  - `test: complete compatibility and release quality checks`

Do not create a milestone commit if required build/tests fail or if the work is not actually complete. Report the blocker and leave changes available for repair. Do not commit secrets or encryption keys. Include the commit hash in the status file and final task report.

If unrelated pre-existing user changes make a clean milestone commit unsafe, do not commit those changes. Explain the issue and ask the user how to proceed.

### 16.6 Keep this file as living project status

This file is the authoritative project plan and status tracker.

At the end of every task:

- Update the status dashboard in Part C.
- Check off only work that is actually completed and verified.
- Record the date, task outcome, commit hash (if committed), build/test results, and remaining issues.
- Update `ARCHITECTURE.md` if an approved material technical decision, schema, dependency, interface, security design, or backup-format detail changed.
- Update the decision log if a technical/product decision was made.
- Update the known-issues list.
- Keep `README.md`'s build/test instructions accurate when project commands or prerequisites change.
- Keep future tasks intact; do not delete their requirements.
- Do not mark a task complete when its acceptance criteria are unmet.

Keep status changes concise. Do not rewrite this entire specification. Preserve the requirements and task definitions.

### 16.7 End-of-task report and stop condition

At the end of each task, report:

1. What was implemented or produced.
2. Files created/modified.
3. Build commands run and exact results.
4. Tests/lint/device checks run and exact results.
5. Git commit hash, or why no commit was created.
6. Known limitations and open issues.
7. Status-file changes.
8. The next task that is eligible to run.

Then STOP and wait for the user's next instruction. Do not begin the next task in the same session/turn.

---

# PART C — TASKS AND LIVING STATUS

## 17. Overall status dashboard

**Current project state:** `TASK 8 DESIGN CORRECTED (FINAL design-correction pass) — documentation-only final design correction complete 2026-12-10 (baseline 5f22b56, following the technical-correction pass at a1c7e1c): the pre-staging storage check is resequenced so P is knowable when it is checked — the SAF source is read exactly ONCE into a private encrypted stage file with byte-counted ceiling and incremental per-batch free-space checks, P is derived exactly from the staged container length (P = C − 58), and the 6.2 × P + 16 MiB + C floor is enforced before the decrypted stage file and every later temp file is created (§11.4 step 1/§11.4.3); the "no stage file before the P-based check" wording is withdrawn and the count-only reopen and maximum-ceiling alternatives are rejected; and the staging formula is explicitly the TEMPORARY STAGING-FILE storage requirement only — Pass D transaction-time storage (SQLCipher/SQLite journal/WAL growth, database-page changes) is neither bounded nor reserved and is covered by the all-or-nothing transaction rollback plus a required fault-injection regression test (§11.4.3/§11.4.4 scenario 22). Earlier same-day passes: the design-correction follow-up (baseline c5d99ea) — the v2 backup round-trip contradiction is resolved — the exact enumerated L1/L2 legacy-anomaly shapes are now allowed in BOTH payload versions (verbatim preservation + disclosure; everything else rejects), because the shipped MIGRATION_1_2 already produces those shapes in live v2 databases that the Task 8 writer serializes verbatim (ARCHITECTURE.md §11.2.2.1; D-T7-5 recommendation updated, still OPEN/PROPOSED); the bounded-import-plan contradiction is resolved with a multi-pass disk-backed index/decision-log design (§11.4.3 — 64 MiB ceiling stays PROVISIONAL pending the API 24 near-limit heap measurement); stage-file concurrency is made safe with an application-wide backup/restore operation mutex acquired before the stale-stage sweep (§11.3); the writer write-mutex claim was audited and CORRECTED (the only mutex is ActiveWorkoutViewModel's UI-scoped writeMutex — the single consistent SQLite read transaction is the entire guarantee); full-restore preference failure semantics are defined (preferences applied after the DB commit, honest partial reporting, no cross-store atomicity — §11.4.1); seven mandatory round-trip regression scenarios added (§11.4.4); stale current-status statements corrected (Task 7 implemented/accepted, schema version 2) — NO Task 8 implementation has started; TASK 7 COMPLETE AND FORMALLY ACCEPTED BY THE PRODUCT OWNER (2026-12-10) — timed exercise support shipped and verified (schema version 2; KI-9 resolved; 148/148 JVM, 186/186→201/201 instrumentation on EACH of API 24 + API 31 including both corrective passes); TASK 6 COMPLETE AND FORMALLY ACCEPTED BY THE PRODUCT OWNER (baseline 5a0956c) — EXERCISE PROGRESSION CHARTS, BODYWEIGHT CHART, PERSONAL RECORDS + ESTIMATED 1RM, DATE-RANGE FILTERS, AND THE KG/LB DISPLAY PREFERENCE (KI-8 RESOLVED) BUILT, VERIFIED, COMMITTED; TASK 5 COMPLETE — WORKOUT HISTORY, HISTORICAL EDITING (KI-10 RESOLVED), BODYWEIGHT TRACKING, AND REAL HOME SUMMARIES BUILT, VERIFIED, COMMITTED; TASK 5 CORRECTIVE PASS (FLUSH HISTORICAL EDITS BEFORE EXIT) BUILT, VERIFIED, COMMITTED; TASK 5 CORRECTIVE FOLLOW-UP (EDITOR LOCKED WHILE THE EXIT FLUSH IS IN FLIGHT) BUILT, VERIFIED, COMMITTED; TASK 5 FINAL POLISH (OVERLAY DISMISSAL AT THE EXIT BOUNDARY + KI-11 RESOLVED) BUILT, VERIFIED, COMMITTED; TASK 5 FINAL CORRECTIVE PASS (LIFECYCLE-AWARE SNACKBAR EVENT STREAM) BUILT, VERIFIED, COMMITTED`
**Current task:** `NONE — Task 8 design-correction FINAL DESIGN CORRECTION (documentation-only) delivered 2026-12-10 (baseline 5f22b56, following the TECHNICAL CORRECTION pass at a1c7e1c): (1) the P-determination sequence is fixed — P is NOT knowable before the container has been read (the header has no plaintext-length field; SAF sizes are untrusted), so the SAF source is read exactly ONCE into a private encrypted stage file with byte-counted ceiling checks and incremental per-batch free-space checks, P is derived exactly from the staged container length (P = C − 58, minimum container length validated first), and the P-based floor (6.2 × P + 16 MiB + C) is enforced BEFORE the decrypted stage file and every later temp file; the decrypt pass verifies its byte counts against the planning counts (consume exactly C, produce exactly P); the earlier "no stage file exists before the P-based check" wording is withdrawn and the count-only reopen pass and the maximum-ceiling (~414 MiB) precheck are rejected with reasons (§11.4 step 1/step 4/§11.4.3); (2) staging storage is explicitly separated from transaction-time database storage — 6.2 × P + B + 16 MiB is the temporary staging-file requirement only; the Pass D 1.8 × P + B + 16 MiB recheck covers the staging-file working set only; Pass D journal/WAL/page-change storage is unbounded and unreserved and fails via transaction rollback with the live dataset unchanged (typed error + stage cleanup), with a required deterministic fault-injection regression test after ≥ 1 attempted mutation (§11.4.3/§11.4.4 scenario 22 — a SIMULATED write failure, distinct from any future real-ENOSPC test). All recorded in ARCHITECTURE.md §10–§15 and plan §25. Task 8 implementation status: WAITING FOR USER APPROVAL — gated on D-T7-5 (PROPOSED) + D-T8-1/D-T8-2/D-T8-3 (§28) and explicit implementation authorization. Task 8 implementation and Task 9 are NOT authorized and must not be started. Earlier the same day: Task 8 design-correction TECHNICAL CORRECTION (documentation-only) delivered 2026-12-10 (baseline a1c7e1c, following the FINAL pass at 18830a5): (1) the temp-storage bound is corrected — the local-state baseline size B is NOT bounded by the incoming payload size P (a small backup can conflict with a very large local session), so the bound is now 6.2 × P + B + 16 MiB computed phase by phase, enforced by DYNAMIC free-space checks (step-1 payload-bound floor; per-batch checks during Pass C with typed insufficient-storage failure + stage cleanup; known-B recheck at confirmation) — the earlier 8 × P + 16 MiB figure is explicitly not claimed to cover arbitrarily large local conflict groups (§11.4.3); (2) the stale-plan baseline now records explicit expected-absent preconditions for every incoming primary key planned as an insert (all seven entity types — row counts are insufficient: concurrent insert+delete cancel out) and uses FULL 32-byte SHA-256 digests instead of 8-byte truncations; Pass D verifies expected-absence by current-DB query BEFORE the first mutation (§11.4.2/§11.4.3; §11.4.4 scenarios 19–21). All recorded in ARCHITECTURE.md §10–§15 and plan §25. Task 8 implementation status: WAITING FOR USER APPROVAL — gated on D-T7-5 (PROPOSED) + D-T8-1/D-T8-2/D-T8-3 (§28) and explicit implementation authorization. Task 8 implementation and Task 9 are NOT authorized and must not be started.`
**User approval required before implementation:** `YES for Task 8 — the Task 8 design is delivered and awaits owner review/approval (D-T7-5 PROPOSED + D-T8-1/D-T8-2/D-T8-3 open, §28), and implementation requires explicit authorization. Historical authorizations: NO — APPROVED 2026-12-05` (`LIFTLOG_APPROVAL_AND_TASK1_PROMPT.md`: D1–D5 approved exactly as specified); Task 2 authorized via `LIFTLOG_TASK2_PROMPT.md` (Task 2 only); Task 3 authorized via `LIFTLOG_TASK3_PROMPT.md` (Task 3 only); Task 4 authorized via `LIFTLOG_TASK4_PROMPT.md` (Task 4 only); Task 4 corrective pass authorized via `LIFTLOG_TASK4_CORRECTIVE_REVIEW_PROMPT.md` (Task 4 only); Task 5 authorized via `LIFTLOG_TASK5_PROMPT.md` (Task 5 only — Task 6 NOT started); Task 5 corrective pass authorized 2026-12-07 (flush historical edits before exit — Task 5 only, one finding, no scope expansion; Task 6 NOT started); Task 5 corrective follow-up authorized 2026-12-07 (prevent edits during the exit flush — Task 5 only, one race, no scope expansion; Task 6 NOT started); Task 5 final polish authorized 2026-12-08 (exactly two fixes — transient overlays dismissed when an exit starts + resolve KI-11; Task 5 only, no scope expansion; Task 6 NOT started); Task 5 final corrective pass authorized 2026-12-09 (lifecycle-aware snackbar event stream — Task 5 only, no scope expansion; Task 6 NOT started; stop after delivery and wait for the source review); Task 6 authorized 2026-12-09 (analytics and charts — Task 6 only, KI-8 resolved within the authorized scope; Tasks 7–8 NOT started; stop after implementation, verification, documentation, and commits and wait for the source review); **Task 6 reviewed and formally ACCEPTED by the product owner 2026-12-10 (repository baseline `5a0956c`); a documentation-only planning update for Task 7 (timed exercise support) authorized 2026-12-10 — planning documents only, no implementation, no schema change, stop after report and wait for the source/design review and explicit implementation authorization; **Task 7 product decisions (D-T7-1, D-T7-2, D-T7-3 = DEFER, D-T7-4, D-T7-6) APPROVED 2026-12-10; D-T7-5 remains OPEN (a Task 8 decision); Task 7 implementation AUTHORIZED in-session 2026-12-10 as a single focused milestone (Task 7 scope only — Tasks 8/9 explicitly NOT authorized)**
**Current approved architecture:** `APPROVED` (D2, 2026-12-05) — the corrected, review-audited version
**Architecture document:** `ARCHITECTURE.md` (repository root) — DRAFT created 2026-12-05, fully reviewed and corrected 2026-12-05 UTC per `LIFTLOG_ARCHITECTURE_REVIEW_PROMPT.md`, **APPROVED 2026-12-05** with decisions D1–D5 recorded (§0/§18/§19); Task 1 build-verification findings recorded in §19 change history; Task 2 findings (KSP/R1 verified, SQLCipher verified, CHECK-constraint enforcement note) recorded in §19; Task 3 findings (frozen-catalog seeding without a version bump, type/convention validation invariant, transactional routine primitives, Compose UI-test infrastructure, API 24 viewport/sheet/IME constraints) recorded in §19; Task 4 findings (unchanged v1 schema, single-in-progress-session policy, plan-vs-results copy semantics, serialized autosave, workout-path seeding) recorded in `ARCHITECTURE.md` §7.5/§19; Task 4 **corrective-review** findings (lossless reorder, flush-first finish, transactional one-active-session, note-buffer preservation, no loading-flash on in-place refreshes) recorded in `ARCHITECTURE.md` §7.6/§19; Task 5 findings (unchanged v1 schema, history summary projections, `saveCompletedSession` frozen-identity edit boundary, History-tab edit route, timestamp-ordered bodyweight analytics, `java.util.Calendar` local↔UTC with unit-tested DST rules, real Home summaries) recorded in `ARCHITECTURE.md` §7.7/§19; Task 5 **corrective-pass** findings (exit flush gate on every route, no bypassing back path, pure validation seam) recorded in `ARCHITECTURE.md` §7.8/§19; Task 5 **corrective-follow-up** findings (editor locked while the exit flush is in flight — UI disable + callback guards, test-only write-mutex seam, debug-only Compose host activity, snackbar cancellation defect KI-11) recorded in `ARCHITECTURE.md` §7.9/§19; Task 5 **final-polish** findings (transient overlays dismissed at the exit boundary, KI-11 resolved via a buffered one-shot event channel, Compose test-harness snackbar interception) recorded in `ARCHITECTURE.md` §7.10/§19; Task 5 **final-corrective-pass** findings (the snackbar stream is now a `replay = 0` `SharedFlow` with `BufferOverflow.SUSPEND` collected inside `repeatOnLifecycle(STARTED)` — events emitted while the screen is inactive are discarded, never replayed) recorded in `ARCHITECTURE.md` §7.11/§19; Task 6 findings (unchanged v1 schema, `ChartAggregator`/`RecordsAnalyzer`/`DateRangeFilter` pure analytics, SQL-boundary analytics projections, Vico `compose-android` 3.4.0 verified integration, kg/lb UI-boundary conversion resolving KI-8, chart test-infrastructure fixes) recorded in `ARCHITECTURE.md` §7.12/§19
**Last updated:** `2026-12-10` — **Task 8 design-correction FINAL design-correction pass (documentation-only; baseline `5f22b56`; Task 7 accepted; NO implementation)**: two reviewed findings resolved before product-owner decisions — (1) **P-determination / pre-staging sequencing fixed**: the earlier requirement to verify free space against `6.2 × P + 16 MiB` before creating any stage file was unexecutable (no plaintext-length field in the header; SAF sizes untrusted; `P` not measurable before the whole container is read) — the SAF source is now read exactly ONCE into a private encrypted stage file (byte-counted ceiling + incremental per-batch free-space checks; typed failures before/without any write where applicable), `P` is derived EXACTLY from the staged container length (`P = C − 58` after validating the minimum container `42 + 16`), and the P-based floor `6.2 × P + 16 MiB + C` is enforced before the decrypted stage file and every later temp file; the decrypt pass must consume exactly `C` and produce exactly `P` bytes (mismatch fails closed); GCM authentication and all rejection behavior unchanged; reported sizes never used; the 64 MiB ceiling stays PROVISIONAL; the count-only reopen pass (unreliable second reads, doubled remote transfer, TOCTOU) and the maximum-ceiling ~414 MiB precheck (unacceptable on every import) are rejected with reasons (§11.4 step 1/§11.4.3). (2) **staging vs transaction-time database storage separated**: `6.2 × P + B + 16 MiB` is explicitly the TEMPORARY STAGING-FILE storage requirement only — it does not bound SQLCipher/SQLite journal/WAL growth, database-page changes, or any other Pass D transaction-time storage, and no bound is invented for them; the Pass D `1.8 × P + B + 16 MiB` recheck covers the staging-file working set only; a transaction-time storage/write failure (`SQLITE_FULL` / disk-I/O error) rolls the Pass D transaction back with the pre-existing live dataset UNCHANGED (all-or-nothing guarantee = transaction rollback, not a reservation) with a typed insufficient-storage error and §11.3 stage cleanup; new required regression scenario 22 mandates a deterministic fault-injected write failure after ≥ 1 attempted mutation with before/after live-dataset comparison — explicitly a SIMULATED failure, never conflated with a real-ENOSPC test (§11.4 step 8/§11.4.3/§11.4.4; plan §25.2/§25.5/§25.6/§25.7). D-T7-5/D-T8-1/D-T8-2/D-T8-3 remain **OPEN — PROPOSED — AWAITING PRODUCT OWNER APPROVAL**; no D1–D5 or Task 7 decision altered. Task 8 implementation NOT authorized; Task 9 remains unauthorized. Earlier the same day: **Task 8 design-correction TECHNICAL CORRECTION (documentation-only; baseline `a1c7e1c`; Task 7 accepted; NO implementation)**: two remaining reviewed findings resolved before product-owner decisions — (1) **local-baseline storage bound corrected**: the FINAL pass's `8 × P + 16 MiB` precheck assumed the local-state baseline is bounded by the incoming payload size, which is NOT established — a small incoming backup conflicting with a very large existing local session makes the baseline `B` arbitrarily larger than `P`; the temp-storage bound is now computed phase by phase from separate terms (decrypted stage; I1/I2; sort runs + merge output; base decision log; conflict list; batch-choice log; final decision log; local-state baseline incl. expected-absent preconditions; 16 MiB margin): Pass A 4.2·P; Pass B 3.0·P; Pass C 5.4·P + B; finalization 6.2·P + B (global worst case); Pass D 1.8·P + B — total staging requirement `6.2 × P + B + 16 MiB`, enforced by DYNAMIC free-space checks (step-1 payload-bound floor before staging; per-batch `StatFs` rechecks during Pass C with typed "insufficient storage" failure + full stage cleanup — fail-safe, the live DB is never opened for writing before Pass D; known-`B` recheck `1.8 × P + B + 16 MiB` at confirmation); the earlier figure is explicitly NOT claimed to cover arbitrarily large local conflict groups; 64 MiB ceiling stays PROVISIONAL. (2) **expected-absent preconditions + full digest**: the stale-plan baseline now records an explicit expected-absent key for EVERY incoming primary key whose decision relies on local absence (exercises, routines, routine exercises, sessions, session exercises, sets, bodyweight measurements planned for insertion — row counts alone are insufficient because a concurrent insert+delete leaves counts unchanged) and per-row FULL 32-byte SHA-256 digests replace the 8-byte truncations (correctness; a truncated digest is not equivalent to full SHA-256 collision resistance); Pass D streams the expected-absent keys, queries the current DB for each, and requires every key still absent BEFORE the first mutation with the same typed stale-plan message; three new stale-plan scenarios (§11.4.4 scenarios 19–21) + scenario 11 extended to deletion. D-T7-5/D-T8-1/D-T8-2/D-T8-3 remain **OPEN — PROPOSED — AWAITING PRODUCT OWNER APPROVAL**; no D1–D5 or Task 7 decision altered. Task 8 implementation NOT authorized; Task 9 remains unauthorized. Earlier the same day: **Task 8 design-correction FINAL pass (documentation-only; baseline `18830a5`; Task 7 accepted; NO implementation)**: six remaining reviewed findings resolved before product-owner decisions — (1) **merge concurrency**: Pass C resolves conflicts against ONE internally consistent local snapshot (ONE Room read transaction) and records an expected-local-state baseline in the disk-backed plan (per-relevant-row 8-byte SHA-256 content fingerprints + ordered per-group local-child UUID lists + global counters; `updatedAt` alone explicitly NOT relied on); Pass D re-verifies the baseline and re-validates the merged graph INSIDE its one Room write transaction before the first mutation — any relevant change aborts with zero writes and the typed message "Your workout data changed while reviewing this import. Please review the import again."; no write lock is held across the confirmation dialog; six stale-plan test scenarios + control added. (2) **strictly bounded heap**: "one parent group in heap" was not a strict bound — parent groups now process as O(1)-heap streaming state machines over disk-backed index runs (session subtrees and routine slot groups streamed; large set collections validated against the immutable snapshot without retention); two exact index layouts (I1 `(typeTag, uuid)`; I2 `(typeTag, parentKey, orderOrdinal, uuid)`) with a fixed-4 MiB-budget external merge sort; conflict lists, batch choices, and the finalized decision log live on disk (batch choices fold into an immutable final decision log before Pass D); temp-storage precheck recomputed — the 3× estimate WITHDRAWN, worst case ≈ 7.8 × P, precheck ≥ 8 × P + 16 MiB; 64 MiB ceiling stays PROVISIONAL pending the API 24 measurement. (3) **L1 allowlist tightened** (§11.2.2.1): DURATION/`NO_EXTERNAL_LOAD`/`NONE` snapshot triple + frozen built-in TIMED exercise identity (`isCustom = false`, legacy `exerciseType = TIMED`, fixed catalog UUID) + original numeric rep-range rules required; rep targets on any other DURATION exercise (incl. custom) rejected; `actualReps` under DURATION still rejected; six L1 provenance tests added. (4) **L2 limitation made explicit**: no migration marker exists, so Option A permits any structurally valid L2 record — including external/third-party records whose historical provenance cannot be verified; the disclosure describes them as legacy-compatible anomalies whose origin cannot be distinguished by the current schema; D-T7-5 must acknowledge this (Option C marker remains an alternative). (5) **DataStore atomicity** (§11.4.1): the three portable preferences are applied in ONE DataStore `edit { }` update — all three change together or none do — atomic within DataStore but NOT with the Room transaction; five preference tests added. (6) **stale migration comment fixed** (plan §24A.4 SQL block now reads IMPLEMENTED AND SHIPPED; §2 requirement-list leftover "proposed" wording fixed; historical planning records preserved). D-T7-5/D-T8-1/D-T8-2/D-T8-3 remain **OPEN — PROPOSED — AWAITING PRODUCT OWNER APPROVAL**; no D1–D5 or Task 7 decision altered. Task 8 implementation NOT authorized; Task 9 remains unauthorized. Earlier the same day: **Task 8 design-correction FOLLOW-UP (documentation-only; baseline `c5d99ea`; Task 7 accepted; NO implementation)**: six reviewed findings resolved before owner decisions — (1) **v2 backup round-trip contradiction closed** (§11.2.2.1): the shipped `MIGRATION_1_2` already produces L1/L2 anomaly rows in live v2 databases and the Task 8 writer serializes them verbatim (no transformation/filtering specified), so a strict-v2 reader would reject the app's own backups; the recommended **Option A** now allows the exact enumerated L1/L2 shapes in **BOTH payload versions** (verbatim preservation + disclosure counts; everything else rejects in both, including `actualReps` under a DURATION snapshot); Option B (user-confirmed normalization) and Option C (versioned provenance marker / schema change — investigated, not introduced) documented; D-T7-5 updated and remains OPEN/PROPOSED; seven mandatory round-trip regression scenarios added (§11.4.4; plan §25.5/§25.6). (2) **Bounded import plan contradiction resolved** (§11.4.3): multi-pass replay of the authenticated stage file with a disk-backed index file and decision log — heap O(fixed buffers + one record + one parent group), graph-aware merge and merged-graph validation one parent group at a time, one-transaction apply from the decision log, temp-storage precheck ≥ 3× decrypted size; the 64 MiB ceiling is explicitly PROVISIONAL until the API 24 near-limit heap measurement. (3) **Stage-file concurrency made safe** (§11.3): an application-wide backup/restore operation mutex acquired BEFORE the stale-stage sweep by every operation; concurrent requests fail fast with a typed error; cancellation/process-death semantics and concurrency tests documented. (4) **Writer consistency-lock claim audited and corrected** (§11.3): the only mutex in the codebase is `ActiveWorkoutViewModel.writeMutex` (private, UI-scoped, workout-screen writes only; no repository/DAO path shares it) — the writer makes no mutex claim; the single consistent SQLite read transaction across all seven tables is the entire guarantee. (5) **Full-restore preference semantics defined** (§11.4.1): Room and DataStore have no shared transaction; preferences are applied after the DB commit with honest partial-failure reporting; the DB is never rolled back for a preference failure. (6) **Current-status corrections**: ARCHITECTURE.md §0/§5.4/§17/§20.3, plan §24A.4/§24A.9/§24A.10, and the README layout (`LiftLogDatabase` v1 → v2) now reflect Task 7's accepted implementation and schema version 2; historical planning records left untouched. D-T7-5/D-T8-1/D-T8-2/D-T8-3 remain **OPEN — PROPOSED — AWAITING PRODUCT OWNER APPROVAL**; no D1–D5 or Task 7 decision altered. Task 8 implementation NOT authorized; Task 9 remains unauthorized. Earlier the same day: **Task 8 design-correction pass (documentation-only; baseline `f1a61c4`; Task 7 accepted; NO implementation)**: five reviewed corrections applied to the Task 8 design before owner approval — (1) **legacy v1 payload compatibility analysis** (§11.2.2.1): traced the pre-Task-7 code (`5a0956c`) and proved two normal-flow anomaly classes (L1: rep targets on TIMED sets from routine slot defaults under a DURATION snapshot; L2: weight under a reclassified non-weight load snapshot) that fail v2 snapshot validation and already exist in live migrated DBs; strict lossless Option A is impossible without a schema change — recommended resolution **Option A′** (verbatim preservation of L1/L2 with mandatory pre-import disclosure, mirroring shipped `MIGRATION_1_2` semantics; strict rejection of every other failure); folded into D-T7-5 as a known limitation. (2) **Bounded-memory pipelines** (§11.3/§11.4): chunked keyset reads inside one consistent SQLite read transaction (writer peak heap O(chunk)); DataStore preferences captured separately and documented as NOT transactionally atomic with the DB snapshot; byte-counted **64 MiB** import ceiling (reassessed down from 200 MB; SAF sizes untrusted); streaming parse with a lightweight validation index instead of a full object graph; stale-stage-file sweep policy; cacheDir storage precheck. (3) **Graph-aware merge** (§11.4.2): grouped conflict resolution (routine→slots; session→session-exercises→sets), immutable snapshots preserved exactly, retained/replaced parents validated against the exact governing snapshot, whole-subtree skips, complete merged-graph revalidation before the single write transaction, non-double-counted reporting, and explicit single-active-workout validation of the untrusted payload. (4) **Seventh CSV export** (§12): `liftlog_session_exercises.csv` (zero-set session exercises + `SessionExercise.notes`) + a coverage review confirming the seven files represent every Room record. (5) **BC memory-ceiling exponent corrected** (§11.6): re-verified against the real `bcprov-jdk15to18-1.87-sources.jar` — `withMemoryAsKB` enforces `memory ≤ (1 << exponent)` KiB — so `org.bouncycastle.argon2.max_memory_exp = 21` (2 GiB) was wrong for a 256 MiB defense-in-depth guard; corrected to **18** (262144 KiB = 256 MiB). JSON member-order clarification added (§11.2.1/§11.2.3: `formatVersion` is a required top-level property; member order is not significant). D-T7-5/D-T8-1/D-T8-2/D-T8-3 remain **OPEN — PROPOSED — AWAITING PRODUCT OWNER APPROVAL**; no D1–D5 or Task 7 decision altered. Task 8 implementation NOT authorized; Task 9 remains unauthorized. Earlier the same day: **Task 8 planning/design pass (documentation-only; baseline `4ebaaec`; Task 7 accepted; NO implementation)**: the complete Task 8 implementation specification is delivered for owner review — plan §25 expanded into the decision-ready contract (scope, exclusions, risks, test matrix, acceptance criteria); ARCHITECTURE.md §10–§15 finalized (container layout corrected to **42 bytes** — the approved doc's "40" was an arithmetic error, zero compatibility impact since no `.fitlog` ever shipped, D-T8-3; **v1→v2 payload upgrade corrected to the shipped per-`exerciseType` migration mapping — TIMED → DURATION with NULL durations**, superseding the earlier blanket-REPS wording; full v2 payload field spec; reader/writer version matrix; staged writer/reader pipelines; full-restore and merge semantics incl. the single-active-workout rule; six-file CSV + JSON export specs with Task 7 columns; backup/D2D policy re-verified against the official Auto Backup guide; app-lock implementation spec §10.1; threat table §15.1); Bouncy Castle 1.87 re-verified against the real Maven Central artifact and biometric 1.4.0 re-checked as latest stable (neither added to the catalog — Task 8 deliverables); **D-T7-5 is now PROPOSED/decision-ready (Option A recommended)** with new owner items D-T8-1/D-T8-2/D-T8-3 recorded in §28; Task 8 implementation NOT authorized; Task 9 remains unauthorized. Earlier the same day: **Task 7 IMPLEMENTED AND VERIFIED (timed exercise support shipped; KI-9 RESOLVED)**: the approved §24A design implemented as a single focused milestone (baseline `79fb737`; commits `891154a`/`eb6c8aa`/`1f8b661`/`3797998` + docs): schema v1 → v2 additive migration (12 columns + 5 backfills, `MigrationTestHelper`-proven incl. all five legacy types and loud failure on unexpected values), three-dimension measurement model with `exercise_type` as deprecated legacy data, immutable session-exercise snapshots, first-class per-set duration logging (no stopwatch), routine duration defaults, history duration display, channel-separated duration analytics/records; 148/148 JVM, 186/186 instrumentation on EACH of API 24 + API 31, lint clean, adb production smokes 11/11 each with 0 fatal exceptions; D-T7-5 remains OPEN (Task 8 decision) with the Task 8 serialization handoff documented in §24A.8; Tasks 8/9 remain unauthorized. Earlier the same day: **Task 7 product decisions approved (documentation-only; baseline `16f3e12`, Task 6 accepted; no code, no schema change)**: **D-T7-1** — the corrected §24A.3 measurement model is approved as specified (independent `measurement_mode` / `load_mode` / `weight_convention` dimensions; `exercise_type` deprecated as a legacy classification, retained without rewriting; first-class duration fields instead of seconds in `actual_reps`; immutable `session_exercises` snapshots of all three configuration dimensions copied at session-exercise creation; the existing-session migration/backfill strategy and the additive Room v1 → v2 migration of 12 columns + 5 backfill UPDATEs; historical validation and interpretation via the session snapshots; existing stored set values never rewritten or reinterpreted). **D-T7-2** — Task 7 ships all three measurement modes (`REPS` / `DURATION` / `REPS_AND_DURATION`) with per-set channel selection; not reduced to reps-only + duration-only. **D-T7-3** — DEFER: no running stopwatch in Task 7; numeric duration entry + increment/decrement controls; a future milestone may reconsider. **D-T7-4** — built-in exercises stay frozen with respect to measurement/load configuration (renameable/archivable under the existing rules); existing built-in `TIMED` exercises become duration-loggable through the migration mapping; weighted timed exercises are custom exercises. **D-T7-6** — milestone sequence approved (7 = timed exercises → 8 = backup/restore/security/exports → 9 = final QA; sequence only — Tasks 8/9 NOT authorized). **D-T7-5 remains OPEN** — the `.fitlog` v2 payload policy is not approved or implemented here; it will be reviewed when Task 8 is considered for authorization. KI-9's proposed resolution is approved for implementation, but **KI-9 remains OPEN until Task 7 is implemented and verified**. Task 7 implementation remains unauthorized. Earlier the same day: **Final historical load-configuration snapshot review (documentation-only correction; baseline `acd5539`, Task 6 accepted; no code, no schema change)**: **Finding 3** — `session_exercises` now snapshots **all three** governing configuration fields: `measurement_mode` (as before) plus **`load_mode`** and **`weight_convention`**, all copied at session-exercise creation and never updated afterwards, so an exercise edit (e.g. `BODYWEIGHT_PLUS_LOAD` → `BODYWEIGHT_ONLY`, or `PER_ITEM` → `COMBINED_TOTAL`) can never reinterpret or invalidate a historical session. The snapshots govern validation of new AND historical sets, whether external weight is permitted, interpretation of historical weight values and their convention, resuming unfinished sessions, and historical configuration display; the current exercise configuration applies only to newly created session exercises (routine templates still resolve current configuration when a new workout is started); the per-set channel rules for `REPS_AND_DURATION` stay keyed on the measurement snapshot alone. Migration recalculated to **12 `ALTER TABLE` operations + 5 backfill UPDATEs** (§24A.4); existing sessions of all five legacy `exercise_type` values are verified to retain their original configuration. D-T7-1, D-T7-6, and KI-9 remain **OPEN**. Earlier the same day: **Task 7 proposal corrected after architecture review (documentation-only correction pass; baseline `d3acff4`, Task 6 accepted; no code, no schema change)**: **Finding 1** — the model now separates three independent dimensions: `measurement_mode` (`REPS` / `DURATION` / `REPS_AND_DURATION`), a new **`load_mode`** (`EXTERNAL_WEIGHT` / `BODYWEIGHT_PLUS_LOAD` / `BODYWEIGHT_ONLY` / `NO_EXTERNAL_LOAD`), and the existing `weight_convention`; `exercise_type` becomes a **deprecated legacy classification** (retained, never rewritten, every value mapped row-for-row in §24A.3), replacing the earlier inaccurate claim that it "remains unchanged as the load-handling dimension". **Finding 2** — a new **`session_exercises.measurement_mode` snapshot** (copied at session-exercise creation, frozen for the session's lifetime, backfilled — including `DURATION` for existing sessions of TIMED catalog exercises) makes the session the governing scope for validation, so empty/incomplete sets, later mode changes, resumed workouts, and historical edits are never judged against the current library exercise. The migration is recalculated: **10 `ALTER TABLE` columns + 3 backfill UPDATEs** (§24A.4), with `MigrationTestHelper` fixtures specified; the validation new-vs-historical split and the 1…86 400 s actual-duration **engineering limit** are documented explicitly (§24A.5); duration analytics route by stored channel only (§24A.7). D-T7-1 remains **OPEN** and now covers the corrected model (including the `exercise_type` deprecation/legacy-alias policy); D-T7-6 and the task-sequence wording are consistently **proposed — awaiting product-owner approval**; KI-9 remains **OPEN**. Earlier the same day: **Timed exercise support planned (documentation-only; Task 7 scope; baseline `5a0956c`, Task 6 accepted)**: KI-9 resolution PROPOSED as a dedicated Task 7 milestone (§24A) — a `measurement_mode` dimension (`REPS` / `DURATION` / `REPS_AND_DURATION`) decoupled from load handling, first-class duration columns on `exercises` / `routine_exercises` / `set_entries` via an additive Room **version 1 → 2 migration** (proposal only — schema still version 1, `app/schemas` untouched), duration analytics mirroring the weight-chart rules without ever mixing units, and a `.fitlog` payload-schema `liftlog-backup-v2` compatibility proposal (container/crypto unchanged) for Task 8. Task sequence renumbered: **Task 7 = timed exercises, Task 8 = backup/restore/security/exports (formerly "Task 7", §25), Task 9 = final QA (formerly "Task 8", §26)** — rationale in §24A/§27 (the data model must be stable before the backup format is implemented). NO application code, entity, DAO, repository, schema export, test, Gradle, or UI file was changed. Open owner decisions D-T7-1…D-T7-6 recorded in §28; KI-9 remains OPEN until Task 7 ships. Earlier: **Task 6 executed and verified** (analytics and charts; Task 6 scope only — Tasks 7–8 NOT started): exercise progression charts on Vico `compose-android` 3.4.0 (the D1/D2 artifact, verified against the real Maven Central AAR — see §27), pure `domain/analytics/ChartAggregator` (eligible = completed sessions + completed sets + working sets + non-null weight; bucket = exact `(target_rep_min, target_rep_max)` pair, `(null,null)` = explicit "Unspecified" series never merged; group by session local calendar date; value = max weight; deterministic tie representative with a tie count), `RecordsAnalyzer` (PR per bucket + per actual-reps variant, Epley 1RM clearly labelled as an estimate, recalculated on demand — no persisted PR table), `DateRangeFilter` (1M/3M/6M/1Y/ALL with calendar-correct boundaries from ONE captured reference instant), read-only `AnalyticsDao` SQL-boundary projections (schema **still version 1**, no migration), the exercise-progression screen (picker, multi-series chart, always-visible text legend with visibility toggles that survives the all-hidden state, text point-detail mirror of the tooltip, records card), and the bodyweight chart (irregular-timestamp line, independent filter state, latest/previous/difference always from the FULL dataset, period change; the optional 7-day rolling average deliberately deferred). **KI-8 RESOLVED:** persisted `WeightUnit` DataStore preference (default KG), a real Settings control, and ONE shared tested conversion (`domain/model/WeightUnits.kt`) applied at UI boundaries only — canonical kg storage unchanged everywhere, no DB migration. Two production defects found and fixed while testing: a Vico contract violation (`CartesianChartModelProducer` re-created per series change) and suspend DB reads inside `MutableStateFlow.update` in `ActiveWorkoutViewModel.load` (now a pure state merge). Test-infrastructure fix: manually constructed ViewModels in five Task 5 UI test classes were never cleared, so orphaned `viewModelScope` coroutines queried the cleaned-up harness database and poisoned later classes (`ManualViewModelRegistry` + `@After` release added). **127/127** JVM unit tests, **150/150** instrumentation tests on EACH of API 24 + API 31 (final sources), lint clean (0 errors), plus an adb-driven production smoke on both emulators (fresh installs: workout → complete → chart/records/1RM, date filters, bodyweight chart + filters, Settings kg → lb → kg with the stored kilogram value unchanged, History in the selected unit; 0 fatal exceptions). Decisions recorded in §27; full record in §24.1 and `ARCHITECTURE.md` §7.12. Implementation commit `cda402a`. KI-8 resolved; KI-6/KI-9 unchanged; KI-10/KI-11 remain resolved. Earlier: **Task 5 final corrective pass** (lifecycle-aware snackbar event stream — §23.4, commit `2886a39`, 2026-12-09 01:37 UTC), **Task 5 final polish** (§23.3, commit `75db76a`), **Task 5 corrective follow-up** (§23.2, commit `d09b878`), **Task 5 corrective pass** (§23.1, commit `e95a599`), **Task 5** (§23/§30, commit `44eacc1`), and Task 4 + corrective review (§22.1/§22.2).

### Milestone overview

| Task | Name | Status | Commit |
|---|---|---|---|
| 0 | Architecture and technical planning | `COMPLETE — APPROVED 2026-12-05 (D1–D5)` | `0eb5a71` (+ review `a8cf2cb`, `fe87c89`) |
| 1 | Project foundation and design system | `COMPLETE — verified 2026-12-05` | `10d2597` |
| 2 | Database and persistence foundation | `COMPLETE — verified 2026-12-05` | `2a741e0` |
| 3 | Exercise library and workout routines | `COMPLETE — verified 2026-12-06` | `22b226c` |
| 4 | Active workout and set logging | `COMPLETE — verified 2026-12-06; corrective review pass verified 2026-12-06 (§22.2)` | ``1e04b4a`` (+ corrective `e1a8353`) |
| 5 | Workout history and bodyweight tracking | `COMPLETE — verified 2026-12-07; corrective pass (flush historical edits before exit) verified 2026-12-07 (§23.1); corrective follow-up (editor locked during the exit flush) verified 2026-12-07 (§23.2); final polish (overlay dismissal at the exit boundary + KI-11 resolved) verified 2026-12-08 (§23.3); final corrective pass (lifecycle-aware snackbar event stream) verified 2026-12-08 (§23.4)` | ``44eacc1`` (+ corrective `e95a599`, follow-up `d09b878`, polish `75db76a`, corrective `2886a39`) |
| 6 | Analytics and charts | `COMPLETE — verified 2026-12-09 (§24.1); FORMALLY ACCEPTED by the product owner 2026-12-10 (baseline 5a0956c)` | ``cda402a`` |
| 7 | Timed exercise support | `COMPLETE — IMPLEMENTED AND VERIFIED 2026-12-10 (§24A.10 acceptance checklist) and FORMALLY ACCEPTED by the product owner: schema v1 → v2 additive migration (12 columns + 5 backfills, MigrationTestHelper-proven), three-dimension measurement model, immutable session snapshots, first-class duration logging (no stopwatch — D-T7-3 DEFER), duration analytics/records; 148/148 JVM + 186/186→201/201 (after corrective passes) on EACH of API 24/API 31 + adb smokes; KI-9 RESOLVED; D-T7-5 remains a Task 8 decision (PROPOSED)` | `891154a`, `eb6c8aa`, `1f8b661`, `3797998` (+ docs) |
| 8 | Backup, restore, security, and export (renumbered from "Task 7" — §25; resequencing **approved** — D-T7-6, sequence only) | `WAITING FOR USER APPROVAL — design corrected by the 2026-12-10 design-correction pass (baseline f1a61c4), the follow-up pass (baseline c5d99ea), the FINAL pass (baseline 18830a5), the technical-correction pass (baseline a1c7e1c), AND the final design-correction pass (baseline 5f22b56): v1/v2 round-trip anomaly allowance with the L1 allowlist tightened to the frozen built-in TIMED provenance conditions and the L2 external-provenance limitation explicit (§11.2.2.1, both payload versions + §11.4.4 regression scenarios), strictly bounded disk-backed import plan with exact index layouts and recomputed temp budget (§11.4.3), merge concurrency via Pass C local snapshot + Pass D stale-plan detection (§11.4.2/§11.4.3), operation-mutex stage-file concurrency (§11.3), DataStore-atomic preference application (§11.4.1), seven CSV exports, BC memory exponent 18, graph-aware merge; temp-storage bound corrected to 6.2 × P + B + 16 MiB with dynamic free-space checks (the local-baseline size B is NOT bounded by the payload; the 8 × P + 16 MiB figure withdrawn as a complete bound) and the stale-plan baseline extended with explicit expected-absent preconditions for planned inserts + full 32-byte SHA-256 digests (§11.4.2/§11.4.3/§11.4.4 scenarios 19–21); staging sequence resequenced so P is knowable when checked — single-read encrypted staging, exact P = C − 58 from the staged container length, P-based floor 6.2 × P + 16 MiB + C before the decrypted stage file and every later temp file — and the staging formula explicitly labeled the temporary staging-file requirement only, with transaction-time database storage covered by rollback + a fault-injection regression test (§11.4 step 1/step 4/§11.4.3/§11.4.4 scenario 22); §25 decision-ready spec; ARCHITECTURE.md §10–§15/§20.6); gated on D-T7-5 (PROPOSED) + D-T8-1/D-T8-2/D-T8-3 (§28); implementation NOT authorized` | — |
| 9 | Final refinement and quality assurance (renumbered from "Task 8" — §26; resequencing **approved** — D-T7-6, sequence only) | `BLOCKED: Tasks 1–8; NOT authorized` | — |

**Status vocabulary:**

- `NOT STARTED` — no work has begun.
- `READY` — may be started when it is the next task and prerequisite approvals are satisfied.
- `IN PROGRESS` — actively being implemented.
- `BLOCKED` — cannot proceed until an identified dependency/decision is resolved.
- `WAITING FOR USER APPROVAL` — work product is ready for user review; do not proceed until approved.
- `COMPLETE` — acceptance criteria met and required verification performed.
- `COMPLETE WITH LIMITATIONS` — task deliverables exist but one or more checks could not be run; limitations are explicitly recorded. Do not treat as fully verified.

## 18. Task 0 — Architecture and technical planning

**Initial status:** `READY`  
**Code changes allowed:** NO  
**Approval gate:** User must approve the architecture before Task 1.

### Objective

Inspect the repository and development environment, read this full specification, and produce a concrete technical design in a new `/ARCHITECTURE.md` file in the repository root. Do not write application source code, add dependencies, or modify build files, manifests, or other application configuration in this task. The only permitted repository changes are `ARCHITECTURE.md` and necessary, concise updates to project documentation/status.

### Required deliverables

Create `/ARCHITECTURE.md` and cover the following topics in that file (a chat response alone is not sufficient):

1. Application architecture and module/package structure.
2. Navigation and screen/component organization.
3. Theme-token architecture for Modern/Retro and System/Light/Dark.
4. Android compatibility plan for API 23 through current Android, specifically Android 12.
5. Verified Kotlin, Gradle, Android Gradle Plugin, Compose, Material 3, Room, SQLCipher, DataStore, Biometric, chart, and cryptography dependency choices.
6. Minimum SDK compatibility evidence for each dependency.
7. Database schema with primary keys, foreign keys, indexes, constraints, and migration plan.
8. How historical sessions remain independent from edited routines/exercises.
9. How individual sets store target reps separately from actual reps.
10. Encryption-key lifecycle for SQLCipher and Android Keystore, including reinstall, invalidation, and device migration behavior.
11. Optional app-lock/biometric behavior on older Android versions.
12. Portable `.fitlog` backup file specification, including header, versioning, serialization, KDF, cipher, nonce/salt, authentication, validation, and restore compatibility.
13. JSON/CSV export design.
14. Android backup/data-extraction exclusion and migration strategy.
15. Chart library decision and exact aggregation strategy for rep-range series.
16. Test strategy, including API 23 and Android 12 coverage.
17. Project build/run/test commands.
18. Task dependency map and risks.

### Special scrutiny

Do not merely repeat the preferred technologies from this document. Verify that the selected libraries and APIs actually work together and support API 23. Check current library documentation/release information in the development environment or available documentation tools. If internet access is unavailable, say what could not be verified and avoid pretending it was checked.

Pay special attention to SQLCipher + Room integration, how its key is stored/wrapped, and what happens if a Keystore key becomes invalid. Do not claim the database is recoverable from an ordinary Android backup unless that mechanism is demonstrated and safe.

For backup encryption, verify the maintained Argon2id and AES-GCM implementation choices and API compatibility. The backup must be portable across devices and must not use the database's device-bound Keystore key. If Argon2id presents a compatibility or maintenance problem, compare alternatives and explain the security trade-off before proposing a change.

### Acceptance criteria

- [x] Existing repository/environment inspected. (2026-12-05: git state, docs, JDK/SDK/Gradle/emulators — none of the Android toolchain is installed yet; network available.)
- [x] No source code or application configuration changed. (Task 0 is documentation-only; no app project exists yet.)
- [x] Proposed architecture covers all product requirements. (All 18 Section-15 areas covered in `/ARCHITECTURE.md`.)
- [x] Dependencies and minimum SDK support verified or explicitly marked unverified. (Versions verified against Maven repository metadata/official docs 2026-12-05; unverified items explicitly marked ⚠️ in the doc.)
- [x] Database design supports all required historical data. (§5 schema: UUID keys, copied target ranges, routine-independent sessions.)
- [x] Portable backup design is independent of device keys. (§11 `.fitlog` v1: passphrase Argon2id + AES-256-GCM; no Keystore material.)
- [x] Security and Android backup behavior are addressed. (§9–§10, §13: Keystore-wrapped DB key, recovery flow, `allowBackup=false` policy.)
- [x] Implementation task sequence and verification commands are defined. (§16–§17.)
- [x] `/ARCHITECTURE.md` exists in the repository root and contains the required sections from Section 15.
- [x] Architecture document is marked `DRAFT — AWAITING USER APPROVAL`, with unverified items clearly labeled.
- [x] Architecture is documented and ready for user review.
- [x] The document includes a dated change-history section and clearly distinguishes verified decisions, assumptions, and unresolved items. (§19; ✅/⚠️/❌ legend; open user-input items in §18.)
- [ ] `README.md` links to the plan and architecture documents if a README already exists; do not create inaccurate build instructions. (N/A this task: no README exists and no build commands can be verified yet; README will be created in Task 1 with verified commands only.)

### Completion action

When deliverables are ready, update the dashboard:

- Task 0 → `WAITING FOR USER APPROVAL`.
- Record `/ARCHITECTURE.md` as the architecture deliverable and include its path in the final report.
- Task 1 remains blocked until the user approves.
- Record the architecture document path and any decisions needing confirmation.

Do not start Task 1.

---

## 19. Task 1 — Project foundation and design system

**Prerequisites:** Task 0 approved.  
**Code changes allowed:** YES.

### Objective

Create or adapt the Android application foundation and implement the navigation shell and Modern Utility design system.

### Requirements

- Kotlin + Jetpack Compose + Material 3.
- minSdk 24 (per approved decision D1, 2026-12-05; supersedes the original minSdk 23 requirement).
- Current stable compile/target SDK, subject to verified toolchain compatibility.
- Gradle wrapper committed to repository.
- Navigation destinations: Home, Train, Progress, History, Settings.
- Modern Utility light and dark palettes using the specified tokens.
- Theme settings architecture for System/Light/Dark and Modern/Retro.
- Persist appearance/style preferences with DataStore.
- Reusable typography, color, spacing, shape, and basic component tokens.
- Use tabular numerals for measurements.
- Create polished placeholder screens with believable sample layout content, clearly identified as placeholder/demo content.
- Keep code modular and maintainable without overengineering.
- Add/update a README with verified build/run instructions and links to the project plan and approved architecture.
- Keep implementation aligned with the approved `ARCHITECTURE.md`; do not make undocumented material architecture changes.

Retro may remain unimplemented at this stage, but the theme architecture must accommodate it without duplicating screens.

### Acceptance criteria

All criteria verified 2026-12-05 on this host (macOS 27, Apple Silicon); evidence in §30 session history and `ARCHITECTURE.md` §19.

- [x] Project builds using the Gradle wrapper. (`./gradlew assembleDebug` → BUILD SUCCESSFUL; wrapper 9.6.0 committed; AGP 9.5.3 + JDK 17 + AGP-9 built-in Kotlin with KGP aligned to 2.5.0 via compose/serialization plugin declarations — the R1/R11 mechanism is now build-verified. KSP 2.3.15 remains unverified until Task 2, which is its first consumer.)
- [x] Debug APK can be generated. (`app/build/outputs/apk/debug/app-debug.apk`, ~21 MB.)
- [x] App launches and primary navigation works. (API 31 + API 24 arm64 emulators: install, launch, `mResumedActivity=com.liftlog.app/.MainActivity`, all five bottom-nav tabs render, 0 fatal exceptions in logcat.)
- [x] Modern light and dark modes work. (Dark: forced via Settings → dark tokens rendered (screenshot luminance 0.142). Light: Modern light palette rendered (API 24, luminance 0.965). Forced-LIGHT preference resolution covered by unit tests; explicit LIGHT-chip tap on device not separately performed.)
- [x] System appearance mode works where supported. (Fresh install on light-themed API 24 emulator with SYSTEM default → light Modern palette rendered.)
- [x] Theme preference survives app restart. (Dark preference persisted in `files/datastore/liftlog_settings.preferences_pb` and still rendered after force-stop, relaunch, and APK reinstall with data kept.)
- [x] Layout remains usable on Android 12. (API 31 emulator: app renders, all tabs navigate, no crashes. Deep visual/UX audit is Task 8.)
- [x] minSdk is API 24 as approved in D1 (no API 23 targeting). (`minSdk = 24` in `app/build.gradle.kts`; app installs and runs on an API 24 arm64 emulator.)
- [x] No unapproved dependency requires a higher minSdk than 24 (Stack A, `ARCHITECTURE.md` §2.3). (Stack A only; every dependency's AAR minSdk was audit-verified ≤ 24; manifest-merge/build succeeded at minSdk 24.)
- [x] README contains actual, tested build/run commands. (`README.md` — only commands run in this environment are marked verified; `connectedDebugAndroidTest` is explicitly marked NOT RUN.)
- [x] Relevant automated tests pass. (`./gradlew testDebugUnitTest` → 8/8 pass: `DarkThemeResolutionTest` (3), `PaletteContrastTest` (5). `./gradlew lintDebug` → no errors/warnings; 1 informational note (Gradle 9.9.3 available; 9.6.0 is the AGP-9.5-blessed wrapper version, intentional).)
- [x] Git checkpoint committed after verification. (Hash recorded in the milestone table and §30 per the repo's record-the-hash pattern.)

Notes: no instrumentation tests exist yet (first arrive with Task 2 per `ARCHITECTURE.md` §16); release build/minify/signing is the Task 8 gate. Retro style is structurally present (tokens + shape set + preference plumbing) but intentionally not selectable until Task 8.

---

## 20. Task 2 — Database and persistence foundation

**Prerequisites:** Task 1 complete; Task 0 architecture approved.  
**Code changes allowed:** YES.

### Objective

Implement the persistence model, database encryption, repositories, and tests.

### Requirements

- Room schema and relationships for Exercise, WorkoutRoutine, RoutineExercise, WorkoutSession, SessionExercise, SetEntry, BodyweightMeasurement, and any justified supporting tables.
- UUID-based stable IDs.
- Foreign keys, indexes, constraints, and transactional operations.
- SQLCipher integrated with Room using the Task 0-approved maintained implementation.
- Generate a random database key and protect it with Android Keystore using the approved key-wrapping approach.
- Define behavior for missing/invalidated keys and app reinstall. Do not silently create a new empty database if that would hide inaccessible user data.
- Implement explicit, non-destructive Room migrations.
- Implement repositories and basic validation.
- Store canonical units and timestamps as approved in Task 0.
- Historical session records must not depend on mutable templates. Include necessary snapshots or immutable historical fields as designed.

Do not implement portable backup in this task, but preserve the separation between the database's device-bound key and the future portable backup key.

### Acceptance criteria

All criteria verified 2026-12-05 (21:28 UTC = 13:28 US Pacific) on this host (macOS, Apple Silicon); evidence in §30 session history and `ARCHITECTURE.md` §19.

- [x] Database creation/opening works. (`EncryptedDatabaseTest.createWriteCloseReopenReadBack`: create → write → close → reopen → read back, passing on API 24 and API 31 arm64 emulators.)
- [x] Encryption is verified with an appropriate test (do not just assume the SQLCipher integration is active). (`EncryptedDatabaseTest.rawDatabaseFileIsNotPlaintextSqlite` asserts the raw file header is NOT `SQLite format 3\0` per `ARCHITECTURE.md` §9.3; `databaseEncryptedUnderDifferentKeyMaterialIsRefusedWithoutDestruction` proves wrong-key material is refused with a typed error and the file preserved bit-for-bit.)
- [x] Key is not stored in plaintext. (`DatabaseKeyLifecycleTest.firstLaunchGeneratesWrappedKeyWithoutPlaintextOnDisk` asserts `db_key.enc` contains no plaintext key bytes and unwraps back to the exact 32-byte key via the Keystore wrap key; restart unwrap round-trip covered by `restartUnwrapsTheIdenticalKey`.)
- [x] CRUD operations work for all core entities. (`RoomCrudTest`: exercise create/read/update/archive (delete deliberately absent — archive-only product rule), routine + routine-exercise CRUD with transactional slot replacement, session/session-exercise/set CRUD incl. completion + in-progress query, bodyweight CRUD with ordering/latest semantics, enum TEXT round-trip.)
- [x] Foreign-key and transaction behavior is tested. (`RoomRelationshipsTest`: session-delete CASCADE to exercises+sets, routine-delete CASCADE to slots but never sessions, RESTRICT on referenced-exercise delete (raw SQL attempt), dangling-FK insert refusal, transactional slot replacement rolls back completely on failure. `RoomSchemaTest` asserts the FK policy graph matches the approved design via PRAGMA.)
- [x] Migration tests cover schema changes introduced so far. (At version 1 the contract test `RoomSchemaTest` verifies the runtime schema matches the committed exported schema JSON (`app/schemas/com.liftlog.app.data.db.LiftLogDatabase/1.json`, bundled into the test APK as an asset), the version, all approved indexes, the FK policy, and the provenance-only `routine_id`. MigrationTestHelper chain tests start with the first real schema change (Task 3+); `fallbackToDestructiveMigration` is not used anywhere.)
- [x] Historical data design is independent of mutable routines. (`RoomRelationshipsTest.deletingRoutineCascadesSlotsButNeverTouchesSessions` + `RoomSchemaTest.sessionRoutineReferenceIsProvenanceOnlyWithNoForeignKey`: `workout_sessions.routine_id` has no FK; `routine_name_snapshot` survives routine deletion.)
- [x] Minimum-SDK (API 24 per approved D1) compatibility issues are addressed/documented. (Full instrumentation suite passes on the API 24 arm64 emulator; `sqlcipher-android` 4.21.0 minSdk 23 and androidx.test AARs minSdk 21 — all AAR-manifest-verified 2026-12-05.)
- [x] Relevant unit/instrumentation tests pass. (`./gradlew testDebugUnitTest` → 21/21: `RepositoryValidationTest` (13) + Task 1 theme/contrast tests (8). `./gradlew connectedDebugAndroidTest` → 24/24 on EACH of liftlog_api24 (7.0) and liftlog_api31 (12).)
- [x] Build succeeds. (`./gradlew assembleDebug` → BUILD SUCCESSFUL; `./gradlew lintDebug` → no errors/warnings, 2 informational notes: Gradle 9.9.3 available (9.6.0 intentional) and androidx.sqlite 2.7.1 available (2.7.0 is the documented SQLCipher pairing, intentional).)
- [x] Git checkpoint committed after verification. (`2a741e0` — `feat: add encrypted Room database and persistence foundation`; hash recorded in this follow-up docs commit per the repo's record-the-hash pattern.)

Notes: Room's annotation DSL cannot express SQLite CHECK constraints (verified against Room 2.8.5 sources/artifacts), so the §5.3 value invariants are enforced at the repository validation boundary (`data/repo/Validation.kt`, pure + JVM-tested) — see decision-log entry and KI-7. Predefined-exercise seeding remains deferred to Task 3 per `ARCHITECTURE.md` §5.4/§5.5 (list frozen there); v1 ships schema-only. The RecoveryRequired state is defined and tested at the data layer (`DatabaseUnusableException`); surfacing it in the UI is a later task (Task 7 backup/restore territory), and the database is opened lazily so it can never crash app startup before a feature needs data.

---

## 21. Task 3 — Exercise library and workout routines

**Prerequisites:** Task 2 complete.

### Objective

Implement predefined/custom exercise management and reusable routines.

### Requirements

- Seed a reasonable predefined exercise library.
- Browse/search/filter exercises by category.
- Create, edit, and archive custom exercises.
- Configure exercise type and weight convention.
- Create, rename, edit, reorder, duplicate, and delete workout routines.
- Add/remove exercises from routines.
- Configure default sets, rep range, and optional rest seconds.
- Preserve historical data when an exercise is archived or its display metadata changes.
- Persist all changes using repositories/Room.

### Acceptance criteria

All criteria verified 2026-12-06 (05:50 UTC = 2026-12-05 21:50 US Pacific) on this host (macOS, Apple Silicon; emulators uninstalled + shut down afterwards):

- [x] Predefined exercises are available after first launch. (Frozen 53-exercise catalog seeded idempotently through `ExerciseRepository.ensureCatalogSeeded()` — `INSERT OR IGNORE`, schema stays version 1, already-created v1 dev databases populated. `ExerciseCatalogSeedingTest` (4 instrumentation tests: population, idempotency, preservation of user edits/archives/customs, restoration of externally-removed rows) + `SeedCatalogTest` (7 JVM contract tests). Production smoke on API 24 + API 31: library shows "53 exercises" after first launch; reseed after relaunch stays 53.)
- [x] Custom exercise CRUD works. (Create/edit/archive UI-tested end-to-end — `createCustomExerciseAppearsInLibrary`, `editAndArchiveCustomExerciseControlsVisibility`; built-ins are rename/archive-only with catalog-owned fields read-only — `builtInExerciseAllowsRenameOnlyAndRestore`. Exercises are never deleted — archive-only.)
- [x] Exercise categories/filtering work. (Search + category compose with AND — `ExerciseFilterTest` (6 JVM) + `seededCatalogIsVisibleInLibrary` / `searchAndCategoryFilterCompose` UI tests, including the explicit "No matches" empty state.)
- [x] Routine CRUD and duplication work. (`RoutineTask3Test` (8): create/edit/rename/delete, duplicate with independent identities, duplicate-of-missing, reorder persistence, defaults survive close/reopen, invalid defaults rejected leaving prior state, unknown-exercise rollback, missing-routine save failure; `duplicateCreatesIndependentRoutineCopy` + `deleteRoutineRequiresConfirmation` UI tests.)
- [x] Exercise ordering persists. (Reorder → save → repository read-back order asserted in `RoutineTask3Test` and `createRoutineWithExercisesDefaultsAndReorderPersists`.)
- [x] Default set counts and target rep ranges persist. (Per-slot sets / rep range / rest seconds persist through close/reopen; inverted or half-specified ranges blocked with inline feedback and re-checked at the repository boundary — `slotDefaultsValidationBlocksInvertedRanges` UI test.)
- [x] Archiving an exercise does not break historical references. (`HistoryPreservationTask3Test` (5): archive/rename/duplicate/delete leave session references, name snapshots, and set records intact; archive-only semantics.)
- [x] Editing a routine does not mutate completed sessions. (`HistoryPreservationTask3Test`: sessions keep their own records; `workout_sessions.routine_id` is provenance-only with no FK.)
- [x] Relevant tests and build pass. (`./gradlew assembleDebug` ✅ BUILD SUCCESSFUL; `./gradlew testDebugUnitTest` ✅ 37/37; `./gradlew lintDebug` ✅ 0 errors (2 known intentional warnings: Gradle 9.9.3 available — 9.6.0 is the AGP-blessed wrapper version; androidx.sqlite 2.7.1 available — 2.7.0 is the documented SQLCipher pairing); `./gradlew connectedDebugAndroidTest` ✅ 50/50 on EACH of liftlog_api24 (7.0) and liftlog_api31 (12). Production-app smoke on both emulators ✅: launch, catalog seeds, search, routine creation via the picker, force-stop/relaunch persistence, idempotent reseed, 0 fatal exceptions.)
- [x] Git checkpoint committed after verification. (`22b226c` — `feat: add exercise library and workout routine management`; hash recorded in this follow-up docs commit per the repo's record-the-hash pattern.)

Notes: The catalog is frozen (`CATALOG_FROZEN_AT` = 2026-12-05T00:00:00Z; 53 exercises across all ten §6.1 categories, every named §6.1 example); future catalog additions get NEW fixed UUIDs and re-seeding never touches existing rows. The seeding path supersedes the `ARCHITECTURE.md` §5.4 "seed inside Migration v1" option (a 1→1 migration cannot exist; the Task 3 authorization requires version 1 plus handling of already-created development databases). TIMED exercises exist as catalog data (planks/cardio machines) but are not user-selectable yet — timed-exercise support is a later enhancement (plan §6.2). The exercise-type↔weight-convention consistency invariant is enforced at the repository validation boundary (KI-7 pattern). Task 4 boundary respected: no workout execution, live set logging, or session flows implemented.

---

## 22. Task 4 — Active workout and set logging

**Prerequisites:** Task 3 complete.

### Objective

Implement the central workout execution and logging experience.

### Requirements

- Start from a routine, empty session, or previous session.
- Continue an unfinished session.
- Add, remove, and reorder exercises during the session.
- Add/remove/reorder sets.
- Edit every set's weight, actual reps, target rep min/max, warm-up flag, and completion state.
- Optional RIR and notes.
- Previous-performance display and optional prefill.
- Convenient increment/decrement controls plus direct numeric entry.
- Clear visual distinction between target and actual reps.
- Reliable autosave.
- Recovery after app closure/process death.
- Complete workout and show session summary/duration.
- Allow a completed workout to be edited later.
- Changes made during a session must not silently alter its source routine.

### Acceptance criteria

- [ ] Routine-based workout can be started.
- [ ] Empty workout can be started.
- [ ] Previous-session-based workout can be started.
- [ ] Individual sets can have different weights and actual reps.
- [ ] Individual sets can have different target rep ranges.
- [ ] Warm-up and working sets are distinguishable.
- [ ] Completion is separate from merely entering values.
- [ ] Previous performance is shown correctly.
- [ ] Autosave persists changes.
- [ ] Process-death/relaunch recovery is tested.
- [ ] Completed sessions retain all set details.
- [ ] Build and relevant tests pass.
- [ ] Git checkpoint committed after verification.

### 22.1 Task 4 execution record (2026-12-06 UTC = 2026-12-05 US Pacific)

**Implemented** (authorized by `LIFTLOG_TASK4_PROMPT.md`; Task 4 only):

- **Workout start flows** (`SessionRepository`, one transaction each): `startWorkoutFromRoutine`
  (fresh session UUID, frozen `routine_name_snapshot`, provenance-only `routine_id`, one
  `session_exercises` row per routine slot in slot order, one incomplete set per configured
  default set, target range resolved slot-default → exercise-default → none and **copied** into
  every set, fresh UUIDs everywhere, source routine read-only), `startEmptyWorkout`, and
  `startWorkoutFromPreviousSession` (copies exercise order, set structure, weight, target range,
  and warm-up flag as *editable suggestions*; never copies actual reps, RIR, or completion;
  provenance stays null because a previous session is not a routine selection).
- **In-session management**: `addExercise`, `replaceSessionExercises` (transactional reorder /
  remove / add), `deleteExercise` (sets CASCADE; the library exercise is untouched), `appendSet`
  (new empty set inheriting the preceding set's target range), `removeSet` (deletes and renumbers
  the rest 1..n in one transaction), `replaceSets` (now validates the 1..n ordering invariant).
- **History reference + prefill**: `getPreviousPerformance(exerciseId, excludeSessionId)` selects
  the newest **completed** session that logged the exercise, excluding the session being logged
  (an in-progress session can never masquerade as history); `prefillFromPrevious` applies the pure
  `domain/model/PrefillSets.kt` merge — fills only blank fields, never overwrites entered data,
  never copies reps/RIR/completion, appends extra previous sets as independent new rows.
- **Finish**: `completeSession` stores `completed_at` in UTC milliseconds; the summary is computed
  by pure `domain/model/SessionSummary.kt` (`sessionDurationMillis` returns null for unfinished or
  invalid timestamps, `SetCounts` separates completed from incomplete). Post-completion editing
  reuses the same session id and never rewrites `completed_at`; new-record review stays deferred
  to Task 6 (`RecordsAnalyzer`).
- **UI**: `ui/workout/ActiveWorkoutScreen.kt` + `ActiveWorkoutViewModel.kt` (per-set rows with
  direct numeric entry **and** ± steppers, explicit completion toggle, warm-up chip, per-set
  details sheet for target range/RIR/removal, collapsible exercise headers, add/move/remove
  exercises and sets with confirmation for anything holding entered data, session + exercise
  notes, finish → summary → "Edit sets" → back to Train). `ui/train` gained the four entry paths
  (from a routine via the row's start action, empty, from a previous session picker, and resume
  of an unfinished workout) plus an explicit "No workout in progress" state. The exercise picker
  was extracted from the routine editor into `ui/components/ExercisePickerSheet.kt` so both
  screens share one implementation. `WorkoutDestination(sessionId)` is a type-safe sub-destination
  mapped to the Train tab; the route carries the session id, never in-memory state.
- **Validation** (`data/repo/Validation.kt`): session name non-blank, `started_at` positive,
  `completed_at >= started_at`, plus new `requireSessionExerciseOrdering` / `requireSetOrdering`
  (normalized 1..n permutations) used by the reorder/bulk primitives.
- **Catalog seeding**: the workout's `load()` now calls `ensureCatalogSeeded()` — a fresh install
  that never opened the exercise library would otherwise offer an empty picker mid-workout
  (found by the production smoke; idempotent `INSERT OR IGNORE`, schema stays version 1).

**Verification** (all on the committed toolchain, JDK 17 / Gradle 9.6.0 wrapper):

| Gate | Result |
|---|---|
| `./gradlew assembleDebug` | BUILD SUCCESSFUL |
| `./gradlew testDebugUnitTest` | **53/53** (was 37; +5 numeric-input, +8 workout-domain, +3 validation) |
| `./gradlew lintDebug` | 0 errors (same 2 intentional informational notes as Task 3) |
| `./gradlew connectedDebugAndroidTest` | **75/75 on EACH of API 24 (7.0) and API 31 (12)** — Task 2/3 suites unchanged + 15 `WorkoutTask4Test` + 10 `ActiveWorkoutUiTest` |
| Production smoke (both emulators) | adb-driven, **production** app + database: empty workout → catalog pick → 3 sets → weight/reps/warm-up/completion → leave → **`am force-stop`** → relaunch → resume → all values, the warm-up flag, and the completion flag intact → finish → summary counts/duration → relaunch → "No workout in progress" + the finished session offered as history; 0 fatal exceptions in logcat |

Emulators were shut down after verification; no physical device was used.

**Decisions taken during Task 4** (engineering-level, recorded in §27 — the user may redirect):

1. **One in-progress session.** Starting anything while a workout is unfinished is refused with an
   explicit "resume it, or finish it first" dialog. Never silent, never a second active session,
   and the existing session's data is never deleted or abandoned.
2. **Previous-session start semantics.** Weight, target range, and warm-up flag carry over as
   suggestions; actual reps, RIR, and completion do not (results are not today's plan).
3. **Prefill is opt-in and additive.** It only fills blank fields, appends extra sets as new rows,
   and never copies completion state.
4. **Autosave model.** The database is the only source of truth; typed numeric entry is debounced
   (450 ms) and also committed on the IME action, and a value that cannot be parsed is never
   written (the last valid stored value survives). All writes are serialized through one mutex —
   two simultaneous read-modify-writes on one set row would otherwise lose an update (this was a
   real defect found by the UI tests: target range + RIR applying together).
5. **Timed exercises** are visible in the picker but show no value inputs, with an honest note
   that timed logging is a later enhancement (§6.2) — duration is not silently stored in
   `actual_reps`.
6. **Home tab untouched**: the real start/resume entry points live on Train (§5.2). The Home
   placeholder's stale "arrives in Task 4" message now points at the Train tab; the badged Home
   overview still lands with the later Home/analytics work.

**Omissions and limitations carried forward** (see §29): no kg/lb preference exists yet, so the
approved kilogram canonical unit is used with no conversion at the boundary (KI-8); timed
exercises are not loggable (KI-9); the History screen's session-detail browsing and delete stay
Task 5, so Task 4's post-completion editing is only reachable from the workout screen that was
just finished (KI-10).

### 22.2 Task 4 corrective review record (2026-12-06 UTC = 2026-12-06 US Pacific)

**Authorized by** `LIFTLOG_TASK4_CORRECTIVE_REVIEW_PROMPT.md` — a corrective pass on Task 4 only;
Tasks 1–4 otherwise unchanged and **Task 5 not started**. Started from `28afcef` (the Task 4
implementation commit) with a clean tree; all three findings were confirmed against that checkout
before fixing.

**Findings (all three confirmed):**

- **Finding A — reordering destroyed logged sets (data loss).** `SessionRepository.replaceSessionExercises()`
  deleted every `session_exercises` row of the session and re-inserted them; because
  `set_entries.session_exercise_id` carries `ON DELETE CASCADE`, every reorder destroyed the sets of
  retained exercises, and the re-insertion did not restore them. The method's KDoc claim ("existing
  rows keep their ids when reused, so sets of retained exercises survive") was false — the deletes
  were unconditional. The pre-existing reorder test appended its sets *after* reordering, so it
  could not detect the loss.
- **Finding B — finish could lose the last edit.** `ActiveWorkoutViewModel.finish()` completed the
  session while 450 ms debounced commit jobs were still pending; leaving the screen before they
  fired (ViewModel cleared) lost the last edits, and the summary could appear while commits still
  waited on the write mutex. Buffers holding invalid text were silently discarded at finish time.
- **Finding C — the one-active-session policy was UI-only.** The unfinished-session check lived in
  `TrainViewModel.startNewSession()` — a check-then-act across two operations — and none of the
  three repository start paths carried a guard. Two rapid/concurrent starts could both succeed,
  leaving two unfinished sessions and breaking the resume "at most one" assumption.

**Root-cause verification (A):** Room 2.8.5's `@Upsert` is *not* cascade-unsafe — the generated
`SessionDao_Impl.kt` and the runtime `EntityUpsertAdapter` show upsert = INSERT, then on PK
conflict a plain `UPDATE session_exercises SET … WHERE session_exercise_id = ?` (never a DELETE),
so upserting a retained row cannot fire the `set_entries` CASCADE. The loss came solely from the
explicit delete loop.

**Fixes** (implementation detail in `ARCHITECTURE.md` §7.6; decisions in §27):

- **A — lossless reorder.** `replaceSessionExercises` validates ownership before any write
  (submitted non-blank row ids must belong to the target session; a retained row keeps its
  exercise — a reorder never reassigns; blank-id rows are explicit adds of a known exercise;
  duplicate ids and non-permutation orderings are rejected), then updates retained rows **in
  place** (the upsert UPDATE path — PKs and CASCADE-owned sets survive), inserts only new rows,
  and deletes only rows the submission omitted — all in one transaction; a failure rolls back
  without deleting any sets. No unique index on `(session_id, exercise_order)` exists, so direct
  in-place order updates cannot collide; no temporary-order-values scheme is needed.
- **B — deterministic finish flush.** `finish()` (1) validates every current text buffer with the
  commit path's own parse rules — uncommittable text **blocks** completion with inline per-field
  errors plus an actionable message, and the buffer stays on screen until corrected or cleared
  (clearing commits null — the explicit discard path); (2) cancels the pending debounced jobs and
  synchronously flushes every buffer (session/exercise notes, weight, reps, target range, RIR —
  only rows whose value actually changes) under the write mutex, with failures propagating;
  (3) only then sets `completed_at` and shows the summary. The mutex is never held while waiting
  on jobs that need it, and no job can fire after completion.
- **C — transactional one-active-session.** New typed `ActiveSessionConflictException` carries the
  existing session. All three start paths check `getInProgressSession` and insert inside one
  serialized `database.withTransaction` block (Room serializes transactions, so check-and-insert
  is atomic); the loser of a race receives the conflict and `TrainViewModel` routes it into the
  existing resume/finish-first dialog. A synchronous `isStarting` in-flight guard plus disabled
  start actions prevent accidental double taps (UI convenience only — the repository is the
  enforcement boundary). No schema change.
- **Two additional latent autosave defects confirmed and fixed by the new tests:** (1) in-flight
  **note buffers** were reset by every reload (only set-field buffers were preserved), so an
  unsaved note could be overwritten by its own debounced commit persisting the reset — exercise
  notes (keyed by row id) and session notes (same session) now survive reloads like set buffers;
  (2) every reload unconditionally swapped in the **loading state**, flashing the whole workout
  and resetting scroll after each autosave/mutation, and creating a node-less window that made
  two pre-existing UI tests flaky under full-suite load — in-place refreshes no longer enter the
  loading state.

**Regression tests (new — 11 instrumentation tests):**

- `data/db/Task4CorrectiveTest` (8): reorder preserves every retained row id and every set field
  (two exercises × two sets with distinct weight/reps/target/warm-up/completion/RIR), including
  after an encrypted close/reopen; removing one exercise destroys only its own sets; foreign
  (cross-session) row ids, exercise reassignment of a retained row, unknown add exercises,
  duplicate ids, and bad orderings are all rejected without changing anything; two concurrent
  starts (empty + routine paths) yield exactly one session and one typed conflict carrying the
  winner; a refused start never modifies or deletes the existing unfinished session (all three
  paths); starting succeeds again after finishing the active session.
- `ui/Task4CorrectiveUiTest` (3 Compose UI tests on isolated encrypted databases): reordering
  through the screen keeps every logged set value visible and persisted; four fields typed inside
  the debounce window are all persisted by Finish and survive leaving the screen (ViewModel
  cleared) — re-read from the database afterwards; invalid text at Finish blocks completion
  (session stays open, buffer preserved, inline error shown) and correcting it unblocks with the
  corrected value stored.
- Test-infrastructure notes recorded in the test files: on API 24, nodes inside a scrolled
  LazyColumn item can report zero layout bounds (Compose 1.13 semantics quirk), so the reorder UI
  test uses the established compact two-exercise layout and asserts values through EditableText
  semantics; below-the-fold content is not composed, so adb-driven smoke targeting must scroll
  with gestures starting inside the list viewport (which ends at ≈ y 1480 on the 1920 px API 24
  screen).

**Verification** (final sources; fresh cold-booted emulators; committed toolchain JDK 17 /
Gradle 9.6.0 wrapper):

| Gate | Result |
|---|---|
| `./gradlew assembleDebug` | BUILD SUCCESSFUL |
| `./gradlew testDebugUnitTest` | **53/53** (unchanged — no new JVM tests; the ViewModel behavior is covered by instrumentation) |
| `./gradlew lintDebug` | 0 errors / 0 warnings (same 2 intentional informational notes as Tasks 3–4) |
| `./gradlew connectedDebugAndroidTest` | **86/86 on EACH of API 24 (7.0) and API 31 (12)** — Task 2/3/4 suites unchanged + `Task4CorrectiveTest` (8) + `Task4CorrectiveUiTest` (3) |
| Production smoke (both emulators) | adb-driven, **production** app + database — see below; 0 fatal exceptions in logcat |

**Production smoke** (both emulators, fresh installs of the final APK): created a workout with two
exercises (Bench Press, Squat) and two sets each; logged distinct values (Bench 100 kg × 5, Squat
82.5 kg × 8); **reordered** via the move control → Squat became exercise 1 and every logged value
remained displayed and reloaded after finishing (no set-data loss); typed Squat set-2 weight 40 +
a session note and tapped **Finish immediately** → the summary appeared and "Edit sets" reloaded
all values (82.5 / 40 / 100 / the note) from the database — nothing was lost through completion or
leaving the screen — and "Start from a previous session" re-read the finished session and suggested
82.5 kg as the weight; a **rapid double tap** on "Start empty workout" opened exactly one workout
screen, a further start attempt was refused with the "Workout already in progress" dialog, and
resume → finish → a fresh start succeeded. (The DB-level invariant "exactly one active session
under concurrency" is proven rigorously by `Task4CorrectiveTest.concurrentStartsCreateExactlyOneSession`.)

**Git:** implementation commit `e1a8353` on `master` (sources + the two new test files only; the
`LIFTLOG_*_PROMPT.md` files remain untracked by design). This record and the status updates
(§17/§27/§30, `ARCHITECTURE.md` §7.6/§19, `README.md`) are recorded in the follow-up docs commit.

---

## 23. Task 5 — Workout history and bodyweight tracking

**Prerequisites:** Task 4 complete.

### Objective

Implement session history, session details/editing, and bodyweight records.

### Requirements

- Chronological history list.
- Session detail screen with all exercises and sets.
- Edit and delete completed sessions with confirmation.
- Display duration where available.
- Add/edit/delete bodyweight measurements.
- Store measurement date/time and optional notes.
- Display current/latest bodyweight and difference from previous measurement.
- Convert kg/lb for display/input without altering the canonical stored value.
- Home screen recent-workout and bodyweight summaries.

### Acceptance criteria

- [x] Session history is chronologically correct.
- [x] Session detail includes every recorded set and target range.
- [x] Session edit/delete works without corrupting relationships.
- [x] Bodyweight CRUD works.
- [x] Irregular measurement timestamps are preserved.
- [ ] Unit conversion is accurate and does not rewrite stored values. *(Deferred — KI-8: the kg/lb display preference is not implemented; Task 5 stores and displays canonical kilograms only, so there is no conversion yet to verify. Tracked in §29.)*
- [x] Tests and build pass.
- [x] Git checkpoint committed after verification.

### 23.1 Task 5 corrective pass record (2026-12-07 UTC = 2026-12-07 US Pacific)

**Authorized by** the Task 5 corrective-pass instruction (flush historical edits before exit —
delivered directly in the session on 2026-12-07; Task 5 scope only, one finding, no scope
expansion; **Task 6 not started**). Started from `e16736a` (the Task 5 docs commit) with a clean
tree; the finding was confirmed against that checkout before fixing. Implementation detail in
`ARCHITECTURE.md` §7.8; decisions in §27.

**Finding (confirmed):** when editing an already-completed workout from History, numeric and text
inputs use debounced commits (450 ms), but the completed-session **Done** action and **Back**
navigation left the editor immediately — popping the route clears the ViewModel and cancels the
pending debounce jobs, so the user's last edits were silently discarded. The existing
finish-workout flow flushes buffers under `writeMutex`, but completed sessions never used that
flow (`finish()` returns early for a completed session, and the summary/Done/back paths popped
directly). The system/gesture back was a second unguarded route (the NavHost popped without any
ViewModel involvement).

**Fix** (reusing the existing flush and validation logic — no second implementation):

- **Exit gate.** `ActiveWorkoutViewModel.requestExit(onExited)` is the single safe-exit path:
  (1) validates every current text buffer with the finish flow's own `collectInvalidBuffers`
  rules — uncommittable text **blocks** the exit with inline per-field errors plus an actionable
  message, and the buffers stay on screen until corrected or cleared; (2) cancels the pending
  debounced jobs; (3) flushes **every** buffer (session notes, exercise notes, weight, reps,
  target range, RIR — only rows whose value actually changes) through the existing
  `flushAllBuffers` under `writeMutex`, with failures propagating; and (4) calls `onExited` — the
  actual navigation — **only after every write succeeds**. A completed session's fields go through
  the `saveCompletedSession` frozen-identity boundary, so identity, `started_at`, `completed_at`,
  routine provenance, and `created_at` stay frozen and the session can never be reopened or
  converted into an active one; retained session-exercise rows are updated in place and no set row
  is ever cascade-deleted (Task 4 guarantees hold — the flush writes only changed rows).
- **Failure behavior.** A validation or persistence failure keeps the user in the editor, shows
  an actionable message (inline field errors / the save-error snackbar), and never discards the
  invalid or unflushed text; the exit is retryable. A synchronous `isExiting` guard prevents a
  double-tapped Done from navigating twice. Before the first load completes (or after a load
  failure) there is nothing to flush, so the exit proceeds immediately — the user is never
  trapped on a broken screen.
- **No bypassing route.** `ActiveWorkoutScreen` routes **every** exit through the gate: the
  completed-session Done, the top-bar back, the summary's Done, and the system/gesture back
  (`BackHandler` → the activity's `OnBackPressedDispatcher`). The active-workout back uses the
  same gate, so pending edits are flushed there too and invalid text blocks with the same inline
  errors. No route pops the editor directly anymore.
- **Validation seam.** `collectInvalidBuffers` + `InvalidBuffer` were extracted from the
  ViewModel as top-level `internal` pure functions (shared by `finish` and `requestExit`;
  `MAX_RIR` moved to `NumericInput.kt`), making the gate's rules JVM-unit-testable — the project
  has no JVM seam for `AndroidViewModel`s (no Robolectric), so the navigation/flush behavior
  itself is proven by instrumentation, matching the Task 4 corrective pattern (§22.2).

**Regression tests (new — 7 JVM + 6 instrumentation):**

- `ui/workout/ExitValidationTest` (7 JVM): the shared gate's rules — valid/empty buffers pass,
  unparsable weight/reps block with located, actionable messages, target ranges are
  all-or-nothing/non-negative/ordered, RIR is bounded 0..10, problems are located by
  exercise/set index, and a notes-only state is committable.
- `ui/Task5CorrectiveUiTest` (6 Compose UI tests on isolated encrypted databases): weight+reps
  typed immediately before **Done** are all persisted (re-read from the database after the
  screen is gone — the established durability pattern); session/exercise notes typed immediately
  before Done are persisted while untouched set values survive; **Back** navigation flushes
  pending edits on **both** routes (top-bar button and the system-back dispatcher route);
  invalid text blocks the exit (editor stays open, inline error shown, buffer preserved, nothing
  written) and correcting it unblocks with the corrected value stored; a **persistence failure**
  during the flush (the stored set row vanishes, so the flush's re-read fails) prevents
  navigation and keeps the editor open with the entered text intact; and a routine-started
  session edited through Done keeps `session_id`, `started_at`, `completed_at`, `routine_id`,
  `routine_name_snapshot`, `created_at`, row identities, copied target ranges, and the source
  routine's own defaults unchanged — with no active session ever created.
- Test-infrastructure note recorded in the test file: a raw `KEYCODE_BACK` injection is not used
  for the system-back route because the focused field's IME consumes the first back press to
  dismiss itself (device/IME-dependent); the test invokes the activity's
  `OnBackPressedDispatcher` — exactly what `BackHandler` registers with and what the OS delivers
  back gestures/keys to on these API levels.

**Verification** (final sources; fresh cold-booted emulators; JDK 17 / Gradle 9.6.0 wrapper):

| Gate | Result |
|---|---|
| `./gradlew testDebugUnitTest` | **77/77** (70 unchanged + `ExitValidationTest` 7) |
| `./gradlew lintDebug` | 0 errors (same 2 intentional informational notes as Tasks 3–5) |
| `./gradlew connectedDebugAndroidTest` | **119/119 on EACH of API 24 (7.0) and API 31 (12)** — Task 2/3/4/5 suites unchanged + `Task5CorrectiveUiTest` (6). First run: 118/119 (the system-back test's `KEYCODE_BACK` injection failed on both emulators — the IME consumed the back press; fixed per the note above, then the full suite re-run green on final sources) |
| Production smoke (both emulators) | adb-driven, **production** app + database, fresh installs — see below; 0 fatal exceptions |

**Production smoke** (both emulators): created and finished a one-exercise workout, then from
History opened the session and edited it — weight changed and **Done tapped immediately** → the
detail reloaded the new value with `Started`/`Finished` timestamps unchanged; reps changed and
the **top-bar Back tapped immediately** → persisted; weight changed and the **system back** used
(once to dismiss the IME, once to exit) → persisted; weight set to invalid text and **Done
tapped** → the editor stayed open with the inline error "Weight must be a number…" and the
invalid buffer retained, and correcting the value unblocked the exit with the corrected weight
stored. Both emulators then went through `am force-stop`/relaunch: every edited value and the
frozen timestamps survived; 0 fatal exceptions in logcat. Emulators shut down after.

**Git:** implementation commit `e95a599` on `master` (production sources + the two new test
files only; the `LIFTLOG_*_PROMPT.md` files remain untracked by design and untouched). This
record and the status updates (§17/§27/§30, `ARCHITECTURE.md` §7.3/§7.8/§19, `README.md`) are
recorded in the follow-up docs commit.

### 23.2 Task 5 corrective follow-up record (2026-12-08 00:09 UTC = 2026-12-07 16:09 US Pacific)

**Authorized by** the Task 5 corrective-follow-up instruction (prevent edits during the exit
flush — delivered directly in the session on 2026-12-07; Task 5 scope only, one race, no scope
expansion; **Task 6 not started**). Started from `df1686e` (the Task 5 corrective-pass docs
commit) with a clean tree; the race was confirmed against that checkout before fixing.
Implementation detail in `ARCHITECTURE.md` §7.9; decisions in §27.

**Finding (confirmed):** the exit gate (§23.1) flushed the buffers already in the state, but the
editor stayed interactive **while the flush was in flight**. An edit landing mid-flight — typing
into a weight/reps field during the window between `isExiting = true` and the navigation —
scheduled a **new** 450 ms debounce job. The flush-then-navigate sequence then popped the route,
the ViewModel was cleared, and that job was cancelled before it could fire: the last keystroke
was silently discarded — the same data-loss class §23.1 fixed, one window later. `finish()` had
the same hole (it could run while an exit was in flight).

**Fix** (two defense layers; the exit/finish semantics are unchanged):

- **UI lock (first line).** `ActiveWorkoutScreen` derives `editable = !state.isExiting` once and
  threads it through **every** editor control: value-stepper fields and their ± buttons,
  warm-up/complete toggles, set/exercise move buttons, add/remove exercise and add/remove set,
  the notes fields, and the finish button — the editor visibly disables while the flush runs.
  Exit routes (top-bar back, completed-edit Done, summary Done) **deliberately stay enabled**:
  re-entry is idempotent behind the synchronous `isExiting` guard, and disabling them would trap
  a user whose first press landed mid-flight.
- **Callback guards (second line).** `ActiveWorkoutViewModel` guards **all 24** input/mutation
  callbacks with `if (isEditorLocked) return` (`isEditorLocked` = `_state.value.isExiting`), so
  even a racing or programmatic mutation cannot schedule a debounce job during the flush, and
  `finish()` now also refuses while `isExiting` is set. The failure behavior is unchanged: a
  flush failure resets `isExiting = false`, restoring editability **with the entered text
  intact** (the buffers were never cleared), and the exit stays retryable.

**Regression tests (new — 3 instrumentation; the project has no JVM seam for AndroidViewModels):**

- Test-only write-mutex seam: `lockWriteMutexForTesting()` (`writeMutex.tryLock()`, returning
  whether the test got the lock) / `unlockWriteMutexForTesting()` hold the exit flush suspended
  **mid-flight** deterministically — `requestExit` blocks inside `writeMutex.withLock`, so the
  test observes `isExiting == true` with the flush provably unfinished (kotlinx `Mutex` has no
  thread affinity: a test-thread hold correctly suspends the ViewModel's coroutine).
- `Task5ExitLockViewModelTest` (1): with the mutex held and an exit in flight, invokes **all 24
  callbacks** directly and asserts the state is unchanged synchronously and the database snapshot
  is unchanged after release — the guards hold against any caller, not just the UI.
- `Task5ExitLockUiTest` (2 Compose UI tests): (1) while the flush is in flight every editor
  control is disabled (steppers, toggles, move/add/remove, notes, finish) while the exit routes
  stay enabled; typing attempts change nothing; after release the exit completes with no new
  writes scheduled. (2) a **failed flush** (the stored set row is deleted, so the flush's re-read
  fails) restores editability with the entered text intact, and a corrected retry persists the
  corrected value with identity/timestamps frozen.
- Test-infrastructure findings recorded in the test files: `createAndroidComposeRule` cannot run
  over `MainActivity` (its `onCreate` calls `setContent` → "has already set content"), so the UI
  tests compose against a new **debug-only host activity** (`app/src/debug/.../DebugTestHostActivity.kt`,
  merged into the debug variant's manifest only, never in release). And the tests latch on
  **ViewModel state** (`isExiting` true→false) instead of the save-error snackbar — a confirmed
  defect: the consume-then-show `LaunchedEffect` pattern cancels the suspended `showSnackbar` on
  consume (material3 1.5.0 removes it within ~1 frame; verified from the library sources), making
  save-error and one-shot messages effectively invisible to users and tests. Recorded as **KI-11**,
  deliberately **not fixed** (outside the authorized scope).

**Verification** (final sources; fresh cold-booted emulators; JDK 17 / Gradle 9.6.0 wrapper):

| Gate | Result |
|---|---|
| `./gradlew testDebugUnitTest` | **77/77** (unchanged — the fix adds no JVM-testable seam) |
| `./gradlew lintDebug` | 0 errors (same 2 intentional informational notes as Tasks 3–5) |
| `./gradlew connectedDebugAndroidTest` | **122/122 on EACH of API 24 (7.0) and API 31 (12)** — Task 2/3/4/5 suites unchanged + `Task5CorrectiveUiTest` (6) + `Task5ExitLockUiTest` (2) + `Task5ExitLockViewModelTest` (1) |
| Production smoke (both emulators) | adb-driven, **production** app + database, fresh installs — see below; 0 fatal exceptions |

**Production smoke** (both emulators): started an empty workout, picked an exercise from the
search-driven picker, added a set, typed weight/reps, and tapped the **top-bar Back immediately**
→ the exit gate flushed and Train offered the unfinished workout; **resume showed the typed
values (70 / 5) in enabled fields** (the mid-flush window is closed, and normal editing is
never locked); finished the workout, then from History **edited the weight to 88 and tapped Done
immediately** → the detail reloaded 88 with the `Started`/`Finished` timestamps unchanged;
`am force-stop`/relaunch reloaded the corrected weight; 0 fatal exceptions in logcat. Emulators
shut down after.

**Git:** implementation commit `d09b878` on `master` (the two production sources + the two new
test files + the debug-only host activity source set; the `LIFTLOG_*_PROMPT.md` files remain
untracked by design and untouched). This record and the status updates (§17/§27/§29/§30,
`ARCHITECTURE.md` §7.3/§7.9/§19, `README.md`) are recorded in the follow-up docs commit.

---

### 23.3 Task 5 final polish record (2026-12-08 22:35 UTC = 14:35 US Pacific)

**Authorized by** the Task 5 final-polish instruction (exactly two fixes — dismiss transient
overlays when an exit starts, and resolve KI-11; delivered directly in the session on 2026-12-08;
Task 5 scope only; **Task 6 not started**). Started from `eaf817c` (the Task 5 corrective
follow-up docs commit) with a clean tree. Implementation detail in `ARCHITECTURE.md` §7.10;
decisions in §27.

**Issue 1 — transient overlays survived the exit gate.** The exercise picker, the set-details
sheet, and the remove-exercise/remove-set confirmations are local screen state; the §23.1/§23.2
exit gate flushed the buffers and popped the route but never closed them — an overlay left open
at exit could persist through the flush and under the route pop. The fix closes them at the
`isExiting` boundary: `ActiveWorkoutScreen` observes `state.isExiting` and dismisses all four
overlays the moment it becomes true. The exit/finish gate itself (§23.1/§23.2) is unchanged.

**Issue 2 — KI-11: one-shot messages were swallowed** (recorded in §23.2, resolved here). The
Task 4 pattern stored one-shot messages in `UiState` (`message`/`saveErrorMessage`) and a
`LaunchedEffect` consumed the field *before* `showSnackbar` — the consume cancels the suspended
`showSnackbar` (material3 removes it within ~1 frame), so save errors and confirmations were
effectively invisible (§23.2's test work found this; the production smoke confirmed it). The fix
replaces the latch with a buffered event channel:

- `ActiveWorkoutViewModel` owns `snackbarEvents = Channel<String>(Channel.UNLIMITED)` and exposes
  `snackbarMessages = snackbarEvents.receiveAsFlow()`.
- Every message site emits through a private `emitSnackbarEvent` (`trySend`): the prefill
  confirmation, "Workout finished", the finish/exit failure paths, invalid-buffer blocks, weight
  parse errors, notes errors, mutation/commit errors, and input errors.
- `ActiveWorkoutScreen` has exactly ONE screen-level collector:
  `LaunchedEffect(viewModel) { viewModel.snackbarMessages.collect { snackbarHostState.showSnackbar(it) } }`.
- The `message`/`saveErrorMessage` state fields and `consumeMessage()`/`consumeSaveError()` are
  removed; the channel is cancelled in `onCleared()`, so nothing replays after navigation.

Determinism: events queue (never dropped by recomposition), present in emission order, and each
`showSnackbar` runs to completion without a concurrent consume cancelling it. Rejected
alternatives (recorded in §27): event-id-keyed `LaunchedEffect` (still races the consume),
show-before-consume (still drops when two events arrive within one frame), and a replaying
`SharedFlow` (replays stale messages after navigation).

**Test coverage (9 new instrumentation; 4 pre-existing tests corrected):**

- `Task5SnackbarUiTest` (4): a save-error snackbar is presented and survives the cancellation
  window; the blocked-exit message is presented while the user remains in the editor; the prefill
  confirmation is presented; consecutive events are both presented in order.
- `Task5OverlayExitUiTest` (5): the exercise picker, remove-exercise dialog, set-details sheet,
  and remove-set dialog are each dismissed when an exit begins; picker and remove confirmations
  still work normally when not exiting.
- `Task5ExitLockViewModelTest` updated to the new test seam `hasPendingSnackbarEvent()` in place
  of the removed `saveErrorMessage` assertion.
- **Test-harness finding:** an on-screen snackbar intercepts the Compose test harness's click
  dispatch even for `performClick` on enabled buttons — a click that lands behind a queued
  snackbar stalls. Post-snackbar clicks now wait with `awaitCondition` (Compose `waitUntil`)
  until the snackbar text is absent. Four pre-existing tests whose clicks landed behind snackbars
  were corrected with this pattern:
  `Task4CorrectiveUiTest.finishIsBlockedWhileAFieldHoldsInvalidText`,
  `Task5CorrectiveUiTest.invalidTextBlocksDoneAndStaysVisibleInEditor`,
  `Task5ExitLockUiTest.failedFlushRestoresEditabilityAndRetryPersistsTheCorrectedValue`, and
  `ActiveWorkoutUiTest.finishShowsAnHonestSummaryAndAllowsEditingAfterwards` (the last one also
  had to account for "Workout finished" being BOTH the finish snackbar text AND the summary
  header: `awaitText` could be satisfied by the snackbar alone before the summary list places
  `summary_counts` — the test now polls for the tag's display and waits for the snackbar to
  dismiss by node count before clicking Edit). Production is unaffected: the buttons sit
  physically above the snackbar bounds.

**Verification** (final sources; fresh cold-booted emulators; JDK 17 / Gradle 9.6.0 wrapper):

| Gate | Result |
|---|---|
| `./gradlew testDebugUnitTest` | **77/77** |
| `./gradlew lintDebug` | 0 errors (same 2 intentional informational notes as Tasks 3–5) |
| `./gradlew connectedDebugAndroidTest` | **131/131 on EACH of API 24 (7.0) and API 31 (12)** — all pre-existing suites + `Task5SnackbarUiTest` (4) + `Task5OverlayExitUiTest` (5) |
| Production smoke (both emulators) | adb-driven, **production** app + database, fresh installs — see below; 0 fatal exceptions |

**Production smoke** (both emulators, 15/15 checks each): started an empty workout, added an
exercise from the search-driven picker, added a set, typed weight/reps, and tapped Back
immediately → the exit gate flushed and Train offered resume; resume reopened the workout with
the typed values; then cleared the weight and typed invalid text and tapped Back → the exit was
**blocked** with BOTH the KI-11 blocked-exit snackbar ("Fix or clear the highlighted input before
leaving") AND the inline field error visible on the production UI; corrected the value and exited
→ the correction persisted through resume; finished the workout → the "Workout finished" snackbar
was visible alongside the summary header with the honest incomplete-set report and a duration; 0
fatal exceptions in logcat. A first-run failure was traced to a smoke-script bug — an exercise
added to an EMPTY workout has 0 sets, so the only editables were the notes fields and the invalid
text went into the exercise notes (the gate correctly allowed the exit); the script was fixed and
both devices passed. Emulators shut down after.

**Git:** implementation commit `75db76a` on `master` (the two production sources + the five
corrected test files + the two new test files; the `LIFTLOG_*_PROMPT.md` files remain untracked
by design and untouched). This record and the status updates (§17/§27/§29/§30,
`ARCHITECTURE.md` §7.9/§7.10/§19, `README.md`) are recorded in the follow-up docs commit.

---

### 23.4 Task 5 final corrective pass record (2026-12-09 01:37 UTC = 2026-12-08 17:37 US Pacific)

**Authorized by** the Task 5 final corrective-pass instruction (lifecycle-aware snackbar event
stream; delivered directly in the session on 2026-12-08; Task 5 scope only — no DB/schema
changes, no Task 6; stop after delivery and wait for the source review). Started from `8fb5079`
(the Task 5 final polish docs commit) with a clean tree. Implementation detail in
`ARCHITECTURE.md` §7.11; decisions in §27.

**Issue — the KI-11 fix's event channel outlived the screen.** The final polish (§23.3) buffered
one-shot messages in `Channel<String>(Channel.UNLIMITED)` and presented them with ONE
screen-level collector. That fixed the consume-before-show cancellation defect but introduced a
staleness window: the app uses a single NavHost, and switching tabs keeps the Workout
destination's ViewModel on the back stack while its composable is gone — the channel kept
buffering every message emitted in that window (nothing was collecting it), and the queued events
resurfaced when the user returned to Workout. The `onCleared()` channel cancellation only fires
when the nav entry is popped, not while it is merely inactive.

**Fix — the event stream is replaced (not layered) with a lifecycle-correct mechanism:**

- `ActiveWorkoutViewModel` owns
  `snackbarEvents = MutableSharedFlow<String>(replay = 0, extraBufferCapacity = SNACKBAR_BUFFER_CAPACITY, onBufferOverflow = BufferOverflow.SUSPEND)`
  and exposes `snackbarMessages = snackbarEvents.asSharedFlow()`. With `replay = 0` an emission
  with no active subscriber is simply not retained — exactly the desired staleness boundary. The
  finite buffer (`SNACKBAR_BUFFER_CAPACITY = 8`) plus `BufferOverflow.SUSPEND` still queues
  ordinary bursts in order when the collector is temporarily busy with a suspended `showSnackbar`,
  and a burst larger than the buffer suspends the producer instead of silently dropping the event
  (the `tryEmit` approach this replaces — rejected by requirement 4).
- Delivery is a suspending `emit()`: `emitSnackbarEvent` is now a private suspend function, and
  `markInputError` became suspend with it (every caller is a suspend context). `finish()`/
  `requestExit` are plain UI callbacks and cannot suspend, so their invalid-buffer gate messages
  are delivered with `viewModelScope.launch { emitSnackbarEvent(message) }` — the project's
  existing dispatcher convention.
- `ActiveWorkoutScreen` collects inside
  `lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { ... }` — the lifecycle owner comes
  from the existing `LocalLifecycleOwner.current`. Collection stops when the lifecycle falls
  below STARTED (an in-flight presentation is cancelled with it) and resumes when it returns. The
  single screen-level collector and the single snackbar host are retained (requirement 5).
- Removed as obsolete: the `hasPendingSnackbarEvent()` test seam, the `onCleared()` channel
  cleanup (a `replay = 0` SharedFlow retains nothing with no subscribers, and a cleared ViewModel
  cannot be re-subscribed to), the `ExperimentalCoroutinesApi` opt-in, and the `Channel`/
  `receiveAsFlow` imports. No second message-delivery system remains.
- Unchanged (strict scope): inline validation state, the §23.1/§23.2 exit-flush gate, editor
  locking, overlay dismissal, navigation/tab behavior, snackbar wording.

**Test coverage (4 new instrumentation; 1 pre-existing test updated; requirement D stays covered
by the existing suites):**

- `Task5SnackbarLifecycleTest` (4):
  - **A** `eventEmittedWhileNoCollectorIsActiveIsDiscarded` — E1 is presented while the collector
    is active; E2 is emitted after the collector is cancelled; the collector is re-established and
    E3 is presented — asserting the exact order E1, E3: E2 is discarded for good.
  - **B1** `eventsEmittedWhileCollectorIsBusyAreBufferedInOrder` — a collector suspended in a
    `delay` while E1/E2/E3 arrive back-to-back; all three are presented in their original order.
  - **B2** `burstLargerThanTheBufferIsNeverSilentlyDropped` — 12 back-to-back blocked finishes
    (buffer capacity 8) with an invalid weight buffer keeping `finish()` on the gate path; all 12
    messages are eventually presented — SUSPEND backs the producers up instead of dropping.
  - **C** `snackbarCollectionFollowsLifecycleAndDropsEventsEmittedWhileStopped` — drives a fake
    `LifecycleOwner` (a real `LifecycleRegistry`) RESUMED → CREATED → RESUMED on the main thread:
    E1 is presented while active; E2 emitted while CREATED is never presented (an explicit
    stopped-window assertion holds for 3 s while the owner stays below STARTED) and is never
    replayed after resume; E3 emitted after resume is presented. The test verifies ACTUAL snackbar
    presentation, not the SharedFlow configuration (authorization requirement).
  - Determinism: tests A/B own their collectors on `Dispatchers.Main` — the same dispatcher the
    ViewModel emits from — so subscribe/unsubscribe/emit is a single FIFO queue and every
    active/inactive boundary is exact; the only bounded waits are deadline polls (no sleep-created
    races).
- `Task5ExitLockViewModelTest` updated: the `hasPendingSnackbarEvent()` assertion is replaced —
  the seam died with the Channel→SharedFlow switch; the DB snapshot + no-write window now proves
  that no error path was entered while the editor is locked.
- **Requirement D** (exit-validation snackbar messages, the successful-finish message, exit
  failure/retry behavior, inline validation visible independently of snackbar delivery) stays
  covered by the existing suites: `Task5SnackbarUiTest`, `Task5ExitLockUiTest`, and
  `Task5ExitLockViewModelTest` — all unchanged and green.
- Test-development findings (recorded; not app defects): B2's first version called `finish()` 12
  times without an invalid buffer — the first call completed the session and the
  `completedAt != null` guard rejected the remaining 11, so the test timed out; fixed by setting
  an invalid weight buffer first. Test C gained the explicit stopped-window assertion loop after
  an initial timing race on API 24 — the improved test is strictly more robust.

**Verification** (final sources; JDK 17 / Gradle 9.6.0 wrapper):

| Gate | Result |
|---|---|
| `./gradlew testDebugUnitTest` | **77/77** |
| `./gradlew lintDebug` | 0 errors (same 2 intentional informational notes as Tasks 3–5) |
| `./gradlew connectedDebugAndroidTest` | **135/135 on EACH of API 24 (7.0) and API 31 (12)** — all pre-existing suites + `Task5SnackbarLifecycleTest` (4) |
| Production smoke (both emulators) | adb-driven, **production** app + database, fresh installs — see below; 0 fatal exceptions |

**Production smoke** (both emulators, 8/8 checks each): fresh install + launch (Home renders);
workout started with one Bench Press set; an invalid weight was marked inline by the debounced
commit; Back was **blocked** with the gate snackbar presented while the user stayed in the editor
(active-screen delivery); the corrected weight flushed on exit and survived resume; the
**stale-message guard** — a new value typed, then Finish + Home tab tapped with no dump in between
(the finish emission lands while the workout screen has no collector) and BACK returning after an
8 s settle: the summary header is present but NO extra transient snackbar resurfaced (occurrence
count compared before/after); a clean finish completed with the summary and a healthy snackbar
system; 0 fatal exceptions in logcat. Three smoke-script fixes were needed before the run passed
(snackbar display-window polling cadence — material3 shows a snackbar ~4 s and slow emulators
spend seconds per `uiautomator dump`; `scroll_until_visible`/`tap_text_scrolled` helpers for
below-the-fold buttons on these viewports; viewport constraints for the finish/done taps) — all
script bugs, not app defects. Schema confirmed unchanged (version 1, `app/schemas` untouched).
Emulators shut down after.

**Git:** implementation commit `2886a39` on `master` (the two production sources + the new
`Task5SnackbarLifecycleTest.kt` + the updated `Task5ExitLockViewModelTest.kt`; the
`LIFTLOG_*_PROMPT.md` files remain untracked by design and untouched; Android Studio-generated
tooling edits present in the working tree — `gradle.properties`, `settings.gradle.kts` — were
deliberately excluded from the commit). This record and the status updates (§17/§27/§29/§30,
`ARCHITECTURE.md` §7.9/§7.10/§7.11/§19, `README.md`) are recorded in the follow-up docs commit.

---

## 24. Task 6 — Analytics and charts

**Prerequisites:** Task 5 complete.

### Objective

Implement exercise progression and bodyweight charts, with correct rep-range separation.

### Requirements

- Select an exercise and view its history and progression chart.
- Plot separate series for each target rep-range bucket on the same chart.
- Stable color mapping and visible text legend.
- Date-range filters: 1M, 3M, 6M, 1Y, ALL.
- Interactive points/tooltips showing date, weight, target range, and actual reps.
- Plot highest completed working-set weight per exercise/date/target-range bucket.
- Exclude warm-up and incomplete sets.
- Keep unspecified target range in a separate labeled series.
- Define deterministic behavior for tied maximum sets.
- Allow series visibility controls if supported without making the UI confusing.
- Bodyweight chart with date and weight axes, filters, latest value, previous-measurement difference, and optional rolling average.
- Personal records and estimated 1RM as secondary information; clearly label estimates.
- Efficiently query/aggregate data for long histories.

### Required test fixtures

Create test data that includes:

- Several dates with one rep range.
- Several dates with multiple rep ranges on the same date.
- Different weights and rep counts within one range.
- Warm-up sets heavier than working sets.
- Incomplete sets.
- Unspecified target ranges.
- Tied maximum weights.
- Archived/custom exercises.
- Irregular bodyweight measurements.
- kg/lb display conversion.

### Acceptance criteria

- [x] Multiple rep-range series appear on one chart. *(ChartAggregatorTest + Task6UiTest; several ranges plotted as separate Vico line series.)*
- [x] Series are not mixed across target ranges. *(Exact `(min,max)` pair bucketing; `(4,6)` and `(null,null)` never merge — ChartAggregatorTest.)*
- [x] Aggregation follows the documented rule. *(max eligible weight per bucket per session local day; tie representative = greatest `updated_at` then smallest `set_id`, with a tie count — ChartAggregatorTest.)*
- [x] Warm-up and incomplete sets are excluded. *(SQL eligibility in AnalyticsDao + pure `ChartAggregator.isEligible`; heavier warm-up sets never win — AnalyticsTask6Test + ChartAggregatorTest.)*
- [x] Tooltips show correct underlying set information. *(date, weight in the current unit, range/Unspecified, actual reps, tied count — `tooltipForPoint` covered by ExerciseProgressTooltipTest; Vico charts are canvas-drawn so the selection is mirrored into an assertable text card.)*
- [x] Unspecified series is explicit. *("Unspecified" neutral-gray series, last in the stable legend order.)*
- [x] Time filters work. *(1M/3M/6M/1Y/ALL with calendar-correct month boundaries from one reference instant — DateRangeFilterTest + Task6UiTest; independent filter state for the exercise vs bodyweight charts.)*
- [x] Bodyweight chart works. *(irregular-timestamp line, full-dataset latest/previous/difference, period change last−first — Task6UiTest + BodyweightAnalyticsTest. The optional 7-day rolling average is deliberately deferred (§24.1).)*
- [x] Calculations are covered by unit tests. *(127/127 JVM tests incl. ChartAggregatorTest, RecordsAnalyzerTest, DateRangeFilterTest, WeightUnitsTest, ExerciseProgressTooltipTest.)*
- [x] Charts remain performant on larger test data. *(AnalyticsPerformanceTest: 1,200 sessions × 4 sets over 3 years, seeded in one transaction; query + aggregate ceilings asserted on device.)*
- [x] Build and tests pass. *(assembleDebug, testDebugUnitTest 127/127, lintDebug 0 errors, connectedDebugAndroidTest 150/150 on EACH of API 24 + API 31.)*
- [x] Git checkpoint committed after verification. *(implementation `cda402a`; docs commit follows.)*

### 24.1 Task 6 implementation + verification record (2026-12-09 06:30 UTC = 2026-12-08 23:30 US Pacific)

**Authorized by** the Task 6 instruction delivered in-session on 2026-12-09 (analytics and charts —
Task 6 only; stop after implementation, verification, documentation, and commits; Tasks 7–8 NOT
started). Started from `ebdd11c` (the Task 5 final corrective-pass docs commit) with the working tree's
pre-existing Android Studio tooling edits and untracked prompt `.md` files preserved and excluded.

**Implemented (schema still version 1 — no migration, `app/schemas` untouched):**

- `domain/analytics/ChartAggregator` (pure): eligibility (completed session + `is_completed` set +
  `is_warmup = false` + non-null weight), bucket = the exact `(target_rep_min, target_rep_max)` pair with
  `(null,null)` as its own explicit "Unspecified" series (never merged into a range), grouping by the
  session's **local calendar day** of `started_at` in the device time zone, value = `max(weight_kg)`, and a
  deterministic tie representative (greatest `updated_at`, then lexicographically smallest `set_id`) that
  retains a tie count. Stable deterministic series order sorted by `(min,max)` with Unspecified last.
- `domain/analytics/RecordsAnalyzer` (pure): personal record per bucket and per actual-reps variant, and
  the Epley estimate `1RM ≈ weight × (1 + reps/30)` on the best eligible set per bucket — every estimate
  carries the "Epley estimate — not an actual lift" label; deterministic tie handling via the same
  `sourceSetId` identity; recalculated on demand (no persisted PR table).
- `domain/analytics/DateRangeFilter`: 1M/3M/6M/1Y/ALL — month boundaries via `Calendar.add(MONTH, −n)` at
  local midnight (never fixed-day approximations), computed from ONE captured reference instant per
  recalculation; the exercise and bodyweight charts keep independent filter state.
- `BodyweightAnalytics.periodChangeKg`: change over the selected period (last − first); latest/previous/
  difference remain computed from the FULL dataset, never the filtered window. The optional 7-day rolling
  average is **deliberately deferred** — it would need an interpolation/smoothing choice that risks
  misrepresenting irregular timestamps, and the requirement makes it optional.
- `data/db/dao/AnalyticsDao` + `RoomAnalyticsRepository`: read-only projections — trained-exercise list
  (`EXISTS` on completed sessions, incl. archived/custom) and chart rows with the SQL-boundary eligibility
  filter and `started_at >= :fromMillis` window; rows carry the exact set fields the tooltip needs.
- `ui/progress/ExerciseProgressScreen(+ViewModel)`: exercise picker (trained exercises, archived/custom
  resolvable), Vico multi-series line chart, always-visible text legend with per-series visibility toggles
  (the legend stays visible in the all-hidden state so a hidden series can never become unreachable), a
  text point-detail card mirroring the tooltip (Vico is canvas-drawn, so tooltips are not in the Compose
  semantics tree), the records + labelled 1RM estimates card, and honest empty/no-data states.
- Bodyweight chart on Progress: single-series line over the actual irregular timestamps, its own filter
  row, latest/previous/difference summary, "Change over selected period", and point detail.
- **KI-8 resolved — kg/lb preference:** `domain/model/WeightUnits` is the single shared conversion
  (canonical kg, display lb, `2.2046226218` lb/kg; display 1 decimal, input 2 decimals); the choice is a
  persisted DataStore preference (default KG) with a real Settings control replacing the nonfunctional
  FutureRow; conversion happens at UI boundaries only (workout entry/steppers/validation labels, session
  detail, Home, bodyweight editor/list, Progress summaries/records/charts, history) — canonical kg storage
  is unrounded and untouched, and no DB migration exists or was needed.
- Vico integration verified against the real artifact before use: `com.patrykandpatrick.vico:compose-android:3.4.0`
  (Maven Central AAR, manifest `minSdk 24`; its `org.jetbrains.compose.*` dependencies are empty redirect
  shells aliasing AndroidX Compose — **no second theming stack**, the Compose BOM still wins resolution);
  API surface confirmed from the artifact's own classes (`rememberCartesianChart`, `CartesianChartHost`,
  `runTransaction { lineModel { … } }`, `LineProvider.series`, marker + scroll-state APIs). Colors come from
  the LiftLog theme tokens only.

**Defects found and fixed during verification:**

1. **Vico contract violation (production):** `remember(series) { CartesianChartModelProducer() }` re-created
   the producer whenever the series changed — Vico requires a stable producer with updates delivered via
   `runTransaction`. Any chart recomposition would crash; now a stable `remember { }` with re-run
   transactions. (Caught by the new UI tests on device.)
2. **Suspend DB reads inside `MutableStateFlow.update`** (`ActiveWorkoutViewModel.load`): `update` is a
   CAS-retry loop over a non-suspend lambda, so the repository reads could re-run on contention and, on
   cancellation, surface as uncaught executor errors. All reads hoisted above a pure state merge.
3. **Test infrastructure (Task 5 classes):** ViewModels constructed manually in five Task 5 UI test classes
   were never cleared — the framework only clears provider-managed ViewModels — so orphaned
   `viewModelScope` coroutines (debounced commits, `load` reads) kept querying AFTER the class's harness
   database was deleted, and the resulting "no such table" exceptions were attributed to whatever later
   class happened to be running. Fixed with `ManualViewModelRegistry` (UiTestSupport) + an `@After` release
   (cancels the scope while the harness DB is still alive) in the five classes; two Task 5/6 test waits
   were also made flake-proof (poll the node list instead of a throwing fetch inside `waitUntil`).

**Verification (final sources):**

- `./gradlew assembleDebug` ✅ BUILD SUCCESSFUL.
- `./gradlew testDebugUnitTest` ✅ **127/127** (77 pre-existing + ChartAggregatorTest + RecordsAnalyzerTest +
  DateRangeFilterTest + WeightUnitsTest + ExerciseProgressTooltipTest + extended BodyweightAnalyticsTest /
  NumericInputTest).
- `./gradlew lintDebug` ✅ 0 errors (2 known intentional informational notes).
- `./gradlew connectedDebugAndroidTest` ✅ **150/150 on EACH of liftlog_api24 (7.0) and liftlog_api31 (12)** —
  all pre-existing suites + `AnalyticsTask6Test` (7: eligibility, bucket isolation, tie handling, Unspecified,
  SQL boundaries, archived/custom) + `AnalyticsPerformanceTest` (1: 1,200 sessions × 4 sets over 3 years,
  generous ceilings) + `Task6UiTest` (7: chart/legend/records/1RM, date filters, legend toggles incl. the
  all-hidden recovery, bodyweight chart + full-dataset summary, kg→lb→kg persistence with canonical kg
  unchanged, workout entry in pounds persisting canonical kilograms).
- adb-driven production smoke on BOTH emulators ✅ (fresh `pm clear` installs, scripted through the real UI):
  Settings kg → lb → kg; empty workout → Bench Press → 80 kg × 5 set → complete → finish; Progress exercise
  picker → progression chart + "Best working-set weight" record + "Estimated 1RM (Epley estimate — not an
  actual lift)"; all five exercise date filters; bodyweight 82.5 kg saved → displayed → period filters;
  unit switch to lb converts the display (82.5 kg → 181.9 lb) and back with the stored value unchanged;
  History detail shows the set in the selected unit; 0 fatal exceptions on both devices.
- Release build NOT RUN (Task 8 gate).

**Known-issue deltas:** **KI-8 RESOLVED** (§29). KI-6/KI-9 unchanged; KI-10/KI-11 remain resolved. New
limitations recorded: chart point bucketing uses the device time zone's local day for `started_at` (a set
logged shortly after midnight belongs to the previous local day — documented, deterministic, and consistent
between chart, records, and filters); tooltips/selection are not in the Compose semantics tree (canvas-drawn
chart), so the text point-detail card and the pure `tooltipForPoint`/`bodyweightTooltip` functions carry the
assertable contract.

---

## 24A. Task 7 — Timed exercise support (IMPLEMENTED AND VERIFIED 2026-12-10; design and product decisions APPROVED 2026-12-10)

> **Section-numbering note:** this milestone occupies §24A so the §25–§31 numbering referenced throughout this plan and `ARCHITECTURE.md` (e.g. "§27 decision log", "plan §29") stays intact. **Task numbers carry the APPROVED sequence** (D-T7-6 approved 2026-12-10 — the milestone sequence only; Tasks 8/9 remain unauthorized): Task 7 = timed exercise support (this section), Task 8 = backup/restore/security/exports (§25, formerly "Task 7"), Task 9 = final refinement/QA (§26, formerly "Task 8").

**Status:** `IMPLEMENTED AND VERIFIED — 2026-12-10` (authorized in-session as a single focused milestone; baseline `79fb737`; implementation commits `891154a`, `eb6c8aa`, `1f8b661`, `3797998` + the docs commit; pushed to `origin/master`). Planned by a documentation-only planning session on 2026-12-10 (baseline `5a0956c`; Task 6 accepted). The database is now at **schema version 2** via the approved additive migration (§24A.4); `app/schemas/.../2.json` is committed; the v1 → v2 chain is proven by `MigrationTestHelper` on a representative legacy fixture. The gating product decisions were approved on 2026-12-10 (§28): D-T7-1 (the §24A.3 measurement model), D-T7-2 (all three measurement modes including the `REPS_AND_DURATION` per-set channel-selection UI), D-T7-3 (DEFER — no stopwatch in Task 7), D-T7-4 (built-ins stay frozen), and D-T7-6 (milestone sequence 7 → 8 → 9); **D-T7-5 remains OPEN** (the `.fitlog` v2 payload policy — a Task 8 decision, not a Task 7 blocker; the Task 8 serialization handoff is documented, not implemented, in §24A.8). Verification: 148/148 JVM unit tests; 186/186 instrumentation tests on EACH of liftlog_api24 (7.0) and liftlog_api31 (12); lint 0 errors; adb-driven production smokes 11/11 checks on each emulator with 0 fatal exceptions. **KI-9 is RESOLVED.** Tasks 8/9 remain unauthorized.

**Prerequisites:** Task 6 complete and accepted (satisfied — accepted 2026-12-10, baseline `5a0956c`). Product decisions approved 2026-12-10 (§28): D-T7-1…D-T7-4 and D-T7-6; D-T7-5 remains OPEN but is a Task 8 decision and does not block Task 7. Implementation was authorized in-session 2026-12-10 and is now complete. No other task blocked it.

### 24A.1 Product requirement

Timed exercises must record the **actual duration in seconds of each individual set** as a first-class measurement — not a repetition count stored in a field with a different interpretation. Worked example (the product owner's):

| Spanish Squat — target 30–45 s | Set 1 | Set 2 | Set 3 |
|---|---:|---:|---:|
| Actual duration | 38 s | 42 s | 35 s |

Other cases: planks, wall sits, dead hangs, isometric holds, timed rehabilitation exercises. The feature must NOT be limited to Spanish squats or any fixed exercise list — every exercise is configurable. Duration and external weight are independent: a timed exercise may be weighted (weighted plank, weighted dead hang), so the model must not assume timed exercises are bodyweight-only.

### 24A.2 Investigation summary (what exists today)

Inspected against baseline `5a0956c` (no changes made):

- The v1 `ExerciseType` enum already contains `TIMED`, and the frozen catalog uses it (Plank, Side Plank, cardio machines — catalog data only, weight convention `NONE`, not selectable for custom exercises per the Task 3 decision).
- `set_entries` has **no duration column**; Task 4 deliberately refused to store seconds in `actual_reps` (that mapping would misrepresent records and poison the Task 6 analytics/PR/1RM pipeline). Recorded as KI-9.
- `exercise_type` **conflates two orthogonal dimensions**: load handling (`WEIGHTED` / `BODYWEIGHT_PLUS_LOAD` / `BODYWEIGHT_ONLY`) and measurement behavior (`REP_ONLY` / `TIMED`). Validation currently couples `TIMED` → weight convention `NONE`, which contradicts the requirement that timed exercises may be weighted.
- `REP_ONLY` is **user-selectable for custom exercises** today (`ExerciseEditorScreen.CUSTOM_TYPE_OPTIONS` offers WEIGHTED / BODYWEIGHT_PLUS_LOAD / BODYWEIGHT_ONLY / REP_ONLY), so `REP_ONLY` rows are real user data, not just catalog history — the corrected model must map them without reinterpretation.
- `Validation.requireWeightConventionMatchesType` derives the weight convention from `exercise_type`, so today load handling and measurement behavior share a single write-path rule.
- Task 6 analytics bucket exclusively on `(target_rep_min, target_rep_max)` and plot weight; nothing in the analytics chain can distinguish a duration from reps today.

### 24A.3 Measurement model (APPROVED 2026-12-10 — D-T7-1; corrected 2026-12-10 after architecture review)

**Recommendation: three independent dimensions — `measurement_mode`, a new `load_mode`, and the existing `weight_convention`. `exercise_type` becomes a deprecated legacy classification. Do NOT reuse `actual_reps`; do NOT extend `ExerciseType`.**

> **Correction note (architecture review, 2026-12-10):** the earlier draft of this section claimed `exercise_type` could simply "remain unchanged as the load-handling dimension". That is not accurate: the existing enum encodes measurement behavior as well (`REP_ONLY` = "repetitions, weight never recorded"; `TIMED` = "duration, reps stay null"), and `REP_ONLY` is user-selectable for custom exercises today. The corrected model separates the dimensions explicitly instead of relying on an over-loaded column. No existing enum value is silently reinterpreted and no stored record changes meaning.

**The three independent dimensions:**

1. **Measurement mode** — new enum `MeasurementMode { REPS, DURATION, REPS_AND_DURATION }`, stored as TEXT names via the existing `@TypeConverter` convention (ARCHITECTURE.md §5.1), on a new `exercises.measurement_mode` column, `NOT NULL DEFAULT 'REPS'`.
2. **Load handling** — new enum `LoadMode`, stored the same way, on a new `exercises.load_mode` column, `NOT NULL`:
   - `EXTERNAL_WEIGHT` — external load is the exercise's weight (legacy `WEIGHTED`).
   - `BODYWEIGHT_PLUS_LOAD` — bodyweight movement plus optional added external load, e.g. weighted pull-ups (legacy `BODYWEIGHT_PLUS_LOAD`).
   - `BODYWEIGHT_ONLY` — bodyweight movement only, no external load (legacy `BODYWEIGHT_ONLY`).
   - `NO_EXTERNAL_LOAD` — no external load is recorded for this exercise; the model makes no bodyweight-only claim (legacy `REP_ONLY` — "weight is never recorded" — and legacy `TIMED`, whose v1 rows never carried weight because validation forced convention `NONE`; e.g. Treadmill is not naturally a "bodyweight-only" exercise, so a neutral value is the truthful backfill).
3. **Weight convention** — the existing `WeightConvention { NONE, PER_ITEM, COMBINED_TOTAL }`, unchanged; now validated against `load_mode` instead of `exercise_type`.

**Every existing `ExerciseType` value and its mapping.** Built-in AND custom rows migrate identically — v1 validation (`requireWeightConventionMatchesType`) guarantees every stored row satisfies these pairings, so each backfill only declares what existing rows already are:

| Legacy `exercise_type` | Meaning in v1 | `measurement_mode` | `load_mode` | `weight_convention` (unchanged) |
|---|---|---|---|---|
| `WEIGHTED` | loaded work; weight primary | `REPS` | `EXTERNAL_WEIGHT` | `PER_ITEM` / `COMBINED_TOTAL` |
| `BODYWEIGHT_PLUS_LOAD` | bodyweight + optional added load | `REPS` | `BODYWEIGHT_PLUS_LOAD` | `PER_ITEM` / `COMBINED_TOTAL` |
| `BODYWEIGHT_ONLY` | bodyweight movement only | `REPS` | `BODYWEIGHT_ONLY` | `NONE` |
| `REP_ONLY` | reps; weight never recorded | `REPS` | `NO_EXTERNAL_LOAD` | `NONE` |
| `TIMED` | duration; reps stay null | `DURATION` | `NO_EXTERNAL_LOAD` | `NONE` |

No row is rewritten beyond these two new columns; every stored `exercise_type`, `weight_convention`, and set value keeps its exact v1 meaning. Custom exercises created with `REP_ONLY` map through the same table (v1 forced their convention to `NONE`, so `NO_EXTERNAL_LOAD` is exactly true for them).

**Authoritative fields for new exercises:** the application treats `load_mode` + `measurement_mode` + `weight_convention` as the authoritative configuration for new exercises and for every edit of an existing one; the exercise editor offers load class and measurement mode as independent choices (a weighted, timed exercise is therefore representable).

**Role of `exercise_type` — deprecated, not removed:** it stays in the database (removal would require a destructive table rebuild, break v1 backup readers, and rewrite history rows). It is **never rewritten** — not by the migration, not by later edits of `load_mode`/`measurement_mode`, not by renames. For newly created exercises the app writes a deterministic **frozen legacy alias** derived from `load_mode` (`EXTERNAL_WEIGHT` → `WEIGHTED`, `BODYWEIGHT_PLUS_LOAD` → `BODYWEIGHT_PLUS_LOAD`, `BODYWEIGHT_ONLY` → `BODYWEIGHT_ONLY`, `NO_EXTERNAL_LOAD` → `REP_ONLY`) solely to keep the `NOT NULL` column populated for legacy readers/exports; the shim value is never used for validation, UI behavior, or analytics and is documented as such (owner sign-off on this deprecation policy is part of D-T7-1).

**Rejected load-model alternatives (Finding 1 trade-offs):**

- **F1 — keep `exercise_type` as the de-facto load column and add only `measurement_mode`** (the earlier draft of this proposal). Rejected: the enum keeps its dual meaning permanently; a weighted timed custom exercise would have to be stored as `exercise_type = WEIGHTED`, a value whose documented meaning ("loaded work; weight is the primary metric") already bundles a repetition bias; validation would need two permanent rule sets (legacy rows keyed on `exercise_type`, new rows keyed on the usable subset); and raw-database/backup readers would see one column whose effective semantics shift by row era. One extra `NOT NULL` column is cheaper than a permanently ambiguous one.
- **F2 — extend `ExerciseType` with combined values** (`WEIGHTED_TIMED`, …): the B2 rejection below stands — combinatorial growth, permanent conflation, and rewriting stored TEXT values.
- **F3 — drop `exercise_type` via a table-recreation migration:** not additive, forces full table rebuilds, and invalidates every v1 backup/export that reads the column. Rejected.

**First-class duration columns** (all nullable, INTEGER seconds):

- `exercises.default_duration_min_seconds` / `default_duration_max_seconds` — exercise-level target defaults, mirroring `default_rep_min/max`.
- `routine_exercises.default_duration_min_seconds` / `default_duration_max_seconds` — routine-slot defaults.
- `set_entries.actual_duration_seconds`, `set_entries.target_duration_min_seconds`, `set_entries.target_duration_max_seconds` — the atomic record. Target values are **copied at set creation** (manual override > session > routine default > exercise default), never inferred later — exactly the existing rep-range rule.

**Weight stays independent of measurement type.** `weight_kg` remains optional on any set regardless of mode; the `TIMED → NONE` validation coupling is replaced by the `load_mode ↔ weight_convention` rule below — a DURATION exercise whose load mode allows external weight (`EXTERNAL_WEIGHT` / `BODYWEIGHT_PLUS_LOAD`) may use `PER_ITEM`/`COMBINED_TOTAL`. Built-ins stay rename + archive only (D-T7-4 unchanged), so weighted timed exercises are custom exercises.

**Per-set channel semantics** (enforced at the repository validation boundary, KI-7 pattern, keyed on the session exercise's **snapshot** mode — §24A.5):

- `REPS` → duration columns must be NULL.
- `DURATION` → rep columns must be NULL.
- `REPS_AND_DURATION` → a completed set records at least one channel; either or both may be populated per set.

This makes every set **self-describing**: the populated channel plus the copied target values fully determine how the record's values are interpreted.

**Configuration lives at exercise level; each session freezes it.** `measurement_mode`, `load_mode`, and `weight_convention` on `exercises` drive defaults for NEW session exercises; every `session_exercises` row **snapshots all three** at creation and the snapshots govern that session exercise forever (§24A.5). The earlier draft's claim that set rows alone suffice was insufficient: an empty or incomplete set carries no channel data to be self-describing, and set-level validation must not key on a library value that can change later. The final snapshot review extended this from `measurement_mode` alone to the full governing configuration, because `load_mode` and `weight_convention` equally govern load validation and interpretation and must not be mutable underneath an existing session.

**Alternatives considered (rejected):**

- **B1 — store seconds in `actual_reps`.** Rejected: silently misrepresents the record, corrupts the accepted Task 6 analytics/PR/1RM semantics, and violates plan §10 (measurements must keep their meaning). The Task 4 KI-9 decision already rejected this mapping.
- **B2 — extend `ExerciseType` with combined values** (e.g. `WEIGHTED_TIMED`, `TIMED_WITH_LOAD`, …). Rejected: combinatorial explosion, conflates load and measurement permanently, and would require rewriting stored TEXT enum values in existing rows, routines, and backups.
- **B3 — duration columns with no mode column (interpret history purely by data shape).** Rejected: UI defaults, validation exclusivity, and analytics routing need a declared per-exercise behavior; data shape alone cannot distinguish "a rep set with an Unspecified range" from "an intentionally empty duration set", and it would allow silently mixed records.
- **B4 — a separate `set_durations` child table.** Rejected: splits the atomic set record across two rows, complicates the copied-target/cascade/frozen-identity invariants, and buys nothing at this scale.
- **B5 — a per-set `measurement_mode` snapshot on `set_entries` instead of a `session_exercises` snapshot.** Rejected: every set of one session exercise would carry the same value by construction, so per-set storage adds drift risk (a partial update could split one session exercise's sets across two modes) without adding expressive power; the session-exercise row is the natural governing scope (§24A.5).

### 24A.4 Schema change and migration (Room v1 → v2; IMPLEMENTED AND VERIFIED 2026-12-10; design recalculated 2026-12-10 — final load-configuration snapshot review)

An additive-only migration (no destructive path, per plan §10 and ARCHITECTURE.md §5.4): **12 `ALTER TABLE` operations and 5 `UPDATE` backfills**, adding 4 columns to `exercises`, 2 to `routine_exercises`, 3 to `set_entries`, and 3 to `session_exercises`:

```sql
-- Migration 1 → 2 (IMPLEMENTED AND SHIPPED 2026-12-10 — Task 7; verified by SchemaMigrationTest)
-- exercises: measurement mode, load mode, duration target defaults (4 columns)
ALTER TABLE exercises          ADD COLUMN measurement_mode TEXT NOT NULL DEFAULT 'REPS';
ALTER TABLE exercises          ADD COLUMN load_mode TEXT NOT NULL DEFAULT 'NO_EXTERNAL_LOAD';
ALTER TABLE exercises          ADD COLUMN default_duration_min_seconds INTEGER;
ALTER TABLE exercises          ADD COLUMN default_duration_max_seconds INTEGER;
-- routine_exercises: duration target defaults (2 columns)
ALTER TABLE routine_exercises  ADD COLUMN default_duration_min_seconds INTEGER;
ALTER TABLE routine_exercises  ADD COLUMN default_duration_max_seconds INTEGER;
-- set_entries: the atomic duration record (3 columns)
ALTER TABLE set_entries        ADD COLUMN actual_duration_seconds INTEGER;
ALTER TABLE set_entries        ADD COLUMN target_duration_min_seconds INTEGER;
ALTER TABLE set_entries        ADD COLUMN target_duration_max_seconds INTEGER;
-- session_exercises: the historical measurement/load-configuration snapshots (3 columns)
ALTER TABLE session_exercises  ADD COLUMN measurement_mode TEXT NOT NULL DEFAULT 'REPS';
ALTER TABLE session_exercises  ADD COLUMN load_mode TEXT NOT NULL DEFAULT 'NO_EXTERNAL_LOAD';
ALTER TABLE session_exercises  ADD COLUMN weight_convention TEXT NOT NULL DEFAULT 'NONE';

-- Backfill 1 — measurement mode from the legacy classification (§24A.3 mapping table):
UPDATE exercises SET measurement_mode = 'DURATION' WHERE exercise_type = 'TIMED';
-- every other exercise row keeps the column default 'REPS'

-- Backfill 2 — load mode from the legacy classification (§24A.3 mapping table):
UPDATE exercises SET load_mode = CASE exercise_type
  WHEN 'WEIGHTED'              THEN 'EXTERNAL_WEIGHT'
  WHEN 'BODYWEIGHT_PLUS_LOAD'  THEN 'BODYWEIGHT_PLUS_LOAD'
  WHEN 'BODYWEIGHT_ONLY'       THEN 'BODYWEIGHT_ONLY'
  WHEN 'REP_ONLY'              THEN 'NO_EXTERNAL_LOAD'
  WHEN 'TIMED'                 THEN 'NO_EXTERNAL_LOAD'
END;

-- Backfills 3–5 — initialize the three session snapshots from the (already backfilled)
-- exercise rows. Runs AFTER backfills 1–2. Every existing session exercise copies its
-- exercise's configuration verbatim, so existing sessions containing ANY of the five
-- legacy ExerciseType values retain their original configuration: measurement_mode is
-- 'DURATION' for sessions of TIMED catalog exercises and 'REPS' otherwise (exactly the
-- truth for v1 data — no v1 set ever recorded a duration; KI-9), and load_mode /
-- weight_convention are exact copies of the backfilled exercise values, which only
-- declare what v1 validation already guaranteed (§24A.3 mapping table).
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

Properties (mandatory acceptance criteria for Task 7):

- **Every existing workout, set, timestamp, target range, weight, convention, and repetition value is preserved with identical meaning.** All new columns are nullable or defaulted; no existing value — including `exercise_type` and `weight_convention` — is rewritten, reinterpreted, or backfilled beyond the mappings above (which only declare what every existing row already is, per the §24A.3 table guaranteed by v1 validation). The three session-snapshot backfills copy configuration only and never touch a stored set value.
- Old sessions keep their governing configuration forever: the three `session_exercises` snapshots are never updated when the library exercise changes (24A.5). Set values are additionally self-describing (populated channel + copied targets).
- Room `exportSchema = true` produces `app/schemas/.../2.json` (committed); a `MigrationTestHelper` test proves 1 → 2 on a real v1 database; `fallbackToDestructiveMigration` remains forbidden.
- **`MigrationTestHelper` fixtures (representative v1 data; all three snapshots asserted after migration):** (1) a `WEIGHTED` + `PER_ITEM` exercise with a completed session (sets with weight, reps, exact target ranges, warm-up and completion flags) — survives byte-identical, backfills the exercise `REPS`/`EXTERNAL_WEIGHT`, and its session exercise snapshots `REPS`/`EXTERNAL_WEIGHT`/`PER_ITEM`; (2) a custom `REP_ONLY` + `NONE` exercise with a session — backfills `REPS`/`NO_EXTERNAL_LOAD` and snapshots `REPS`/`NO_EXTERNAL_LOAD`/`NONE`; (3) a `BODYWEIGHT_PLUS_LOAD` row with a session — snapshots copy the exercise verbatim; (4) a `BODYWEIGHT_ONLY` row with a session — completing coverage of **all five legacy `ExerciseType` values**, each of which retains its original configuration in both the exercise row and its session snapshots; (5) a seeded `TIMED` catalog exercise (Plank) with an existing session exercise whose sets are completion-only — the exercise backfills `DURATION`/`NO_EXTERNAL_LOAD` and **its `session_exercises` row snapshots `DURATION`/`NO_EXTERNAL_LOAD`/`NONE`** while its sets stay untouched; (6) an in-progress session — its snapshots backfill like any other row and the session remains resumable; (7) all durations/targets on pre-existing rows are NULL, no row count changes anywhere, and **no existing set, weight, convention, target, timestamp, or identity is rewritten anywhere**.
- Import/export compatibility: the `.fitlog` payload and CSV exports gain optional fields — proposed as payload schema `liftlog-backup-v2` (24A.8); **Task 8 owns the implementation**, and the format change requires owner approval per the D4 policy (format semantics are never changed silently).

### 24A.5 Historical-data semantics: the session measurement/load-configuration snapshots (Finding 2 correction + Finding 3 extension, 2026-12-10)

The earlier draft relied solely on set rows being "self-describing through populated measurement fields". That is insufficient: an **empty or incomplete set carries no channel data**, and validating sets against the exercise's **current** library mode would let a later edit silently change the rules an old session is judged by. The corrected mechanism freezes the governing configuration per session exercise; the final review (Finding 3) extended the snapshot from `measurement_mode` alone to **all three** governing fields, because `load_mode` and `weight_convention` equally govern load validation and interpretation and must never change underneath an existing session:

- **`session_exercises.measurement_mode`, `session_exercises.load_mode`, and `session_exercises.weight_convention` are snapshots** copied from the corresponding `exercises` fields when the session exercise is created (session start, copy-from-routine, or runtime add-exercise) and are **never updated afterwards**. Together they govern **every set of that session exercise, for the lifetime of the row**. A per-set snapshot was rejected as redundant and drift-prone (B5, §24A.3).
- **The snapshots are the only source of truth for an existing session exercise's behavior:** validation of new sets and of edits to historical sets; whether external weight is permitted (`load_mode`); interpretation of historical weight values and their convention (`weight_convention`); resuming an unfinished session; and displaying the session exercise's historical configuration. The **current** exercise configuration applies only to newly created session exercises. Routine templates continue to resolve the current exercise configuration when a new workout is started (the existing copy-at-start semantics).
- **The measurement snapshot alone governs per-set channel rules.** The `REPS_AND_DURATION` per-set channel semantics (either or both channels) are unchanged and keyed on the `measurement_mode` snapshot only — the load snapshots never alter channel exclusivity, and the two configuration dimensions are not conflated.
- How each required case is handled:
  - **A set created before any measurement was entered** — valid: the snapshot supplies the mode; NULL channel = empty set, which is always allowed (§24A.5 validation rules).
  - **An incomplete set with no actual reps or duration** — same: channel exclusivity is checked against the snapshot, and "at least one channel" applies only to **completed** sets, never to incomplete ones.
  - **An exercise whose mode changes after a completed session** — the session exercise keeps its snapshot; the exercise's new mode affects only future session exercises. The old session neither revalidates differently nor recharts differently.
  - **Editing an old completed session after that exercise's mode changed** — validation runs against the snapshot, so a previously valid set is never rejected merely because the current library configuration differs.
  - **An exercise changes `load_mode` after a completed session** (e.g. `BODYWEIGHT_PLUS_LOAD` → `BODYWEIGHT_ONLY`) — the session keeps its load snapshot: external weight stays permitted under the frozen configuration, historical sets are validated by the original rules, and no historical set is ever rejected or reinterpreted. The new load mode applies only to future session exercises.
  - **An exercise changes `weight_convention` after a completed session** (e.g. `PER_ITEM` → `COMBINED_TOTAL`) — historical weight values keep being interpreted, displayed, and grouped by the frozen snapshot convention; no stored weight is rewritten or rescaled.
  - **Displaying a historical session's exercise configuration** — History and session-detail views read the three snapshots, never the mutable exercise row.
  - **An unfinished workout resumed after the exercise's configuration changed** — the `session_exercises` rows already exist with their snapshots; resumed and newly added sets within that session are governed by the frozen snapshot. Adopting a changed mode requires starting a new session — the governing mode of an existing session never changes silently.
  - **`REPS_AND_DURATION`** — the mode is per session exercise (uniform for all its sets); an individual set may populate reps, duration, or both, per the channel rules below.
- **Set rows remain self-describing for their values:** the populated channel (`actual_reps` vs `actual_duration_seconds`) and the copied target values determine how stored numbers are interpreted; analytics route by these stored channels, never by any mode field.
- **Routine edits never touch history:** the existing copy-at-start semantics extend unchanged to duration defaults (`routine_exercises.default_duration_*` are copied into set rows at session start, exactly like rep defaults).
- **Exercise renames/archival** keep the existing live-join semantics (§5.2 of `ARCHITECTURE.md`); `measurement_mode`/`load_mode`/`weight_convention` changes on an exercise affect only future default resolution and future sessions, never the meaning of stored sets.

**Validation boundaries (repository layer, KI-7 pattern — Room cannot express CHECKs), with the new/historical split made explicit:**

- **A newly created or edited set** is validated against the **snapshots** of its `session_exercises` row (never against the current library exercise):
  - Channel exclusivity per the snapshot measurement mode: `REPS` → duration columns NULL; `DURATION` → rep columns NULL; `REPS_AND_DURATION` → a **completed** set records at least one channel (either or both); an **incomplete** set may leave channels empty in every mode.
  - `actual_duration_seconds` NULL or an integer in the sanity band **1…86 400 s**. This is an **engineering limit**, not a product rule: it rejects meaningless/absurd values (0 or negative, unit mistakes, 24 h ceiling) at the write boundary. Invalid values are surfaced exactly like other invalid set inputs — inline per-field errors, unparsable/out-of-range values are never written, and completion/exit is blocked with an actionable message by the existing invalid-buffer machinery (ARCHITECTURE.md §7.8).
  - Duration **target** ranges follow the rep-range rule verbatim: both bounds NULL (Unspecified) or both present, integer, min ≤ max, each bound within the same 1…86 400 s band (a target outside it is nonsensical; uniform bounds keep validation simple — engineering decision). No half-specified ranges.
  - Target-range resolution never mixes channels (a DURATION session exercise never resolves a rep range and vice versa); the resolved range is copied into the set row at creation.
  - External-weight permission and convention come from the **load snapshots**: a set may record external weight only when the `load_mode` snapshot is `EXTERNAL_WEIGHT`/`BODYWEIGHT_PLUS_LOAD`; a `BODYWEIGHT_ONLY`/`NO_EXTERNAL_LOAD` session exercise never accepts an external weight value. The `load_mode ↔ weight_convention` rule (§24A.3) is enforced at session scope against the snapshots.
- **An existing historical set being edited** is validated by the **same snapshot-based rules — including the load snapshots**: a previously valid set (e.g. weight recorded under the original load configuration) is never rejected or reinterpreted merely because the current library configuration differs. Stored data that predates a mode change keeps its meaning because its channel and copied targets are self-describing.
- **Exercise-level rules** (independent of any session): `load_mode ↔ weight_convention` consistency when the exercise itself is created/edited (§24A.3 — replaces the `exercise_type` coupling); duration defaults all-or-nothing like rep defaults; built-ins stay rename + archive only (D-T7-4). The same consistency rule is enforced at session scope against the load snapshots when validating sets (above).

### 24A.6 Workout, History, resume, and input behavior

- **All three measurement modes (D-T7-2 APPROVED 2026-12-10):** Task 7 supports `REPS`, `DURATION`, and `REPS_AND_DURATION`; for `REPS_AND_DURATION` an individual set records reps, duration, or both via **per-set channel selection** (the channel rules of §24A.5). The initial implementation is NOT silently reduced to reps-only and duration-only exercises.
- **Workout screen:** duration-mode sets replace the weight/reps inputs with a seconds input (stored and parsed as plain integer seconds; display may format as `m:ss` but entry always accepts plain seconds — the canonical value is never ambiguous). ± steppers (±5 s — shipped in Task 7) plus direct entry reuse the existing debounced/serialized autosave, write-mutex, exit-flush gate, and editor-lock machinery unchanged.
- **Completion and warm-up:** identical semantics to rep sets — never completed merely because a value was entered; warm-up chip unchanged.
- **Per-set details sheet:** the target-range override extends with a target duration range (same all-or-nothing rule).
- **Previous performance and prefill:** the previous-session suggestion shows previous durations; prefill copies target durations, weight, and warm-up as **plan data** and never copies actual durations, completion, or any result (the existing plan-vs-results rule, extended verbatim).
- **History:** session detail shows durations (`38 s` / `1:05`); editing completed sessions uses the existing `saveCompletedSession` frozen-identity boundary unchanged — identity, timestamps, and provenance stay frozen.
- **Resume after process death:** no new mechanism; the existing database-driven resume covers duration buffers because they persist through the same autosave path.
- **Fast input decision:** the first implementation ships **numeric seconds entry + steppers only**. A running stopwatch is an **optional enhancement, not a prerequisite** (D-T7-3): a live timer adds timer-state persistence, process-death semantics, backgrounding, and autosave interactions that are not essential to logging past performances (the common case for planks/holds/Spanish squats is "I held it about X seconds"). **Decision (D-T7-3 APPROVED 2026-12-10 — DEFER):** no running stopwatch or timer is implemented in Task 7; numeric duration entry and increment/decrement controls are the implementation. Stopwatch functionality can be considered in a future milestone.
- **The repetition workflow is unchanged** for every existing repetition-based exercise — same fields, same defaults, same validation, same charts.

### 24A.7 Analytics and personal records (Progress)

Duration analytics mirror the accepted Task 6 rules (ARCHITECTURE.md §8.1/§8.2) per channel; **duration and repetition values are never mixed in one chart or record calculation**:

- **Duration chart eligibility:** completed session + completed set + working set (`is_warmup = 0`) + `actual_duration_seconds IS NOT NULL`. No weight requirement (the weight chart's `weight_kg IS NOT NULL` filter belongs to the weight channel only).
- **Buckets:** exact `(target_duration_min_seconds, target_duration_max_seconds)` pairs; `(NULL, NULL)` is the explicit "Unspecified" series, never merged.
- **Grouping/value:** local calendar day of `started_at`; y = **maximum** duration in the group (per-set durations are never summed — consistent with the max-weight rule).
- **Deterministic representative:** among tied maxima, greatest `updated_at`, tie-break lexicographically smallest `set_id`, with the tie count retained ("+N tied sets") — identical to the weight chart's rule.
- **Records:** longest duration per duration bucket and per actual-duration variant; recalculated on demand, never persisted (existing PR policy).
- **Exclusions:** no estimated 1RM for duration-only exercises (Epley is repetition-based); weight-progression/1RM analytics stay weight-channel-only. A weighted timed exercise may show both a duration chart and (optionally) its weight history as separate views.
- **Reused surfaces:** date filters (1M/3M/6M/1Y/ALL), legend with visibility toggles, text tooltip mirror, and picker behave as in Task 6. Durations have no kg/lb conversion — seconds are canonical; `m:ss` is display formatting only.
- **Mixed-channel exercises** (`REPS_AND_DURATION`, or history spanning a mode change) get separate per-channel chart/records views routed by the **stored channel** — never by the exercise's current mode and never by the session snapshot (the snapshots govern validation, UI defaults, and interpretation, not analytics routing). A session whose snapshot is `DURATION` keeps charting durations even if the library exercise later switches to `REPS`; repetition and duration analytics stay separate at all times.
- **Weight analytics keep reading per-set stored values**, but the convention applied to them (and the chart/records grouping by convention) comes from the session exercise's `weight_convention` **snapshot**, never the current exercise row — an exercise's convention change can never re-bucket or reinterpret historical weight values. The three data layers stay explicitly distinct: **current exercise configuration** (future sessions only), **session-exercise snapshots** (existing session behavior and validation), and **per-set stored values** (analytics and historical records).

### 24A.8 Backup, export, and portability implications (Task 8 owns implementation; OPEN — D-T7-5)

> SUPERSEDED by BACKUP.md (simplified Task 8, 2026-12-10). Retained for history only; not authorized.

- **Container/crypto unchanged:** magic, `formatVersion = 0x01`, KDF/cipher ids and parameters, AAD convention, and ceilings are untouched — D4 is not affected.
- **Payload schema evolves to `liftlog-backup-v2`:** optional fields added to `exercises` (`measurementMode`, `loadMode`, `defaultDurationMinSeconds/Max`), `sessionExercises` (the measurement/load-configuration snapshots: `measurementMode`, `loadMode`, `weightConvention`), `routineExercises` (duration defaults), and `sets` (`actualDurationSeconds`, `targetDurationMin/MaxSeconds`), plus the new `MeasurementMode` and `LoadMode` enums. `exerciseType` remains in the payload as the legacy classification it is.
- **Compatibility policy (CORRECTED 2026-12-10 — Task 8 planning pass):** readers accept v1 and v2; a **v1 payload is upgraded in memory using the exact shipped `MIGRATION_1_2` / §24A.3 mapping per legacy `exerciseType` — NOT a blanket `REPS`**: `WEIGHTED`/`BODYWEIGHT_PLUS_LOAD`/`BODYWEIGHT_ONLY`/`REP_ONLY` → `REPS`; **`TIMED` → `DURATION`** (the earlier "`measurementMode = REPS` for every v1 exercise" wording contradicted the shipped migration and the plan §24A.3 mapping table and is superseded — see `ARCHITECTURE.md` §11.2.2). Duration fields import as **NULL for every v1 record, including TIMED** — v1 never logged durations, so no historical duration measurement is ever invented — and the session-exercise snapshots are derived from the corresponding **upgraded exercise inside the same file** (the migration-backfill analogue; never from the installed library). Existing records keep their meaning with no file rewrite. Writers emit v2. Unknown versions are rejected (existing rule). This is a payload-format change and therefore requires documented compatibility impact and **fresh owner approval** (D4 policy).
- **CSV/JSON exports** gain the duration columns (sets CSV) and `measurement_mode` (exercises CSV) — specified with the Task 8 export work.

**Task 8 serialization handoff (DOCUMENTED by Task 7 — NOT implemented here; D-T7-5 remains OPEN and the payload policy needs fresh owner approval before Task 8 starts):** the `.fitlog` payload writer/reader must serialize, per record: `exercises` → `measurementMode`, `loadMode`, `defaultDurationMinSeconds`/`defaultDurationMaxSeconds`; `routineExercises` → `defaultDurationMinSeconds`/`defaultDurationMaxSeconds`; `sets` → `actualDurationSeconds`, `targetDurationMinSeconds`/`targetDurationMaxSeconds` (plain integer seconds, the canonical stored unit — never `m:ss`); `sessionExercises` → the three frozen configuration snapshots `measurementMode`, `loadMode`, `weightConvention` (they are part of the historical record and MUST round-trip exactly — a restore may never re-derive them from the current exercise configuration); plus the two new enums (`MeasurementMode`, `LoadMode`) as TEXT names. `exerciseType` stays in the payload as the deprecated legacy classification it is and is never rewritten. The compatibility policy above (v1 payloads upgraded in memory via the exact per-`exerciseType` mapping — `TIMED` → `DURATION` with NULL durations; snapshots derived from the in-file upgraded exercise; writers emit v2; unknown versions rejected; container/crypto untouched) is the documented proposal — it becomes binding only when the product owner approves D-T7-5. **Compatibility limitation (added by the 2026-12-10 design-correction pass; REVISED by the 2026-12-10 follow-up):** value preservation for v1 payloads is NOT unconditionally compatible with v2 snapshot validation — two normal-flow anomaly classes (L1: rep targets on TIMED sets from routine slot defaults; L2: weight under a reclassified non-weight load snapshot) require the §11.2.2.1 resolution rules (verbatim preservation + disclosure; strict rejection otherwise), recorded as a prominent D-T7-5 known limitation in plan §28 and `ARCHITECTURE.md` §11.2.2.1. **Follow-up (2026-12-10):** the SAME L1/L2 shapes exist in live migrated v2 databases and the Task 8 writer serializes them verbatim (no transformation/filtering is specified), so a strict-v2 reader would reject the app's own backups — the recommended Option A therefore allows exactly those two enumerated shapes in **BOTH payload versions** (verbatim preservation + disclosure counts; everything else — including `actualReps` under a DURATION snapshot — rejects in both); see `ARCHITECTURE.md` §11.2.2.1. **Final pass (2026-12-10):** the L1 shape is now PROVENANCE-SCOPED — all §11.2.2.1 conditions must hold (frozen built-in TIMED exercise identity + DURATION/`NO_EXTERNAL_LOAD`/`NONE` snapshot triple + valid all-or-nothing rep range); rep targets under a DURATION snapshot of any other exercise (incl. custom) reject the file — and the L2 limitation is explicit: no migration marker exists, so any structurally valid L2 record may be an unverifiable third-party record, disclosed as a legacy-compatible anomaly whose origin cannot be distinguished by the current schema.

### 24A.9 Scope, exclusions, dependencies

**In scope (approved 2026-12-10; IMPLEMENTED AND VERIFIED 2026-12-10 — authorized in-session as a single focused milestone and formally accepted by the product owner; the two corrective passes are recorded in `ARCHITECTURE.md` §7.15/§7.15.1 and plan §30):** schema v2 + additive migration (12 `ALTER TABLE` columns: `measurement_mode` + `load_mode` + duration defaults on `exercises`/`routine_exercises`, the duration record on `set_entries`, the `measurement_mode` + `load_mode` + `weight_convention` snapshots on `session_exercises`) + `2.json` export + migration test; domain models, mappers, and validation invariants; exercise editor (custom exercises select load mode and measurement mode independently; `exercise_type` becomes read-only legacy data; built-in TIMED rows become value-loggable as DURATION via the backfill); routine-editor duration defaults; duration set logging in the workout screen (entry/steppers/details sheet/prefill/previous performance) with per-set channel selection for `REPS_AND_DURATION` sets (D-T7-2 — all three measurement modes ship in this task); History display and editing validated against the session snapshot; duration analytics + records in Progress; full test suite; documentation updates.

**Exclusions:** backup/restore implementation (Task 8); the stopwatch timer (excluded from Task 7 — D-T7-3 APPROVED: DEFER, 2026-12-10); Retro theme and release hardening (Task 9); changes to existing rep-based behavior, charts, PR/1RM rules, or catalog rows (no re-seeding: existing TIMED rows are neither renamed nor re-typed — not even their stored `exercise_type`, which is never rewritten — the `measurement_mode`/`load_mode` backfills handle their interpretation); any new dependency.

**Dependencies:** Task 6 (accepted). Blocks Task 8 (the backup format must snapshot the final, stable data model — §25 prerequisites).

### 24A.10 Acceptance criteria and test gates (complete — Task 7 implemented, verified, and accepted)

- [x] Owner approval of §24A.3 (three-dimension model, `load_mode`, `exercise_type` deprecation + legacy-alias policy, session measurement/load-configuration snapshots) and resolution of D-T7-1…D-T7-6 (§28) recorded before any code change. **RECORDED 2026-12-10:** D-T7-1, D-T7-2, D-T7-3 (DEFER), D-T7-4, and D-T7-6 APPROVED; **D-T7-5 remains OPEN** (a Task 8 decision, not a Task 7 blocker). Task 7 implementation was authorized in-session 2026-12-10, is complete, and was formally accepted.
- [x] Room version 2 with the additive migration (12 `ALTER TABLE` columns + 5 backfill UPDATEs per §24A.4); `app/schemas/.../2.json` committed; the `MigrationTestHelper` 1 → 2 test proves every pre-seeded v1 record survives with identical meaning and the backfills are exact. **DONE 2026-12-10:** `MIGRATION_1_2` (12 `ALTER TABLE` + 5 backfill `UPDATE`s; the legacy CASE deliberately has no `ELSE` so an unexpected legacy value fails loudly instead of guessing) wired via `addMigrations`; `SchemaMigrationTest` (2 tests) runs the chain on a real v1 database containing all five legacy `ExerciseType` values (incl. a `BODYWEIGHT_ONLY` fixture, a completed TIMED session, and an in-progress session), asserts every backfill + all three snapshot columns per row, full data preservation, no synthesized durations, and loud failure on an unexpected legacy enum; `RoomSchemaTest` asserts the v2 contract vs the committed `2.json`.
- [x] Validation invariants (§24A.5) implemented at the repository boundary with JVM unit tests. **DONE 2026-12-10:** `requireSetEntryForSnapshot` (channel rules keyed on the session measurement snapshot), `requireDurationRange` (1…86 400 s band; all-or-nothing range), and the `load_mode ↔ weight_convention` pair rule replacing the `exercise_type` coupling; covered by `RepositoryValidationTest` (JVM) + `Task7WorkoutTest.repositoryBoundaryEnforcesSnapshotKeyedSetRules`.
- [x] Snapshot regression tests. **DONE 2026-12-10:** `Task7WorkoutTest.exerciseConfigurationChangesNeverReinterpretHistoricalSessions` (a `BODYWEIGHT_PLUS_LOAD` → `BODYWEIGHT_ONLY` change never rejects historical weighted sets; a `PER_ITEM` → `COMBINED_TOTAL` change never re-buckets historical weights; a measurement-mode change never changes stored-channel validation), `addExerciseAndResumeFreezeTheSnapshotAtCreation`, `reorderPreservesSnapshotsInPlace`, and `DurationAnalyticsTest`/`Task7WorkoutTest.durationAnalyticsProjectionIsChannelSeparated` (charts/records keyed on stored values only).
- [x] A timed exercise logs per-set durations that differ across sets. **DONE 2026-12-10:** the Spanish-squat example verbatim (target 30–45 s; sets 38/42/35 s with warm-up + completion flags and optional weight) in `Task7WorkoutTest.timedExerciseLogsPerSetDurationsWithFlagsAndOptionalWeight`; UI logging + steppers in `Task7UiTest.durationExerciseLogsSecondsWithSteppersAndPersists`.
- [x] The repetition workflow is provably unchanged: all pre-existing Task 2–6 suites pass (baseline: 127/127 JVM; 169/169 instrumentation on EACH of API 24 + API 31). **DONE 2026-12-10:** every pre-existing suite passes unmodified in its assertions — a number of androidTest fixtures were mechanically updated for the new model/constructor parameters (fixture construction only, no assertion changes); totals now 148/148 JVM and 186/186 on each emulator.
- [x] Prefill/previous-session copies duration plan data only; completion/actuals never copied. **DONE 2026-12-10:** `Task7WorkoutTest.prefillCopiesDurationPlanDataAndNeverActuals` + `copyFromPreviousSessionFiltersSuggestionsThroughTheFreshSnapshot`; pure `PrefillSets` duration rules unit-tested.
- [x] History shows durations; editing a completed timed session preserves identity/timestamps/provenance. **DONE 2026-12-10:** duration display/formatting in the session detail (channel-honest, snapshots-keyed); the Task 5 `saveCompletedSession` frozen-identity boundary is unchanged and its suite passes.
- [x] Resume restores duration state through the existing recovery path. **DONE 2026-12-10 (scope note):** the Task 4 process-death recovery path is unchanged and its suite passes; duration data survives resume at the repository level (`addExerciseAndResumeFreezeTheSnapshotAtCreation`), the duration buffers participate in the finish/exit flush gate (`ExitValidationTest`, JVM), and committed durations persist through the debounced autosave (`Task7UiTest`). A dedicated UI-level `am force-stop`-with-typed-duration test was NOT added in Task 7 (the buffer/flush mechanics are Task 4/5 machinery, now duration-aware and unit-tested) — recorded as a limitation in the session report.
- [x] Progress renders the duration chart and longest-duration records; no channel mixing. **DONE 2026-12-10:** pure `DurationChartAggregator`/`DurationRecordsAnalyzer` (exact-pair buckets + explicit Unspecified, max-duration rule, deterministic tie representative, longest-duration records per bucket + per duration seconds), a separate `AnalyticsDao.getDurationChartRows` projection (never mixes weight or rep channels), a duration chart card + duration record cards with visibility toggles on the progression screen; no 1RM estimate is produced from durations (`DurationAnalyticsTest`, `ExerciseProgressTooltipTest`, `Task7WorkoutTest.durationAnalyticsProjectionIsChannelSeparated`).
- [x] Lint 0 errors; adb-driven production smoke on both emulators covering the flows above, 0 fatal exceptions. **DONE 2026-12-10:** lint 0 errors; smokes 11/11 checks on EACH emulator (fresh installs): catalog Plank (legacy `TIMED`) logs 38 s via typed entry + +5 s stepper → 43 s; DURATION sets show no reps field; finish/summary; duration progression section + longest-duration record; History detail shows 43 s; the custom-exercise editor offers the independent Load-handling and Measures pickers; 0 fatal exceptions.
- [ ] Release build remains a Task 9 gate.
- [x] Documentation updated in the same milestone (status, decision log, KI-9 → RESOLVED). **DONE 2026-12-10 (this docs commit).**

---

## 25. Task 8 — Backup, restore, security, and exports (renumbered from "Task 7")

> SUPERSEDED by BACKUP.md (simplified Task 8, 2026-12-10). Retained for history only; not authorized. See §25A for the authorized replacement scope.

**Status: `WAITING FOR USER APPROVAL` — design corrected and complete 2026-12-10 (documentation-only design-correction pass, baseline `f1a61c4`, design-correction FOLLOW-UP pass, baseline `c5d99ea`, design-correction FINAL pass, baseline `18830a5`, TECHNICAL CORRECTION pass, baseline `a1c7e1c`, and FINAL design-correction pass, baseline `5f22b56`); implementation NOT authorized.**

**Prerequisites:** Task 0 backup/security architecture approved (D2/D4, 2026-12-05); Tasks 2–7 complete (**Task 7 accepted 2026-12-10** — the data model is final at schema version 2); **owner approval of the `.fitlog` v2 payload policy (D-T7-5 — PROPOSED, decision-ready in §28) plus the three new planning items D-T8-1/D-T8-2/D-T8-3 (§28) before any implementation starts.** Rationale for the 7 → 8 sequence (D-T7-6): the backup must snapshot the final, stable data model; implementing `.fitlog` against the v1 model would force an immediate payload-schema rework.

### 25.1 Objective

Implement device-independent encrypted backups, reliable restore/merge, standard exports, and app-lock security — exactly the scope approved in D2/D4/D5 and specified in `ARCHITECTURE.md` §10–§15 (finalized by the 2026-12-10 planning pass). No architectural expansion; no new runtime dependencies beyond the two already-documented selections that were never added (`org.bouncycastle:bcprov-jdk15to18:1.87` for Argon2id; `androidx.biometric:biometric:1.4.0` for app lock — both re-verified 2026-12-10, ARCHITECTURE.md §2.2).

### 25.2 Exact scope (all details live in ARCHITECTURE.md; this section is the contract)

1. **`.fitlog` container + crypto (ARCHITECTURE.md §11.1/§11.6):** unchanged approved D4 design — magic `LFTLOG`, container `formatVersion = 0x01`, Argon2id (t=3, m=65536 KiB, p=1) → 32-byte key from the user passphrase + random 16-byte salt (UTF-8 exactly-as-typed input), AES-256-GCM (12-byte nonce, 16-byte tag, platform `javax.crypto`), 42-byte header as GCM AAD (**length corrected from the erroneous "40" in the approved doc — D-T8-3 ratification**), reader ceilings m ≤ 256 MiB / t ≤ 10 / p ≤ 4 validated before derivation. The backup key is derived exclusively from passphrase + salt — never from, or including, the device-bound Keystore database key.
2. **Payload schema v2 (§11.2.1–§11.2.4):** full field specification mirroring schema version 2 — including the Task 7 fields (duration columns, `measurementMode`/`loadMode` on exercises and routine exercises, per-set durations) and the three **frozen session-exercise configuration snapshots** (round-trip exactly; restore never re-derives them). Container version and payload schema version are distinct layers (§11.2.1 reader/writer matrix); `formatVersion` is a required top-level JSON property and **member order is not significant** (§11.2.1/§11.2.3). Pending D-T7-5: readers accept v1 + v2 with the **corrected per-`exerciseType` v1 upgrade (TIMED → DURATION with NULL durations — §11.2.2)** plus the **legacy-anomaly rules of §11.2.2.1** — the enumerated L1 shape is preserved verbatim with mandatory pre-import disclosure ONLY when ALL L1 provenance conditions hold (DURATION/`NO_EXTERNAL_LOAD`/`NONE` snapshot triple; referenced exercise `isCustom = false`, legacy `exerciseType = TIMED`, frozen built-in TIMED catalog UUID; valid all-or-nothing rep range — rep targets on any other DURATION exercise reject the file), and L2 is accepted with the explicit external-provenance limitation (no migration marker exists, so any structurally valid L2 record may be an unverifiable third-party record; disclosed as a legacy-compatible anomaly whose origin cannot be distinguished by the current schema, never as definitely-migrated data) — in **BOTH payload versions** (the v2 allowance is necessary: the writer serializes live migrated databases that already contain those shapes via the shipped `MIGRATION_1_2`); `actualReps` on DURATION-snapshot sets, any duration field in a v1 payload, and any other rule violation reject the file in BOTH versions); writers emit v2; unknown versions rejected.
3. **Backup creation flow (§11.3):** SAF `ACTION_CREATE_DOCUMENT` (`application/octet-stream`, `liftlog-backup-<timestamp>.fitlog`); passphrase entry + confirmation (floor per D-T8-1); **consistent SQLite read transaction with chunked keyset reads (peak heap O(chunk), never a materialized object graph)** — the single read transaction across all seven tables IS the consistency guarantee (NO mutex claim: the codebase's only mutex is `ActiveWorkoutViewModel.writeMutex`, a UI-ViewModel-scoped lock over workout-screen writes only — no repository/DAO write path shares it, ARCHITECTURE.md §11.3 step 1); the three DataStore preferences captured **separately** (documented as NOT transactionally atomic with the DB snapshot); staged serialization → streaming encrypt → single write → verify-by-re-read before reporting success; cancellation between phases; an **application-wide backup/restore operation mutex acquired BEFORE the stale-stage sweep at the start of every operation** (fixed stage filenames in private `cacheDir` are not concurrency-safe; process death can skip `finally`; concurrent requests fail fast with a typed "operation in progress" error) and a `cacheDir` free-space precheck; best-effort deletion of a partially written document.
4. **Import / validation / restore (§11.4):** strict pipeline (read the SAF source exactly ONCE into a private encrypted stage file with the byte-counted ceiling and incremental per-batch free-space checks → derive the EXACT `P = staged container length − 58` → enforce the P-based pre-staging floor `6.2 × P + 16 MiB + C` before the decrypted stage file and every later temp file → container/version → KDF ceilings → derive → decrypt+authenticate from the staged file with exact-count verification → parse+validate every record incl. duplicates/FK closure/ranges → summary → confirm) with the live database untouched until the final transaction. **Byte limit: the reader counts actual bytes while reading (SAF sizes are untrusted) against a 64 MiB PROVISIONAL ceiling** — reassessed down from 200 MB; the ceiling stays provisional until the measured API 24 heap test (§11.4 step 1 gate). **Parsing is multi-pass streaming over the authenticated stage file with the DISK-BACKED index files and decision log (§11.4.3): heap stays O(fixed buffers + one record + O(1) streaming state per parent group + counters); no parent group is ever materialized in heap (large session subtrees, set collections, and routine slot groups are streamed over the exact disk-backed index runs I1 `(typeTag, uuid)` / I2 `(typeTag, parentKey, orderOrdinal, uuid)` with a fixed-4 MiB-budget external sort); no full parsed object model, no unrestricted in-memory ID set, and no in-memory import plan — conflict lists, batch choices, and the complete import plan are disk-backed structures, batch choices fold into an immutable final decision log before apply, and the final decision log is applied in one Room transaction; the temp-storage requirement is `6.2 × P + B + 16 MiB` where `B` is the ACTUAL serialized local-state baseline size — NOT bounded by the payload — and it is explicitly the TEMPORARY STAGING-FILE storage requirement ONLY: it bounds the app-private temp files, NOT the SQLCipher/SQLite transaction-time storage (journal/WAL growth, database-page changes from inserts/deletes/replacement of large local groups) consumed by Pass D, for which NO bound is claimed and NO reservation is made (§11.4.3 "Transaction-time storage — separate failure path": a Pass D write/journal failure rolls the transaction back with the pre-existing live dataset unchanged — the all-or-nothing guarantee is the transaction rollback, not a storage reservation; required regression test §11.4.4 scenario 22); the earlier 3× estimate and the 8 × P + 16 MiB figure are both withdrawn as complete bounds, replaced by the dynamic free-space scheme: single-read encrypted staging with incremental per-batch checks (typed failures + full stage cleanup; the URI is never reopened — no provider is trusted with a second read), the P-based floor enforced AFTER staging and BEFORE the decrypted stage file (`P` derived exactly from the staged container length — the header has no plaintext-length field and SAF sizes are untrusted, so no P-based check can run before any stage file exists; the earlier "before creating any stage file" wording is withdrawn), per-batch `StatFs` rechecks during Pass C (typed "insufficient storage" failure with full stage-file cleanup — the live DB is never opened for writing before Pass D), and a known-`B` recheck (`1.8 × P + B + 16 MiB`) at confirmation covering the remaining staging-file working set only (§11.4.3).** **Full restore**: destructive confirmation, FK-safe delete/insert order, one transaction (SQLite journal rollback covers kill/interruption); the three portable preferences are applied AFTER the DB commit in ONE DataStore `edit { }` update — atomic WITHIN DataStore (all three change together or none do) but explicitly NOT atomic with the Room transaction — with honest partial-failure reporting (no cross-store atomicity is claimed — §11.4.1); the untrusted payload is validated for ≤1 unfinished session. **Merge (§11.4.2, graph-aware)**: grouped conflict resolution — routine→slots and session→session-exercises→sets; immutable snapshots preserved exactly; retained/replaced parents validated against the exact governing snapshot; whole-subtree skips; complete merged-graph revalidation before the single write transaction; non-double-counted inserted/identical/kept-existing/replaced/skipped reporting; single-active-workout invariant validated in BOTH the payload and the merged result; **stale-plan detection (§11.4.2/§11.4.3): Pass C computes the plan against ONE consistent local read-transaction snapshot and records an expected-local-state baseline (per-relevant-row FULL 32-byte SHA-256 digests + ordered per-group child lists + explicit expected-absent preconditions for every incoming key planned as an insert + global counters — row counts alone are insufficient because a concurrent insert+delete leaves counts unchanged); Pass D re-verifies the baseline and re-validates the merged graph inside the write transaction before the first mutation — any relevant local change aborts with zero writes and the typed "Your workout data changed while reviewing this import" message; no write lock is held across the confirmation dialog**; preferences keep-existing; nothing silently discarded. **Round-trip regression scenarios (§11.4.4) are mandatory** — see §25.5/§25.6.
5. **JSON + CSV exports (§12):** JSON = payload v2 unencrypted with mandatory warning (importability per D-T8-2 — recommended export-only); **seven** CSV files with the exact columns specified in §12 — including `liftlog_session_exercises.csv` (zero-set session exercises and `SessionExercise.notes`; the sets CSV cannot represent either) — with a documented coverage review: the seven files represent every Room record and field (preferences are a deliberate CSV omission, carried by the JSON export). UTF-8 BOM, RFC 4180, ISO-8601 ms timestamps, canonical kg, duration columns, frozen-snapshot columns, notes with full quoting. All via SAF; no temp files; no permissions.
6. **Android backup / data-extraction policy (§13):** manifest + rules XML already correct (verified 2026-12-10 against the official Auto Backup guide); Task 8 obligation is verification + documentation only — no manifest/XML change expected.
7. **App lock (§10/§10.1):** implement the D5-approved device-authentication-only lock per the §10.1 specification — `androidx.biometric:biometric:1.4.0`, `appLockEnabled` DataStore preference, cold-start + background-threshold gating, `FLAG_SECURE` while locked, credential fallback, availability re-checked per prompt, lock disabled (never blocking access) with no auth method, UI-gating only (never gates any key), `appLockEnabled` excluded from backups.
8. **Privacy / logging / import security (§15/§15.1):** no secrets or workout content in logs; no network (no INTERNET permission); no arbitrary file writes; typed non-technical errors; the §15.1 threat table's mitigations are acceptance-relevant.
9. **Dependencies:** add exactly two entries to `libs.versions.toml` (bcprov-jdk15to18 1.87, biometric 1.4.0 — both already selected in the approved architecture, re-verified 2026-12-10). Nothing else; no version bumps.

### 25.3 Exclusions

- Retro theme, release hardening (minify/signing), and final release QA (**Task 9**).
- No new features beyond the §25.2 scope (no backup reminders/scheduler, no stopwatch, no auto-backup, no direct phone-to-phone transfer, no JSON import, no cloud sync).
- No schema change (version 2 is final for this task); no changes to existing workout/library/history behavior.
- No D1–D5 or D4 crypto-parameter changes (the 42-byte header correction is a documentation arithmetic fix, not a parameter change — D-T8-3).

### 25.4 Risks

- **R4 (carried):** Bouncy Castle 1.87 on the minimum supported API — artifact-verified bytecode (major version 49) 2026-12-10; the API 24 emulator runtime smoke remains a Task 8 gate; **no silent KDF downgrade** under any circumstance.
- Large-backup memory on API 24 devices — mitigated by the corrected bounded pipelines (§11.3/§11.4): chunked reads, streaming decrypt, and the multi-pass disk-backed import plan (§11.4.3 — no unrestricted in-memory index or plan), with a byte-counted **64 MiB PROVISIONAL** import ceiling sized for the lowest supported device profile; realistic backups are < 25 MB; the ceiling and the bounded-heap claim are settled only by the measured Task 8 gate (peak-heap test on the API 24 emulator with a near-limit fixture).
- **Legacy anomaly classes L1/L2 — BOTH payload versions (§11.2.2.1, follow-up + FINAL pass):** the two anomaly classes cannot pass strict v2 validation AND already exist in live migrated v2 databases that the Task 8 writer serializes verbatim, so a strict-v2 reader would reject the app's own backups; the recommended Option A allows exactly the enumerated L1/L2 shapes in both v1-upgraded and v2 payloads (verbatim preservation + disclosure counts; identical to shipped migration behavior), so an imported OR restored database can contain rows the v2 edit boundary refuses — a KNOWN LIMITATION stated prominently under D-T7-5 for explicit owner acknowledgment (or an owner decision for Option B normalization / Option C provenance marker instead). **FINAL pass narrowing:** L1 is provenance-scoped (frozen built-in TIMED identity + DURATION/NO_EXTERNAL_LOAD/NONE snapshot triple + valid rep range required; rep targets on any other DURATION exercise reject), but the allowance remains STRUCTURAL — the residual indistinguishability for L1 is limited to records impersonating the frozen TIMED fingerprint, and **L2 cannot be narrowed at all: with no migration marker, any structurally valid L2 record is accepted, including an external/third-party record whose historical provenance cannot be verified** (the disclosure must never claim definitely-migrated origin).
- **Merge staleness (FINAL pass; extended by the technical-correction pass):** the app stays open while the user reviews an import — local data can change between Pass C and Pass D. Mitigated by optimistic concurrency (§11.4.2/§11.4.3: Pass C single-read-transaction snapshot + disk-recorded baseline of full-digest fingerprints, child lists, AND explicit expected-absent keys for planned inserts; Pass D in-transaction re-verification of ALL of it — including a current-DB absence query per expected-absent key, before the first mutation — plus merged-graph revalidation, abort-with-typed-message on any relevant change; row counts alone are insufficient because a concurrent insert+delete leaves counts unchanged); the cost is a possible "review again" restart after a long review window — by design, never a silent stale apply.
- App-lock UX on devices without biometric hardware — D5 disable-with-explanation rule; tested on both emulators (API 24 has no enrolled biometrics by default — credential path only).
- Merge complexity — mitigated by the graph-aware model (§11.4.2: grouped resolution, exact-snapshot validation, merged-graph revalidation, single transaction), the stale-plan precondition check (§11.4.2/§11.4.3), and the all-or-nothing abort mode.

### 25.5 Required backup tests (full matrix in §25.6)

Restore on a fresh independent app installation; restore on another device/emulator without the original Keystore keys (a second applicationId installation satisfies "independent"; the second emulator adds Keystore independence); wrong passphrase; corrupted/tampered file; truncated file; oversized file (byte-counted limit); invalid KDF parameters; unsupported container/payload versions; supported-older-version migration (**including the TIMED case — §11.2.2 — and the §11.2.2.1 anomaly classes: L1 preserved verbatim with disclosure ONLY under the frozen built-in TIMED provenance conditions (DURATION/`NO_EXTERNAL_LOAD`/`NONE` snapshot triple, `isCustom = false`, legacy `exerciseType = TIMED`, fixed catalog UUID, valid rep range) in BOTH payload versions; L2 preserved verbatim with the external-provenance limitation disclosed (never as definitely-migrated data); rep targets under a DURATION snapshot of any non-TIMED exercise — incl. custom DURATION — invalid/partial rep ranges, `actualReps` on a DURATION-snapshot set, and any duration field in a v1 payload rejected**); **the §11.4.4 round-trip regression scenarios (v1 payload with L1/L2 → import → v2 export → v2 re-import with all stored values unchanged; live migrated schema-v2 database → v2 export → restore; v2 payload with the exact allowed L1/L2 compatibility cases; v2 `actualReps`-under-DURATION rejection; v1 duration-field rejection; every other snapshot/numeric/ordering/duplicate-ID/enum/timestamp/FK violation rejected in both versions; disclosure counts exactly matching the preserved records)**; duplicate merge; same-ID conflicts; **graph-aware group conflicts (parent kept/replaced with dependent sets validated against the exact governing snapshot; subtree skips; merged-graph revalidation)**; **stale-plan detection (§11.4.2/§11.4.3): a conflicting session (modified OR deleted), a session exercise/set, a routine/routine exercise, or a governing exercise row modified after Pass C and before confirmation → the plan is rejected before any write with the typed "data changed while reviewing" message and live data is unchanged (transaction rollback verified); **expected-absent preconditions (§11.4.4 scenarios 19–21): an incoming key planned as an insert whose UUID is inserted locally after Pass C → Pass D aborts before any write (explicit per-key absence query — no reliance on insert-time uniqueness failures); the same scenario with a count-neutral unrelated deletion (table row count unchanged) is still detected; coverage verified for all seven entity types with no partial writes**; with no relevant local changes — including expected-absent IDs still absent — the confirmed plan applies successfully (control)**; single-active-workout violations in the payload and in the merged result; failed restore leaves existing data unchanged; interrupted-transaction recovery; **transaction-time storage/write failure (§11.4.4 scenario 22): a SIMULATED database write failure during Pass D after at least one mutation has been attempted — deterministic fault injection at the write boundary, explicitly a simulated write failure and NOT a real filesystem ENOSPC test (a real-ENOSPC test, if ever added, must be separate and clearly labeled) → the transaction rolls back, the live dataset is verified row-level identical before and after (no partial writes), a typed insufficient-storage error is shown, and stage files are cleaned up**; stale-stage-file sweep after a simulated process kill; **stage-file concurrency: a concurrent second backup/import request fails fast with the typed "operation in progress" error and never sweeps or overwrites the active operation's stage files (§11.3)**; full data-completeness check after restore; **restore-preference atomicity (§11.4.1): all three settings update successfully together; a DataStore update failure leaves ALL THREE prior values unchanged while the Room restore remains committed (partial-success message); re-running the restore safely re-applies the preference step; `appLockEnabled` is never imported or overwritten**; **bounded-heap large parent groups (§11.4.3/§11.4.4 scenario 18): a session exercise with a very large set count and a many-slot routine group process with heap not proportional to the group size**; JSON validity; CSV structure/spreadsheet opening (**all seven files incl. `liftlog_session_exercises.csv` with a zero-set session exercise and notes**).

### 25.6 Test matrix (plan of record for implementation)

**JVM unit tests** (no device needed): container byte-layout writer/reader vectors (header offsets, endianness, AAD = bytes 0..42); known-answer Argon2id vector (published RFC 9106 test vector through `Argon2BytesGenerator`); AES-GCM known-answer + wrong-key failure; fresh salt/nonce uniqueness; wrong-passphrase / tampered-header / tampered-ciphertext / truncated / oversized (byte-counted) / invalid-KDF-param / unsupported-container-version / unsupported-payload-version rejections; **the §11.2.2.1 compatibility matrix — payload v1→v2 upgrade for all five legacy `exerciseType` values incl. TIMED → DURATION with NULL durations; L1 (rep targets under a DURATION snapshot) accepted verbatim with correct disclosure counts IN BOTH PAYLOAD VERSIONS ONLY when ALL frozen built-in TIMED provenance conditions hold (DURATION/`NO_EXTERNAL_LOAD`/`NONE` snapshot triple; `isCustom = false` + legacy `exerciseType = TIMED` + fixed built-in TIMED catalog UUID; valid all-or-nothing rep range) — and REJECTED otherwise (rep targets on a custom or non-TIMED DURATION exercise; invalid/partial rep ranges; `actualReps` under DURATION); L2 (weight under a non-weight load snapshot) preserved verbatim with the external-provenance limitation explicit (any structurally valid L2 record is accepted — the disclosure never claims verifiable migrated origin) IN BOTH PAYLOAD VERSIONS (v2 round-trip analysis — the writer can legitimately emit them from a migrated live database); every other rule violation rejected IN BOTH VERSIONS (v2 is no longer "strict" beyond the enumerated allowance — a strict-v2 reader would reject the app's own backups)**; v2 round-trip of every Task 7 field and snapshot (exact equality); null/empty-field handling; enum validation; duplicate-ID detection; invalid relationships/malformed numerics; **graph-aware merge policy (identical / same-ID differing / new UUID / keep-existing parent validated against the RETAINED snapshot / use-incoming parent validated against the INCOMING snapshot / subtree skip / merged-graph revalidation / single-active-workout in payload and merged result / preferences)**; JSON schema output (**member-order independence: a fixture with shuffled top-level members parses identically**); CSV output for **all seven files** (BOM, RFC 4180 quoting with commas/quotes/newlines, duration + snapshot columns, `liftlog_session_exercises.csv` incl. zero-set session exercises and notes, null/empty rendering). **Independent-format check:** a committed `.fitlog` test fixture + a second, independently written parser in test code (e.g. hand-rolled header parse + `javax.crypto`/JCA-only decryption in the test source) that validates files produced by the production writer — the format is never tested only by its own writer/reader pair.

**Instrumentation tests** (API 24 + API 31 emulators): full restore on a fresh installation (record-for-record completeness incl. snapshots and durations); restore on a second applicationId installation with a different Keystore key; merge scenarios (no-conflict, identical, same-ID conflict, group/dependency conflict, abort); wrong passphrase / corruption / invalid record leave the original database unchanged (byte-level or row-level comparison); simulated interruption mid-transaction leaves the dataset unchanged; **transaction-time write-failure rollback (§11.4.4 scenario 22): a deterministic fault-injected database write failure inside the Pass D transaction after ≥ 1 attempted mutation → rollback verified, the live dataset is row-level identical before/after, a typed insufficient-storage error is shown, and this operation's stage files are cleaned up (SIMULATED write failure — a real-ENOSPC test would be a separate, clearly-labeled scenario; the staging-space checks never claimed to bound transaction-time storage)**; **stale-stage-file sweep removes orphans left by a killed run before the next operation, and a concurrent second backup/import request fails fast (typed in-progress error) without ever sweeping or overwriting the active operation's stage files (§11.3 operation mutex)**; repository invariants after restore (single in-progress session, ordering permutations); **memory gate: a near-64 MiB synthetic backup imports on the API 24 emulator with peak heap recorded (the documented gate for any future ceiling increase — the 64 MiB ceiling stays PROVISIONAL until this test runs), a normal multi-year-scale backup keeps writer/reader peak heap bounded (chunked reads / streaming parse, not dataset-proportional), a large parent group (e.g. 100 000 sets under one session exercise; a many-slot routine group) processes with heap NOT proportional to the group size (§11.4.3 streaming state machines), and the indexes, conflict list, choice log, and decision log never grow in heap (§11.4.3 disk-backed)**; **stale-plan detection: the §11.4.4 scenarios 11–16 and 19–21 (conflicting session modified OR deleted / child / routine / governing exercise changed after Pass C → zero writes + typed message + unchanged live data; expected-absent planned-insert UUID acquired locally after Pass C → abort before the first mutation via the explicit per-key absence query; count-neutral disguise (concurrent unrelated deletion keeps the row count) still detected; all seven entity types covered; no-change control applies; rollback verified — no partial writes when any precondition fails)**; **restore-preference atomicity: the five §11.4.4 scenario-17 checks (three settings update together; failure leaves all three prior values unchanged with the Room restore committed; re-run reapplies; `appLockEnabled` never touched)**; SAF create/open flows; backup/data-extraction rule verification; no sensitive logging (logcat assertions).

**Manual/emulator checks:** app lock with device credential (API 24/31 emulators have no enrolled fingerprint — the credential path is the verifiable one; biometric enrollment on the API 31 emulator via `adb`/settings exercises the biometric path); no-biometric-no-credential device behavior (lock option disabled with explanation); lifecycle transitions (cold start, background > threshold, FLAG_SECURE); production smokes on both emulators.

### 25.7 Acceptance criteria

- [ ] D-T7-5 (and D-T8-1/2/3 as applicable) approved by the owner BEFORE implementation starts — including explicit acknowledgment of the §11.2.2.1 legacy-anomaly limitation for BOTH payload versions **and of the L2 external-provenance limitation (no migration marker exists; any structurally valid L2 record may be an unverifiable third-party record)** (or an owner decision for Option B normalization / Option C provenance marker instead of the recommended dual-version Option A).
- [ ] Backup format documented and versioned; container and payload versions distinct; v1 upgrade mapping matches the shipped migration exactly; the §11.2.2.1 anomaly rules are implemented exactly as specified (verbatim L1 **only under the frozen built-in TIMED provenance conditions**, L2 with the explicit external-provenance limitation, disclosure in BOTH payload versions describing them as legacy-compatible anomalies whose origin cannot be verified; strict rejection of everything else in both — incl. rep targets on non-TIMED DURATION exercises and `actualReps` under DURATION).
- [ ] Portable backup uses no source-device Keystore key (proven by restore on a different installation/Keystore).
- [ ] Encryption/authentication verified through known-answer and tamper tests (incl. an independent parser check); the BC defense-in-depth property is set to `org.bouncycastle.argon2.max_memory_exp = 18` (256 MiB) and the D4 writer parameters/reader ceilings are unchanged.
- [ ] Restore works on an independent installation; failed/corrupt/interrupted restore preserves live data; writer/reader peak memory stays bounded per the corrected §11.3/§11.4/§11.4.3 design (disk-backed import plan — no in-memory plan, no unrestricted index, no materialized parent group; temp-storage requirement `6.2 × P + B + 16 MiB` — labeled explicitly as the TEMPORARY STAGING-FILE storage requirement, NOT a guarantee of database transaction storage — enforced by the dynamic free-space scheme: single-read encrypted staging (the URI is never reopened), the P-based floor `6.2 × P + 16 MiB + C` enforced after staging and before the decrypted stage file with `P = staged container length − 58` exact, per-batch Pass C rechecks with typed insufficient-storage failure + cleanup, and a known-`B` recheck gating Pass D over the staging-file working set only (§11.4.3); a simulated transaction-time write failure after ≥ 1 attempted mutation rolls Pass D back with the live dataset unchanged — §11.4.4 scenario 22; 64 MiB byte-counted PROVISIONAL ceiling measured on API 24 by the near-limit heap gate); full-restore preferences are applied after the DB commit in ONE DataStore update (all three change together or none do), with honest partial-failure reporting — atomic within DataStore, explicitly NOT atomic with the Room transaction (§11.4.1).
- [ ] **All §11.4.4 round-trip regression scenarios pass** (v1→import→v2-export→v2-re-import with values unchanged; live migrated v2 database round-trip; v2 allowed-compatibility cases; v2 `actualReps`-under-DURATION rejection; v1 duration-field rejection; every other violation rejected in both versions; disclosure counts exactly matching preserved records).
- [ ] **Stage-file concurrency (§11.3):** the application-wide backup/restore operation mutex is acquired before every stale-stage sweep; concurrent requests fail fast with the typed error; cancellation/failure/process-death cleanup is verified by the §25.6 tests.
- [ ] Merge behavior is graph-aware (§11.4.2: grouped resolution, exact-snapshot validation, merged-graph revalidation, subtree skips, single-active-workout validated in payload and merged result) and tested; no silent discard/overwrite; reporting counts dependents once.
- [ ] **Stale-plan detection (§11.4.2/§11.4.3) implemented and tested: Pass C computes against one consistent local read-transaction snapshot and records the baseline (full 32-byte SHA-256 row digests, per-group child-lists, explicit expected-absent keys for every planned insert, global counters); Pass D re-verifies ALL of it — including a current-DB absence query per expected-absent key — and re-validates the merged graph inside the write transaction before the first mutation; any relevant local change (including an expected-absent ID that has since appeared, even count-neutrally) aborts with zero writes and the typed "data changed while reviewing" message (§11.4.4 scenarios 11–16, 19–21).**
- [ ] JSON and **seven** CSV exports work (incl. `liftlog_session_exercises.csv` covering zero-set session exercises and notes); JSON warning shown; every CSV opens in spreadsheet software with duration and snapshot columns.
- [ ] Android backup/data-extraction behavior verified against official docs and documented (no manifest change expected).
- [ ] App lock behaves per D5 on both emulators (credential path; biometric path where enrollable); disabled-with-explanation when no auth method exists; never gates keys.
- [ ] No secrets or sensitive workout content in logs; no network behavior; no broad storage permissions.
- [ ] All §25.6 tests pass on API 24 + API 31; lint clean; `assembleDebug` OK.
- [ ] Documentation updated in the same milestone; Git checkpoint committed after verification.
- [ ] Release build remains a Task 9 gate.

---

## 25A. Task 8 (Revised) — Simple JSON backup and restore (authorized 2026-12-10)

The earlier §25 design is SUPERSEDED (banner above). **BACKUP.md at the repository root is
the source of truth** for the format, validation rules, export/restore sequences, failure
behavior, and the manual verification checklist.

**Scope:** export the full database (all seven tables) plus the portable preferences
(`weight_unit`, `appearance`, `visual_style`) to a user-chosen, plain UNENCRYPTED JSON file;
restore from such a file by REPLACING all local data in one transaction. A 32 MiB ceiling
counted from actual bytes read bounds the input file. Restore validates structure only and
accepts legacy MIGRATION_1_2 anomaly rows verbatim. New Settings "Backup and restore"
section with export/restore buttons and a last-backup indicator.

**Owner decisions (already made — do not reopen):**
1. Backup file = plain, unencrypted JSON; the UI says so. No passphrase, no new crypto dependency.
2. Restore = replace ALL local data in one transaction. No merge mode.
3. Byte ceiling = 32 MiB, counted from actual bytes read; never trust the stream's reported size.
4. Restore validates STRUCTURE only; legacy L1/L2 anomaly row shapes are accepted verbatim (D-T7-5 resolved).
5. D-T8-1 and D-T8-3 are NOT APPLICABLE; D-T8-2 is resolved: the JSON backup IS importable.
6. Deferred, not in this task: CSV export, app lock, backup encryption, merge restore, scheduled/automatic backups, cloud sync.
7. No new dependencies (kotlinx.serialization-json, Room, DataStore, AndroidX Activity Result API only).

**Acceptance criteria:** `git diff 5f22b56 -- app/schemas` empty; Room schema version stays 2;
no @Entity changed; export verified by re-read (SHA-256 + row counts) before recording the
last-backup timestamp; restore is all-or-nothing inside one Room transaction with settings
applied after commit; every failure shows a readable message; all gates (unit tests, lint,
assembleDebug, instrumentation where a device is attached) pass.

**Test list:** JVM — BackupCodecTest, BackupValidatorTest, BoundedInputTest. Instrumentation —
BackupRoundTripTest, BackupSchemaCoverageTest, RestoreAtomicityTest (simulated write failure),
RestoreRejectsActiveWorkoutTest, ExportVerificationTest, SettingsBackupUiTest.

---

## 26. Task 9 — Final refinement and quality assurance (renumbered from "Task 8")

**Prerequisites:** Tasks 1–8 complete or any outstanding limitations explicitly approved by the user.

### Objective

Polish the complete application, implement Retro appearance, verify compatibility/security, and prepare a release candidate.

### Requirements

- Implement Retro Gym Logbook using the same component/layout structure and theme tokens.
- Verify Modern/Retro and System/Light/Dark combinations.
- Add rest timer if it remains in scope and does not destabilize core behavior.
- Consider optional reminders and other low-priority enhancements only after all critical criteria are satisfied.
- Review UX, typography, spacing, touch targets, screen-reader support, font scaling, chart readability, and empty/error states.
- Review performance with a large synthetic history.
- Verify API 23 compatibility and Android 12 behavior where environments are available.
- Verify database migration and backup/restore from clean installs.
- Review manifest permissions, exported components, backup rules, network security, logging, and release configuration.
- Remove misleading placeholder/demo data from production paths; keep an explicit demo-data mechanism if implemented.
- Produce a release APK and document exact build/install commands.

### Acceptance criteria

- [ ] Modern theme polished in light/dark/system modes.
- [ ] Retro theme implemented with same functionality and screen layouts.
- [ ] All core workout and analytics workflows pass regression testing.
- [ ] API 23 compatibility tested or explicitly marked NOT RUN with reason.
- [ ] Android 12 tested.
- [ ] Backup/restore regression tests pass.
- [ ] No known critical data-integrity/security issues remain.
- [ ] Release build succeeds.
- [ ] README and technical documentation are complete.
- [ ] Known issues and limitations are listed.
- [ ] Final Git checkpoint committed after verification.

### Final deliverables

- Installable release APK (or documented build artifact location).
- README with setup/build/run instructions.
- `ARCHITECTURE.md` reflecting the final approved and implemented architecture, with its change history.
- Database schema and migration notes.
- Portable backup format specification.
- Security/key-management documentation.
- Test report with actual results.
- Known-issues list.
- Final completion/status report.

---

# PART D — PROJECT RECORDS

## 27. Architecture and product decision log

Record decisions that affect architecture, stored data, security, portability, or user-visible behavior. Include date, decision, rationale, alternatives considered, and whether user approval was required/received.

| Date | Decision | Rationale / alternatives | Approval |
|---|---|---|---|
| 2026-12-04 | Minimum Android API 23; Android 12 is a required real-world target | Support older Android while retaining a modern Compose implementation; dependency compatibility must be verified | User requested |
| 2026-12-04 | Modern Utility is default visual style; Retro Gym Logbook is optional | One component/layout system with two token sets avoids maintaining two apps | User requested |
| 2026-12-04 | Local-first; portable passphrase-encrypted backup | Avoid account/cloud dependency and device-bound migration problem | User requested |
| 2026-12-04 | One milestone at a time, with verified Git checkpoints | Reduce large untested changes and make rollback/review practical | User requested |
| 2026-12-05 | Toolchain: AGP 9.5.3, Gradle wrapper 9.6.0, JDK 17, Kotlin 2.5.0, compileSdk/targetSdk 37 (fallback 36), minSdk 24 (per D1 approved 2026-12-05; originally recorded as 23), Compose BOM 2026.12.00 | Versions verified against Google/Maven Central metadata and AGP 9.5 official release notes; KSP pairing for Kotlin 2.5.0 unresolved (risk R1) | Approved 2026-12-05 (D2) |
| 2026-12-05 | SQLCipher via `net.zetetic:sqlcipher-android` 4.21.0 (official successor), Room `SupportOpenHelperFactory` integration | Legacy `android-database-sqlcipher` is officially deprecated and lacks 16KB-page support; new library documents minSdk 23 | Approved 2026-12-05 (D2) |
| 2026-12-05 | DB key: 32-byte random key wrapped by Android Keystore AES-256-GCM key; `RecoveryRequired` state on key loss; never silently create a new DB over an existing file | Plan §12.1 recovery story; portable `.fitlog` is the user-controlled recovery path | Approved 2026-12-05 (D2) |
| 2026-12-05 | `.fitlog` v1: fixed-offset header (magic "LFTLOG", versioned KDF/cipher ids, salt, Argon2id params 64 MiB/t=3/p=1, nonce) as GCM AAD + AES-256-GCM-encrypted JSON payload (schema `liftlog-backup-v1`) | Passphrase-only, device-independent, cross-platform implementable from the spec alone; Phaser rejected (not on Maven Central) in favor of Bouncy Castle 1.87 Argon2id | Approved 2026-12-05 — D2 (architecture) + D4 (KDF parameters explicitly confirmed) |
| 2026-12-05 | Charts: Vico `com.patrykandpatrick.vico:compose-m3` 3.4.0 | Compose-native, multi-series + markers supported; minSdk NOT yet verified (risk R5) | Approved 2026-12-05 (D2) |
| 2026-12-05 | Single `:app` module with package-level boundaries; manual DI (`AppContainer`); no Hilt/Koin/WorkManager | Plan: small maintainable dependency set, pragmatic boundaries, avoid overengineering | Approved 2026-12-05 (D2) |
| 2026-12-05 | Historical display: exercises are never deleted (archive-only, RESTRICT FKs); exercise renames propagate via live join; routines fully decoupled from sessions (`routine_id` provenance-only + `routine_name_snapshot`; set target ranges copied at creation) | Satisfies plan §6.3/§10 historical-independence rules; frozen-name snapshot deferred as a migration option | Approved 2026-12-05 (D2) |
| 2026-12-05 | `android:allowBackup="false"` + fully-excluding backup/data-extraction rules; `.fitlog` is the only supported cross-device migration path | Prevents copying a device-bound encrypted DB that cannot be decrypted elsewhere (plan §12.3); OEM image-level clone tools documented as a limitation | Approved 2026-12-05 (D2) |
| 2026-12-05 | Review audit (2026-12-05 02:51–04:30 UTC = 2026-12-04 18:51–20:30 US Pacific): two candidate dependency stacks documented instead of silently resolving the minSdk conflict — Stack A (minSdk 24, all-latest) vs Stack B (minSdk 23, pinned: Compose BOM 2026.09.00, Navigation 2.9.8, DataStore 1.2.1, Vico compose-android 3.2.3, Biometric 1.1.0); escalated as user decision D1 | AAR-manifest verification showed Compose UI 1.13.1, Navigation 2.10.2, DataStore 1.3.0, Biometric 1.4.0, Vico 3.4.0 all declare minSdk 24; plan §4.1 reserves minimum-SDK changes to the user | **RESOLVED 2026-12-05 — D1 approved: Option A (minSdk 24, Stack A)** |
| 2026-12-05 | Toolchain correction: AGP 9.5.3 built-in Kotlin (no `kotlin-android` plugin); KGP **2.5.0** aligned via compose/serialization plugin declarations (official AGP 9 mechanism); KSP **2.3.15** (version-independent since KSP 2.3.0) | No Kotlin-2.5-paired KSP exists on Maven Central; AGP-default KGP 2.2.10 cannot read Vico 3.2.3+ metadata (Kotlin 2.3-generation); combination build-verification is Task 1's first action (fallback ladder in ARCHITECTURE.md R1) | Engineering decision (documented; untested — no JDK/SDK on host) |
| 2026-12-05 | Charts: Vico **`compose-android`** core artifact (not `compose-m3`), themed via LiftLog tokens; version follows D1 (3.4.0 Stack A / 3.2.3 Stack B) | `compose-m3` pulls JetBrains CMP Material3 alongside AndroidX Material3 (parallel theming stacks); minSdk verified per version from AARs | Engineering decision (documented) |
| 2026-12-05 | Biometric policy: Stack A → `androidx.biometric:1.4.0`; Stack B → `1.1.0` (minSdk 14, AAR-verified) with platform-API fallback; no app-specific PIN; app lock is UI-level gating only with device-credential fallback and anti-lock-out rules | 1.4.0 AAR declares minSdk 24; plan §12.2 requires safe fallbacks on API 23 → current | Approved 2026-12-05 (D5) |
| 2026-12-05 | `.fitlog` reader-side KDF ceilings (reject m > 256 MiB, t > 10, p > 4), passphrase = UTF-8 exactly-as-typed (documented for cross-platform determinism), BC DoS properties configured, crypto artifact switched to `bcprov-jdk15to18:1.87` | Hostile-backup DoS protection on oldest devices; key-derivation reproducibility; safer bytecode target for API 23 | Approved 2026-12-05 (D4) |
| 2026-12-05 | **Task 0 approval + decisions D1–D5** per `LIFTLOG_APPROVAL_AND_TASK1_PROMPT.md`: **D1 = Option A, minSdk 24** (Stack A selected; Stack B rejected; API 23 not targeted; Android 12 must work); **D2 = architecture APPROVED** (the corrected, review-audited `ARCHITECTURE.md`, not earlier drafts); **D3 = applicationId `com.liftlog.app`**; **D4 = Argon2id t=3 / m=64 MiB / p=1 with reader ceilings (m ≤ 256 MiB, t ≤ 10, p ≤ 4) approved as documented** — no changes to cryptographic parameters or format semantics without documented compatibility impact and fresh approval; **D5 = device-authentication-only app lock** — supported biometrics and/or device credential, no separate LiftLog PIN, availability re-checked, lock disabled (never blocking app access) if neither is available, database encryption independent of app lock. **Task 1 authorized only**; approval does not pre-empt build verification of the dependency combination | All prior "Pending" rows in this log are approved as of this date. MinSdk references updated consistently to API 24 across this plan (header, §4.1, Tasks 1–2, §28, §31) and `ARCHITECTURE.md` (§0, §1, §2.1–§2.4, §3, §4.2, §10, §16, §17–§19) | **Product owner approval (authoritative)** |
| 2026-12-05 | **Task 2 — R1 resolved by build verification**: KSP 2.3.15 (version-independent) × KGP 2.5.0 (AGP 9 built-in-Kotlin alignment) × AGP 9.5.3 × Room 2.8.5 compiles and generates all DAO implementations + schema export in the real build; no fallback-ladder step needed | Task 2 first action per `LIFTLOG_TASK2_PROMPT.md` / `ARCHITECTURE.md` R1; verified via `assembleDebug` + KSP output inspection (`app/build/generated/ksp/.../*Dao_Impl.kt`, `LiftLogDatabase_Impl.kt`) + `app/schemas/.../1.json` export | Engineering decision (build-verified) |
| 2026-12-05 | **Task 2 — §5.3 CHECK constraints enforced at the repository validation layer, not in SQLite DDL**: Room 2.8.5's annotation DSL has no CHECK-constraint support (verified against the `@Entity`/`@ColumnInfo` source surface and release notes), and the architecture qualified the item "where cheap". Invariants (weight ≥ 0 / reps ≥ 0 / full-or-no target range with min ≤ max / rir 0..10 / ordering ≥ 1 / completed_at ≥ started_at) are enforced by `data/repo/Validation.kt` — pure, JVM-tested (13 tests) — at the only sanctioned write path (`ARCHITECTURE.md` §3 boundary rules). DB-level CHECKs remain possible later via a non-destructive table-recreation migration if ever desired; no silent design choice — flagged as KI-7 for user awareness | Preserves the §5.3 data-integrity intent within Room's real capabilities; rejected alternatives: onCreate trigger hacks (invisible to schema export, fragile across migrations) and stopping the task over a tooling limitation the architecture itself conditioned on cost | Engineering decision (documented; user may redirect) |
| 2026-12-05 | **Task 2 — test stack adopted as actually needed**: kotlinx-coroutines-test 1.11.0 + androidx.test runner/core 1.7.0 / ext-junit 1.3.0 (all AAR-minSdk-21 verified); Turbine and MockK from the §2.2 candidate list were NOT added — repositories are suspend-only (no Flows yet) and test fakes/assertions need no mocking library. "Resolved in Task 2" in `ARCHITECTURE.md` §2.2 meant "resolves when first needed", not "must all be added" | Small-dependency-set principle (plan §4.2); unused dependencies would be added-for-fashion | Engineering decision |
| 2026-12-05 | **Task 2 — wrapped-key file byte layout fixed as `[version byte=1][12-byte GCM IV][ciphertext‖16-byte tag]`** in `files/db_key.enc` (atomic temp+rename writes; strict parse — malformed/unknown-version files are treated as "no usable wrapped key"). `ARCHITECTURE.md` §9.1 specifies the components, not their order; this is the definitive order, documented in `WrappedDbKeyStore` | Must be fixed before any key file exists on a device; version byte future-proofs format evolution | Engineering decision |
| 2026-12-05 | **Task 2 — v1 ships schema-only; predefined-exercise seeding deferred to Task 3** per `ARCHITECTURE.md` §5.4/§5.5 ("final list frozen in Task 3"). When Task 3 freezes the list, seeding follows the recorded §5.4 decision (explicit INSERTs with fixed seed UUIDs inside the v1 migration — safe pre-release since no shipped version exists — or, if the product owner prefers, a v2 migration; to be confirmed at Task 3 start) | `LIFTLOG_TASK2_PROMPT.md` explicitly places exercise-catalog population out of Task 2 scope beyond schema/test fixtures | Engineering decision (Task 3 follow-up noted) |
| 2026-12-06 | **Task 3 — catalog frozen and seeding implemented WITHOUT a schema-version bump** (resolves the Task 2 row's "confirm at Task 3 start"): schema stays at **version 1**; the frozen catalog (53 exercises, all ten §6.1 categories, every named §6.1 example) lives in `data/db/SeedExercises.kt` with **fixed UUID literals** and a frozen `CATALOG_FROZEN_AT` timestamp (2026-12-05T00:00:00Z). Seeding = idempotent `INSERT OR IGNORE` (`ExerciseDao.insertIfAbsent`) via `ExerciseRepository.ensureCatalogSeeded()`, called when a feature first needs the catalog. This **supersedes the §5.4 "seed inside Migration v1" option** — a 1→1 migration cannot exist and the Task 3 authorization requires v1 + handling of already-created version-1 development databases (Task 2's DB never sees `onCreate` again). Re-seeding only fills MISSING rows: user renames, archived built-ins, and custom exercises are never overwritten; future catalog additions get NEW fixed UUIDs (existing rows untouched); catalog renames are user-level library edits, never applied by re-seeding. Verified by `ExerciseCatalogSeedingTest` (4 instrumentation tests incl. the already-created-DB scenario) + `SeedCatalogTest` (7 JVM tests) | `LIFTLOG_TASK3_PROMPT.md` mandates schema version 1, no version bump for seeding, and an idempotent path that also handles existing empty v1 dev databases; alternatives rejected: v2 migration (violates the v1 mandate for seeding alone), onCreate-only seeding (misses existing databases), upsert-replace seeding (would clobber user edits/archives) | Engineering decision (documented; user may redirect) |
| 2026-12-06 | **Task 3 — built-in vs custom management rules + TIMED boundary**: built-in exercises are **rename + archive only** in the UI (category/type/weight-convention are catalog-owned, shown read-only with the §5.5 rationale); custom exercises are fully editable (name, category, equipment, type, convention, optional exercise-level target range, archive). Exercises are never deleted — archive-only preserves historical references. **TIMED** exists in the v1 schema and is used for seeded duration-based rows (Plank, Side Plank, cardio machines — catalog data only), but is deliberately NOT offered as a selectable type for custom exercises: timed-exercise *support* is a later enhancement (plan §6.2 item 4), so no feature scope was expanded for it in Task 3 | `ARCHITECTURE.md` §5.5 ("editable-name allowed") + plan §6.2 type list (weighted / bodyweight-with-load / reps-only now; timed later); keeping built-in definitions frozen avoids user-vs-catalog drift on shared fixed identities | Engineering decision (documented; user may redirect) |
| 2026-12-06 | **Task 3 — weight-convention consistency invariant added to the repository validation boundary**: `Validation.requireExercise` now enforces WEIGHTED/BODYWEIGHT_PLUS_LOAD → PER_ITEM or COMBINED_TOTAL, and BODYWEIGHT_ONLY/REP_ONLY/TIMED → NONE (plan §6.2 "do not mix conventions"). All pre-existing Task 2 fixtures already complied (verified by grep + full-suite re-run), so no fixture changes were needed; 3 new JVM tests added (RepositoryValidationTest 13 → 16). The exercise editor derives its convention options from the selected type, making an inconsistent combination unreachable through the UI | Extends the Task 2 decision (invariants at the repository boundary — KI-7) rather than adding SQLite CHECKs; the dumbbell convention must stay explicit for analytics (§8.1 exact-pair buckets) | Engineering decision |
| 2026-12-06 | **Task 3 — Compose UI-test infrastructure + test-isolation seam**: `androidx.compose.ui:ui-test-junit4` added (BOM-managed → ui-test 1.13.1, same release train as compose-ui; test-only, never in the app APK). AGP 9's androidTest configuration does not inherit the implementation-level BOM constraint, so `androidTestImplementation(platform(libs.compose.bom))` is re-declared (empty-version resolution failure caught during the task). UI-test isolation: `AppContainer` gained test-only optional `databaseName`/`keyProviderOverride` parameters and `LiftLogApp.replaceContainerForTesting` (`internal` — androidTest friend compilation only); each UI test class swaps in a `TestDatabaseHarness`-backed container in `@BeforeClass` (before the activity-launching rule), so UI tests never open the production database. `ui-test-manifest` deliberately NOT added (only the exported launcher activity exists; no Android 12 launch issue observed) — revisit only if a future test surface needs an extra exported activity. `createAndroidComposeRule` v1 kept (v2 is the documented successor; v1 works and its UnconfinedTestDispatcher semantics suit these tests) | Plan §16 testing strategy ("Compose UI test" for core flows); `LIFTLOG_TASK3_PROMPT.md` requires isolated databases and no reliance on developer app data; Turbine/MockK remain unnecessary (Task 2 decision upheld) | Engineering decision |
| 2026-12-06 | **Task 3 — routine editor persistence primitives are transactional**: `RoutineRepository` gained `createRoutineWithExercises`, `saveRoutineWithExercises` (routine metadata + full slot replacement atomically), and `duplicateRoutine` (new routine + slot UUIDs, copied order/defaults, one transaction); reordering reuses the transactional `replaceRoutineExercises`. Multi-row failures roll back completely (proven by `RoutineTask3Test.createWithUnknownExerciseRollsBackEntirely` — an invalid exercise FK leaves no partial routine) | Plan §13 / `ARCHITECTURE.md` §3: multi-record operations stay transactional; the editor's save must not be able to half-apply | Engineering decision |
| 2026-12-06 | **Task 4 — LiftLog keeps exactly one in-progress workout session**: starting a routine, empty, or previous-session workout while one is unfinished is refused with an explicit dialog offering "resume it" (or finishing it first). No second active session is ever created silently, and the existing session is never deleted, completed-on-the-user's-behalf, or abandoned | Plan §7.2 asks for a prompt rather than silence; the least destructive option that keeps the resume affordance unambiguous — with two active sessions, "resume the unfinished one" would have to guess which one, orphaning data. Rejected alternatives: silently starting a second session (ambiguous recovery), auto-finishing or deleting the old one (data loss without consent) | Engineering decision (documented; user may redirect) |
| 2026-12-06 | **Task 4 — previous-session start and prefill copy plan, never results**: "start from a previous session" copies exercise order, set structure, weight, target range, and the warm-up flag as editable suggestions; actual reps, RIR, and every completion flag stay empty. The opt-in prefill fills only fields the user has not entered, appends extra previous sets as independent new rows, and never copies completion | Plan §7.3: "never copy a completed-state flag into a new workout" and "do not silently represent them as today's completed reps"; a carried-forward rep count would assert today's performance before anything is logged. Weight/target/warm-up are stable plan data, which is exactly what a repeat session needs | Engineering decision (documented; user may redirect) |
| 2026-12-06 | **Task 4 — autosave with the database as the only source of truth, and serialized writes**: every meaningful mutation is persisted immediately through the repository (no per-set Save button); typed numeric/text entry is debounced 450 ms and also committed on the IME action; a value that cannot be parsed is never written, so the last valid stored value survives a malformed or half-typed input. All writes take one mutex because each field edit is a read-modify-write of a single set row | Plan §7.3 ("persist every meaningful mutation immediately", "UI debounces input", "never persist malformed numbers or replace a last valid value with a parse failure"). The mutex was not speculative: the UI tests caught a real lost update where applying a target range and RIR together resurrected the earlier row's target. Recovery stays database-driven, so no SavedStateHandle, service, or worker is involved | Engineering decision |
| 2026-12-06 | **Task 4 — timed exercises are selectable but not value-loggable**: a TIMED session exercise shows no weight/reps input and an explicit note that timed logging is a later enhancement; the set can still be marked complete | Plan §6.2 defers timed support and the schema has no duration column; storing seconds in `actual_reps` would silently misrepresent the record and poison Task 6 analytics. Recorded as KI-9 rather than inventing a mapping | Engineering decision (documented; user may redirect) |
| 2026-12-06 | **Task 4 — workout entry points live on the Train tab; the Home tab is left as a badged placeholder**: Train gained start-from-routine, start-empty, start-from-previous, and resume; Home's placeholder button text now points at the Train tab instead of claiming Task 4 is pending | Plan §5.2 defines Train as the workout-launch surface, and the badged Home overview (last workout, bodyweight, records, weekly summary) is Home/analytics work for Tasks 5–6/8. Wiring a second real start path into a demo screen would duplicate the flow without adding the surrounding real data | Engineering decision (documented; user may redirect) |
| 2026-12-06 | **Task 4 — the workout screen seeds the built-in catalog on load**: `ActiveWorkoutViewModel.load()` calls `ensureCatalogSeeded()` so the add-exercise picker is never empty on a fresh install that never opened the exercise library. Idempotent `INSERT OR IGNORE`; schema stays version 1 | Found by the production smoke on a cleared install (the picker showed "No matches" for every query). Consistent with the Task 3 seeding lifecycle ("a feature first needs the catalog") and ARCHITECTURE.md §5.4/§5.5 — no migration, no version bump, no overwrite of user edits | Engineering decision |
| 2026-12-06 | **Task 4 corrective review — Finding A: reordering is lossless by updating retained rows in place.** `replaceSessionExercises` no longer deletes/reinserts rows: submitted non-blank ids must belong to the target session (retained rows keep their exercise — a reorder never reassigns), blank-id rows are explicit adds of a known exercise, duplicate ids and bad orderings are rejected before any write; retained rows are upserted (Room 2.8.5's upsert = INSERT then plain UPDATE on PK conflict — verified in the generated `SessionDao_Impl`, never a DELETE, so the `set_entries` CASCADE never fires), only omitted rows are deleted, all in one transaction. Schema unchanged | The old delete-then-reinsert destroyed the sets of retained exercises on every reorder (ON DELETE CASCADE), contradicting the method's own contract. Alternatives rejected: deferring deletes (still destructive for removed exercises' sets is intended, but retained rows must never transit a delete), temporary order values (no unique index on `(session_id, exercise_order)` exists, so direct in-place order updates cannot collide) | Engineering decision (documented; user may redirect) |
| 2026-12-06 | **Task 4 corrective review — Finding B: finish flushes every buffer before completing, and refuses completion while a buffer holds uncommittable text.** `finish()` (1) validates all current text buffers with the commit path's own parse rules — invalid text blocks completion with inline per-field errors + an actionable message and stays on screen until corrected or cleared (clearing commits null — the explicit discard path), never silently dropped; (2) cancels the pending debounced jobs and synchronously writes every buffer (session/exercise notes, weight, reps, target range, RIR — only rows whose value actually changes) under the write mutex, with failures propagating; (3) only then sets `completed_at` and shows the summary. The mutex is never held while waiting on jobs that need it, and no job can fire after completion | The old finish could complete while debounced commits were still pending; leaving the screen before they fired (ViewModel cleared) lost the last edits, and the summary could claim a saved state that was not yet durable. Invalid buffers were silently discarded at finish time. Alternatives rejected: waiting on pending jobs while holding the mutex (deadlock — the jobs need the same mutex); persisting invalid values (violates "unparsable values never overwrite the last valid stored value") | Engineering decision (documented; user may redirect) |
| 2026-12-06 | **Task 4 corrective review — Finding C: the one-active-workout policy is enforced at the repository transaction boundary.** All three start paths check `getInProgressSession` and insert inside one serialized `database.withTransaction` block (Room serializes transactions, so check-and-insert is atomic); the loser of a race receives the typed `ActiveSessionConflictException` carrying the existing session. `TrainViewModel` adds a synchronous `isStarting` in-flight guard (double-tap protection only) and routes the conflict into the existing resume/finish-first dialog; start actions are disabled while a start is in flight. No schema change | The check previously lived only in the ViewModel as a check-then-act across two operations; two rapid/concurrent starts could both succeed, leaving two unfinished sessions and breaking the resume "at most one" assumption. Alternatives rejected: a DB-level unique partial index (Room cannot express partial indexes; would need raw DDL + migration), UI-only disabling (not an enforcement boundary) | Engineering decision (documented; user may redirect) |
| 2026-12-06 | **Task 4 corrective review — two latent autosave defects confirmed and fixed by the new regression tests.** (1) **Note buffers now survive reloads**: `load()` preserved only set-field buffers; every persisted set field triggers a reload that reset unsaved exercise/session notes to the stored value, and the note's own debounced commit then persisted the reset (found by the corrective finish test on API 31). Exercise notes (keyed by row id) and session notes (same session only) are preserved exactly like set buffers. (2) **In-place refreshes no longer flash the loading state**: every mutation/autosave reload unconditionally set `isLoading = true`, replacing the whole list with `LoadingState` — a visible flash and scroll-position reset after each debounced commit, and a node-less window in which UI-test clicks could fail (two pre-existing UI tests became flaky under full-suite load because of it). Only the first load of a session shows the loading state | Both were confirmed by evidence (the API 31 failure trace and the flaky-click diagnosis), not speculation; (1) violates the plan §7.3 "persist every meaningful mutation" intent by destroying the mutation before it could persist, and (2) degraded the core logging UX on every autosave. No user-facing behavior change beyond the fixes themselves | Engineering decision (documented; user may redirect) |
| 2026-12-07 | **Task 5 — history is a summary-projection list, and completed sessions are edited/deleted through identity-freezing boundaries**: `observeCompletedSessionSummaries` projects the session columns plus exercise / completed-set / total-set counts as correlated SQL subqueries (newest `completed_at` first, `session_id ASC` tie-break), so the History list never loads full session trees and self-updates after finish/edit/delete. Editing goes through `SessionRepository.saveCompletedSession`, where the stored row supplies `session_id`, `started_at`, `completed_at`, `routine_id`, `routine_name_snapshot`, and `created_at` — an edit can never reopen the session, move timestamps, or re-point provenance, and the method refuses unfinished/missing sessions. The edit route maps to the History tab (never Train) with an explicit Done; deletion is behind a confirmation naming the workout and removes only the session and its owned rows (the established FK/CASCADE contract), with a missing session a safe no-op | Plan §9.1/§23 wants History + detail + edit/delete; the frozen-identity boundary guarantees editing a past session cannot corrupt its record or its routine provenance (the §6.3/§10 historical-independence rule), and mapping the edit to the History tab keeps a corrected session from masquerading as an active workout | Engineering decision (documented; user may redirect) |
| 2026-12-07 | **Task 5 — bodyweight analytics are timestamp-ordered, never insertion-ordered**: latest/previous come from a two-row query by `measured_at` (with a `measurement_id ASC` tie-break) mirrored exactly by the pure `BodyweightAnalytics`; fewer than two measurements yield "first measurement" (the difference is unavailable, never a fake zero); irregular timestamps stay at millisecond precision. `Validation.requireBodyweight` requires a positive finite weight and a positive `measured_at` | Plan §8.3 wants the latest weight plus the difference from the previous measurement; ordering by `measured_at` (not insertion) keeps the summary correct even when measurements are entered out of order, and the pure JVM-tested mirror keeps the UI and the query in lockstep | Engineering decision (documented; user may redirect) |
| 2026-12-07 | **Task 5 — local↔UTC conversion uses `java.util.Calendar`** (the standard API at minSdk 24; `java.time` would need API 26/desugaring) with documented, unit-tested DST behavior: a spring-forward gap resolves forward by the gap length, a fall-back overlap resolves to the second (standard-time) occurrence, and invalid calendar dates are rejected, never rolled over | minSdk 24 (D1) rules out `java.time` without desugaring; `Calendar` is the platform-standard choice, and pinning the DST rules with unit tests makes date entry deterministic across the gap/overlap | Engineering decision (documented; user may redirect) |
| 2026-12-07 | **Task 5 — Home is real, not demo**: two reactive queries (newest completed-session summary, newest two bodyweight measurements) replace the Task 1 demo cards; both tap targets navigate; no weekly dashboard/records/chart previews (Tasks 6/7) | Plan §5.1 defines the Home overview; wiring it to real data makes the summaries trustworthy, and charts/records/weekly stay deferred to their own tasks rather than previewed with placeholder data | Engineering decision (documented; user may redirect) |
| 2026-12-07 | **Task 5 corrective pass — every exit route flushes pending edits before navigating, reusing the finish flow's own gate.** `ActiveWorkoutViewModel.requestExit(onExited)` validates all buffers (`collectInvalidBuffers`), cancels the pending debounced jobs, flushes every buffer through the existing `flushAllBuffers` under `writeMutex` (completed-session fields via the `saveCompletedSession` frozen-identity boundary), and navigates only after every write succeeds; invalid text blocks the exit with inline errors and the buffers stay on screen; a flush failure keeps the user in the editor (retryable, `isExiting` double-tap guard); pre-load exits proceed immediately. The screen routes Done (completed-edit and summary), the top-bar back, and the system/gesture back (`BackHandler`) through the gate — no route pops directly | The corrective finding: exiting the historical editor while 450 ms debounce commits were pending cleared the ViewModel and silently discarded the last edits, because Done/Back popped the route immediately and only `finish()` flushed. Rejected alternatives: a second flush implementation for completed sessions (the pass explicitly required reusing the existing logic — a divergent copy would drift), flushing on a lifecycle callback instead of the exit gate (process-death teardown cannot distinguish user intent and would fight the debounce jobs), and leaving the system back unguarded (it is a real bypassing route — the NavHost would pop with jobs pending) | Engineering decision (documented; user may redirect) |
| 2026-12-07 | **Task 5 corrective pass — test seams for the exit gate.** The gate's validation rules were extracted as top-level `internal` pure functions (`collectInvalidBuffers`/`InvalidBuffer`; `MAX_RIR` moved to `NumericInput.kt`) so they are JVM-unit-testable (`ExitValidationTest`), while the navigation/flush behavior is proven by instrumentation (`Task5CorrectiveUiTest`) — the project has no JVM seam for `AndroidViewModel`s (no Robolectric dependency; adding one was out of scope for a corrective pass), matching the Task 4 corrective pattern. The system-back route is tested by invoking the activity's `OnBackPressedDispatcher` (exactly what `BackHandler` registers with) rather than injecting `KEYCODE_BACK`: the focused field's IME consumes the first injected back press, which is device/IME-dependent behavior, not app behavior | Keeps the corrective pass dependency-free and deterministic on both target emulators; the pure-function extraction follows the project's established "pure Kotlin → JVM-unit-testable" rule (`NumericInput.kt`, `BodyweightAnalytics`) instead of introducing a mocking/Robolectric stack | Engineering decision (documented; user may redirect) |
| 2026-12-08 | **Task 5 corrective follow-up — the editor is locked by state while the exit flush is in flight, in two layers.** The screen derives `editable = !state.isExiting` and disables **every** editor control (value-stepper fields + ± buttons, warm-up/complete toggles, set/exercise move buttons, add/remove exercise and set, notes fields, finish button); the ViewModel guards **all 24** input/mutation callbacks with `if (isEditorLocked) return` as a second line of defense, and `finish()` refuses while `isExiting` is set. Exit routes (top-bar back, completed-edit Done, summary Done) deliberately stay **enabled** — re-entry is idempotent behind the synchronous `isExiting` guard. A failed flush resets `isExiting`, restoring editability with the entered text intact | The race: an edit landing mid-flush scheduled a new 450 ms debounce job that the flush-then-navigate sequence cancelled when the route popped and cleared the ViewModel — the same data-loss class §23.1 fixed, one window later. UI-only disabling leaves a composition/programmatic window; callback-only guarding keeps the UI misleadingly interactive. Both layers close the window; the failure behavior (text intact, retryable exit) was already correct and is now test-verified. Rejected alternatives: locking the whole screen (would also disable the exit routes, trapping a user whose first press landed mid-flight), and re-scheduling debounce jobs after the flush (would re-open the race) | Engineering decision (documented; user may redirect) |
| 2026-12-08 | **Task 5 corrective follow-up — deterministic test seams for the in-flight lock.** `lockWriteMutexForTesting()` (`writeMutex.tryLock()`) / `unlockWriteMutexForTesting()` hold the exit flush suspended mid-flight (kotlinx `Mutex` has no thread affinity, so a test-thread hold correctly suspends the ViewModel's coroutine inside `withLock`); a new **debug-only host activity** (`app/src/debug`, merged into the debug variant's manifest only) gives the Compose rule a clean window; the UI tests latch on ViewModel state (`isExiting` true→false) instead of the save-error snackbar | The mutex seam makes "flush in flight" deterministic without timing assumptions; `createAndroidComposeRule<MainActivity>` fails ("has already set content" — MainActivity's `onCreate` calls `setContent`) and launching the real app from the test APK conflicts in-process, hence the debug host; the snackbar latch is impossible because the consume-then-show `LaunchedEffect` pattern cancels the suspended `showSnackbar` on consume (material3 1.5.0 removes it within ~1 frame — verified from sources; new KI-11, recorded not fixed, outside the authorized scope) | Engineering decision (documented; user may redirect) |
| 2026-12-08 | **Task 5 final polish — KI-11 fix: one-shot snackbar events are buffered in a `Channel` and presented by ONE screen-level collector.** `ActiveWorkoutViewModel` owns `snackbarEvents = Channel<String>(Channel.UNLIMITED)`, exposed as `snackbarMessages = snackbarEvents.receiveAsFlow()`; every message path (prefill confirmation, "Workout finished", blocked-exit/finish validation, inline parse errors, save/flush/note failures) queues through `emitSnackbarEvent` (`trySend` — unbounded, so it never blocks and never drops). `ActiveWorkoutScreen` collects the Flow in a single `LaunchedEffect(viewModel)` and presents each message with `snackbarHostState.showSnackbar`, which suspends until dismissal — consecutive events queue in order instead of cancelling each other. The old `message`/`saveErrorMessage` state fields and their `consumeMessage()`/`consumeSaveError()` seams are removed; `onCleared` cancels the channel so buffered events die with the screen | KI-11: the consume-then-show `LaunchedEffect` pattern re-keyed on the message state and restarted on consume, cancelling the suspended `showSnackbar` (material3 removes it within ~1 frame — verified from the library sources), so save-error and one-shot messages were effectively invisible. An unbounded channel decouples emission from presentation: deterministic FIFO order, no lost or duplicated events, and screen-clear cancellation is the exact staleness boundary (no replay after navigation). Rejected alternatives: keying the effect on a one-shot event id (still cancels the suspended `showSnackbar` on re-key — the same defect one level up), showing before consuming (inverts the state contract and races the recomposition), and a replaying `SharedFlow` (replay would re-surface stale events after navigation — a KI-11-adjacent defect) | Engineering decision (documented; user may redirect) |
| 2026-12-08 | **Task 5 final polish — transient overlays are dismissed when an exit starts.** `ActiveWorkoutScreen` closes the exercise picker, the set-details sheet, and both removal confirmations as soon as `state.isExiting` becomes true (a `LaunchedEffect(state.isExiting)` keyed on the lock state), so no overlay can stay up while the exit flush is in flight and navigation pops the screen; the ViewModel's callback guards (§23.2) remain the authoritative second line of defense, and the exit routes themselves are untouched | The overlays are screen-local state over an editor that §23.2 locks during the flush: an overlay open when the exit starts would sit over a locked editor and then be torn down mid-interaction by the navigation. Dismissing at the state boundary is deterministic (the same `isExiting` edge the lock uses) and needs no new seams. Rejected alternatives: disabling overlays in place (they would remain visible over the exit transition), and ViewModel-driven dismissal (the overlay state is not the ViewModel's to own) | Engineering decision (documented; user may redirect) |
| 2026-12-08 | **Task 5 final polish — test-harness finding: an on-screen snackbar intercepts the Compose test harness's click dispatch; tests now wait for snackbar dismissal before any click that must fire.** With KI-11 fixed, snackbars actually present — and pre-existing tests that click after a message-generating action (blocked exit/finish, failed flush) hit an on-screen snackbar: the `performClick` never fires, and a click driven through the snackbar stalls its own dismissal. The established fix pattern (first applied in `Task4CorrectiveUiTest`, now in `Task5CorrectiveUiTest`, `Task5ExitLockUiTest`, and `ActiveWorkoutUiTest`): an `awaitCondition` poll — Compose `waitUntil`, which yields to each snackbar's dismissal cycle — for the snackbar text(s) to leave the semantics tree, then the click; the summary test observes the finish-snackbar dismissal by node count (the summary header shares the snackbar's text, "Workout finished") and polls `assertIsDisplayed` for `summary_counts` (the snackbar can satisfy the old `awaitText` before the lazy list places it). Production is unaffected: the buttons sit above the snackbar bounds and a real tap lands on them | Confirmed by evidence: the same clicks succeed immediately after the dismissal waits, and the failures reproduced only while snackbars were on screen (the identical failure-injection test without post-snackbar clicks passes on both devices). The waits are polls, not sleeps — deterministic on both emulators, and a real regression still fails via the 30 s timeout or the subsequent assertions | Engineering decision (documented; user may redirect) |
| 2026-12-09 | **Task 5 final corrective pass — the snackbar event stream is a `replay = 0` `SharedFlow` with `BufferOverflow.SUSPEND`, collected inside `repeatOnLifecycle(STARTED)`.** `ActiveWorkoutViewModel` owns `MutableSharedFlow<String>(replay = 0, extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.SUSPEND)` exposed as a Flow; delivery is suspending `emit()` (never `tryEmit()`), launched in `viewModelScope` where the caller is a plain UI callback (`finish`/`requestExit` gate paths); `ActiveWorkoutScreen` collects inside `lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED)` via the existing `LocalLifecycleOwner`. With `replay = 0` an emission with no active subscriber is not retained — an event emitted while the screen is inactive is discarded permanently | The §7.10/§23.3 KI-11 fix's unlimited `Channel` outlived the screen: the single NavHost keeps the Workout ViewModel on the back stack when the user switches tabs, and messages emitted in that window stayed buffered (no collector) and resurfaced on return — the stale-message defect this pass was authorized to fix. `replay = 0` makes "no active subscriber" the exact staleness boundary; the finite buffer + SUSPEND still queues ordinary bursts in order when the collector is busy with a suspended `showSnackbar`, and an over-capacity burst suspends the producer instead of silently dropping (authorization requirement 4). Alternatives rejected: keeping the Channel and clearing it on an ON_STOP hook (a manual lifecycle hook duplicating what `repeatOnLifecycle` already does, and a stop-clear would also drop events legitimately queued while the collector is merely busy); a replaying `SharedFlow` (replays stale events to a returning subscriber — the very defect); `tryEmit` as primary delivery (silently drops when the buffer is full); multiple collectors or per-control snackbar handling (violates the single-collector requirement) | Engineering decision (documented; user may redirect) |
| 2026-12-09 | **Task 5 final corrective pass — the lifecycle regression tests exercise ACTUAL delivery behavior with deterministic boundaries, and requirement D stays with the existing suites.** `Task5SnackbarLifecycleTest` (4): tests A/B own their collectors on `Dispatchers.Main` — the same FIFO queue the ViewModel emits from — so subscribe/unsubscribe/emit order is exact and every active/inactive boundary is deterministic (deadline polls only, no sleep-created races); test C drives a test-owned `LifecycleOwner` through a real `LifecycleRegistry` RESUMED → CREATED → RESUMED on the main thread (lifecycle 2.11.1: the `currentState` setter is the driver — `moveToState` is private) and asserts real snackbar presentation, including an explicit 3 s stopped-window while CREATED; test B2 keeps `finish()` on the gate path with an invalid weight buffer so the `completedAt != null` guard cannot reject the 12-event burst (capacity 8). The obsolete `hasPendingSnackbarEvent()` assertion in `Task5ExitLockViewModelTest` is replaced by the DB snapshot + no-write window. Exit-validation/finish/failure-retry/inline-validation coverage (requirement D) is NOT duplicated — the existing `Task5SnackbarUiTest`/`Task5ExitLockUiTest` suites stay the coverage of record | The authorization requires tests to exercise actual event-delivery behavior, not merely inspect the SharedFlow configuration; Main-thread collectors make the lifecycle semantics observable without timing assumptions, and a LifecycleRegistry-driven owner proves the screen's collection really follows the lifecycle (stop/resume) instead of trusting the API contract | Engineering decision (documented; user may redirect) |
| 2026-12-09 | **Task 6 — Vico `compose-android` 3.4.0 integration verified against the real artifact before use; no second theming stack.** The Maven Central AAR (`com.patrykandpatrick.vico:compose-android:3.4.0`) declares `minSdk 24` (matches D1), and its `org.jetbrains.compose.{runtime,ui,foundation,animation}:*-android:1.12.2` dependencies are empty redirect shells (classes.jar ≈ 259–275 bytes) that alias AndroidX Compose — the Compose BOM still wins resolution and Vico draws with the app's own Compose/material3. The used API surface (`rememberCartesianChart`, `CartesianChartHost`, `CartesianChartModelProducer.runTransaction { lineModel { … } }`, `LineCartesianLayer.LineProvider.series`, `VerticalAxis.rememberStart`/`HorizontalAxis.rememberBottom`, `rememberDefaultCartesianMarker`, `ToggleOnTapMarkerController`, `rememberVicoScrollState`) was confirmed via `javap` on the artifact's own classes; chart colors come exclusively from LiftLog theme tokens | The approved D2 decision chose `compose-android` (not `compose-m3`) to avoid JetBrains CMP Material3 running alongside AndroidX Material3; the redirect-shell fact and the exact API surface were verified from primary sources (Maven Central artifact + manifest + bytecode) rather than assumed, per the task's "verify the real artifact" requirement. The model producer is created ONCE (`remember { }`) and updated via re-run transactions — Vico's documented contract (re-creating it per recomposition throws) | Engineering decision (artifact-verified; documented) |
| 2026-12-09 | **Task 6 — chart bucketing rules are fixed and deterministic:** eligibility = completed session + completed set (`is_completed`) + working set (`is_warmup = false`) + non-null weight; bucket = the EXACT `(target_rep_min, target_rep_max)` pair; `(null,null)` is an explicit, separately-labeled "Unspecified" series that is never merged into any range; x = the session's local calendar day of `started_at` (device time zone); y = `max(weight_kg)` per bucket per day; tie representative = greatest `updated_at`, then lexicographically smallest `set_id`, with the tie count retained for the tooltip ("+N tied sets"); series order is stable (sorted by `(min,max)`, Unspecified last, neutral gray) | Plan §8.1 requires exact-pair buckets (never merged) and an explicit Unspecified series; the tie rule makes the plotted point and the PR identity deterministic for identical maxima (a set can be edited/deleted and the chart/PRs must not flicker between equally-valid maxima); local-day bucketing matches how a user thinks about "that day's session" — the timezone caveat is documented rather than papered over with UTC days (which would misattribute late-evening sessions) | Engineering decision (documented; user may redirect) |
| 2026-12-09 | **Task 6 — personal records and the Epley 1RM are recalculated on demand; the Epley estimate is always labelled.** PR per bucket + per actual-reps variant come from the same eligible-set projection as the chart (no second eligibility rule); the estimate is `1RM ≈ weight × (1 + reps/30)` (Epley) on the best eligible set per bucket, rendered under the explicit heading "Estimated 1RM (Epley estimate — not an actual lift)" with the formula stated on screen. No PR/estimate table is persisted | A persisted PR table would be a denormalized copy that every set edit/delete would have to invalidate (a classic drift source) — recalculation is cheap at this data scale (verified by `AnalyticsPerformanceTest`: 1,200 sessions over 3 years aggregate well within the asserted ceilings) and keeps one source of truth; the labelling satisfies plan §8.2's "clearly label estimates" requirement | Engineering decision (documented; user may redirect) |
| 2026-12-09 | **Task 6 — date-range filters use calendar-correct boundaries from ONE captured reference instant; the optional 7-day rolling average is deliberately deferred.** 1M/3M/6M/1Y compute `Calendar.add(MONTH, −n)` from the local-midnight start of "now" captured once per recalculation (ALL = no bound); the exercise chart and the bodyweight chart keep independent filter state; the bodyweight latest/previous/difference summary is ALWAYS computed from the full dataset regardless of the chart filter, and "Change over selected period" is last − first within the filtered window. The optional rolling average was skipped: any smoothing of irregularly-spaced timestamps implies interpolation choices that could misrepresent sparse data, and the requirement makes it optional | Plan §8.3 lists 1M/3M/6M/1Y/ALL as calendar ranges — fixed-day approximations (30/90/180/365) would drift from real month boundaries (verified by DateRangeFilterTest); one reference instant prevents a filter change mid-recalculation from mixing windows; keeping the summary full-dataset avoids the "latest weight changes when I filter the chart" surprise the plan's latest/difference requirement implies | Engineering decision (documented; user may redirect) |
| 2026-12-09 | **Task 6 — KI-8 resolved at the UI boundary only:** one shared, unit-tested conversion (`domain/model/WeightUnits.kt` — canonical kg, display lb, 2.2046226218 lb/kg) + a persisted DataStore `WeightUnit` preference (default KG) + a real Settings control; every weight-bearing surface displays AND parses input in the selected unit (workout entry, steppers, validation messages, session detail, Home, bodyweight editor/list, Progress summaries/records/charts/tooltip, history). Canonical kg storage stays unrounded; switching the unit never rewrites stored values | This is exactly the resolution KI-8's own record prescribed ("the conversion belongs at the UI boundary only: domain and the database keep kilograms") and plan §8.4/§5.1 require; a single tested conversion function prevents per-screen rounding drift, and converting on input (parse in display unit → store canonical) keeps the database as the single source of truth with no migration | Engineering decision (KI-8 resolution; documented) |
| 2026-12-09 | **Task 6 — the chart selection is mirrored into an assertable text card, and the legend survives the all-hidden state.** Vico charts are canvas-drawn, so point tooltips are not in the Compose semantics tree; the tap/selection is therefore ALSO rendered as a text card (date, weight in the current unit, range/Unspecified, actual reps, tied count — the same content as `tooltipForPoint`, which is a pure JVM-tested function). The legend always lists every series while the exercise has data, including when all series are hidden (an explicit "All series are hidden — tap a legend chip to show one." message with the chips still visible), so a hidden series can never become unreachable | The plan requires tooltips showing correct underlying set information and legend-based visibility controls "without making the UI confusing"; a legend that disappeared when everything was hidden would trap the user, and canvas content cannot be asserted by Compose UI tests — the text mirror + pure tooltip functions carry the verifiable contract on both emulators | Engineering decision (documented; user may redirect) |
| 2026-12-09 | **Task 6 - test-infrastructure fix: manually constructed ViewModels must be released.** ViewModels built directly in tests (five Task 5 UI test classes) are never cleared by the framework, so their `viewModelScope` coroutines outlive the test AND the class's harness-database cleanup - an orphaned query then hits the deleted database file and the uncaught exception is attributed to a later, unrelated test class. `ManualViewModelRegistry` (UiTestSupport) + an `@After` scope release in each class close the leak; two test waits were made flake-proof by polling the node list instead of letting a throwing `fetchSemanticsNode()` escape `waitUntil` | Found by bisection: the Task 6 UI tests failed only in full-suite runs, and `Task5SnackbarLifecycleTest + Task6UiTest` alone reproduced it. The fix touches test code only (no production behavior change beyond the two real defects already fixed: the Vico producer contract and the suspend-reads-in-`update` smell) | Engineering decision (test infrastructure; documented) |
| 2026-12-10 | **Task 7 resequencing — timed exercise support is scheduled BEFORE backup/restore; task numbers shift: 7 = timed exercises (§24A), 8 = backup/restore/security/exports (§25), 9 = final QA (§26).** The milestone spec lives in §24A (inserted between §24 and §25) so the §25–§31 section numbering referenced throughout these documents is preserved; only task labels and the milestone table change | The `.fitlog` payload and CSV exports must serialize the final data model ("the complete data model must be stable first", §25 prerequisites). Implementing backup against the v1 model and then adding duration columns would force an immediate `liftlog-backup-v2` rework of a just-shipped format. Alternative rejected: keeping the old order (backup first) — it would ship a payload schema that Task 7 immediately invalidates, and the QA task would then have to re-verify both | **PROPOSED — awaiting product-owner confirmation (D-T7-6)** |
| 2026-12-10 | **KI-9 resolution proposal — measurement model: a `measurement_mode` dimension (`REPS` / `DURATION` / `REPS_AND_DURATION`) decoupled from load handling, plus first-class duration columns on `exercises` / `routine_exercises` / `set_entries` and an additive Room v1 → v2 migration** (full design, alternatives B1–B4, migration SQL, validation invariants, and acceptance criteria in §24A; mirrored in `ARCHITECTURE.md` §20 as PROPOSED) | Storing seconds in `actual_reps` (the only v1-schema option without migration) was already rejected in the Task 4 KI-9 record: it misrepresents records and poisons the accepted Task 6 analytics. Extending `ExerciseType` with combined values conflates load and measurement permanently and would rewrite stored enum values. The recommended model keeps every existing record's meaning untouched (additive, nullable/defaulted columns; `TIMED → DURATION` backfill only declares what existing rows already are) and makes each set self-describing via its populated channel + copied targets | **PROPOSED — awaiting product-owner approval (D-T7-1); KI-9 remains OPEN until Task 7 ships** |
| 2026-12-10 | **`.fitlog` payload-schema compatibility proposal for duration data: `liftlog-backup-v2` with optional duration/measurement fields; container header and crypto unchanged (`formatVersion = 0x01`, KDF/cipher ids and parameters untouched); readers accept v1 + v2, with v1 duration fields reading as NULL/`REPS` — the exact truth for every v1-era record** (design in §24A.8 and `ARCHITECTURE.md` §20.6; implementation deferred to Task 8) | D4 policy: format-semantics changes require documented compatibility impact and fresh approval — recorded here rather than decided silently. Alternative rejected: bumping the container `formatVersion` — no cryptographic or container semantics change, so only the JSON payload schema needs a version | **PROPOSED — awaiting product-owner approval (D-T7-5) at Task 8** |
| 2026-12-10 | **Task 7 architecture-review correction (Finding 1) — load handling and measurement behavior become independent dimensions: a new `exercises.load_mode` column (`EXTERNAL_WEIGHT` / `BODYWEIGHT_PLUS_LOAD` / `BODYWEIGHT_ONLY` / `NO_EXTERNAL_LOAD`), `exercise_type` deprecated as a legacy classification (retained, never rewritten; deterministic frozen legacy-alias shim for new rows), and `weight_convention` validated against `load_mode` instead of `exercise_type`** (full mapping table, authority rules, and rejected alternatives F1–F3 in §24A.3) | The earlier draft claimed `exercise_type` could "remain unchanged as the load-handling dimension" — inaccurate: `REP_ONLY`/`TIMED` encode measurement behavior, and `REP_ONLY` is user-selectable for custom exercises. Keeping the dual-meaning enum (F1) would require two permanent validation rule sets and store weighted-timed exercises under a repetition-biased legacy value; extending `ExerciseType` (F2/B2) conflates permanently; dropping the column (F3) is not additive. The backfill (`TIMED` → `NO_EXTERNAL_LOAD`, `REP_ONLY` → `NO_EXTERNAL_LOAD`, etc.) only declares what v1 validation already guaranteed — no stored value is reinterpreted. Weighted timed exercises stay custom exercises, so the frozen-catalog rule (built-ins rename + archive only, D-T7-4) is untouched | **PROPOSED — awaiting product-owner approval (D-T7-1)** |
| 2026-12-10 | **Task 7 architecture-review correction (Finding 2) — a `session_exercises.measurement_mode` snapshot freezes the governing measurement mode per session exercise at creation; it is never updated when the library exercise changes, and the migration backfills it (existing sessions of TIMED catalog exercises get `DURATION`, all others `REPS`)** (design, scenario coverage, new-vs-historical validation split, and rejected per-set alternative B5 in §24A.5) | The earlier draft validated sets against the exercise's current mode and relied on populated set fields alone — insufficient for empty/incomplete sets (no channel data to be self-describing) and it would let a library edit silently change the rules an old session is judged by. The snapshot covers every required case: sets created before entry, incomplete sets, mode changes after completion, historical edits, resumed unfinished workouts, and `REPS_AND_DURATION` (mode uniform per session exercise; per-set channels either or both). Migration recalculated to 10 `ALTER TABLE` columns + 3 backfills (§24A.4) | **PROPOSED — awaiting product-owner approval (D-T7-1)** |
| 2026-12-10 | **Task 7 final snapshot review (Finding 3) — `session_exercises` snapshots ALL THREE governing configuration fields: `measurement_mode`, `load_mode`, and `weight_convention`, each copied at session-exercise creation and never updated afterwards. The snapshots govern validation of new and historical sets, whether external weight is permitted, interpretation of historical weight values and their convention, resuming unfinished sessions, and displaying historical session-exercise configuration; the current exercise configuration applies only to newly created session exercises, and routine templates continue to resolve current configuration when a new workout is started. The `REPS_AND_DURATION` per-set channel rules stay keyed on the measurement snapshot alone** (§24A.5; migration recalculated to 12 `ALTER TABLE` operations + 5 backfill UPDATEs in §24A.4, with `MigrationTestHelper` fixtures covering all five legacy `ExerciseType` values) | `load_mode` and `weight_convention` now govern load validation and interpretation exactly like `measurement_mode`: if a custom exercise changes from `BODYWEIGHT_PLUS_LOAD` to `BODYWEIGHT_ONLY`, or from `PER_ITEM` to `COMBINED_TOTAL`, an old session must not be reinterpreted nor its historical sets rejected — a mutable exercise row cannot be the governing source for existing sessions. The three data layers stay explicitly distinct: current exercise configuration (future sessions), session-exercise snapshots (existing session behavior/validation), per-set stored values (analytics/historical records). Changing an exercise's load mode or weight convention provably cannot change the interpretation of an existing session's weight values | **PROPOSED — awaiting product-owner approval (D-T7-1)** |
| 2026-12-10 | **Task 7 product decisions APPROVED (documentation-only; baseline `16f3e12`, Task 6 accepted; Task 7 implementation NOT authorized).** **D-T7-1** — the corrected §24A.3 measurement model is approved exactly as specified: independent `measurement_mode` / `load_mode` / `weight_convention` dimensions; `exercise_type` deprecated as a legacy classification (retained without rewriting); first-class duration fields instead of seconds in `actual_reps`; immutable `session_exercises` snapshots of all three configuration dimensions (`measurement_mode`, `load_mode`, `weight_convention`) copied at session-exercise creation; the existing-session migration/backfill strategy; the additive Room v1 → v2 migration (12 new columns + 5 backfill UPDATEs); historical validation and interpretation via the session snapshots; existing stored set values are never rewritten or reinterpreted. **D-T7-2** — Task 7 ships all three measurement modes (`REPS` / `DURATION` / `REPS_AND_DURATION`) with per-set channel selection; the initial implementation is not silently reduced to reps-only and duration-only. **D-T7-3** — DEFER: no running stopwatch or timer in Task 7; numeric duration entry + increment/decrement controls; a future milestone may reconsider the stopwatch. **D-T7-4** — built-in exercises stay frozen with respect to measurement/load configuration (renameable/archivable under the existing rules); existing built-in `TIMED` exercises become duration-loggable through the migration mapping; users who need weighted timed exercises create custom exercises; no built-in configuration editing. **D-T7-6** — milestone sequence approved: 7 = timed exercises → 8 = backup/restore/security/exports → 9 = final QA (sequence only — Tasks 8/9 NOT authorized). **D-T7-5 remains OPEN** — the `.fitlog` v2 payload policy is not approved or implemented in this update; it will be reviewed when Task 8 is considered for authorization. KI-9: the proposed resolution is approved for implementation, but the issue remains OPEN until Task 7 is implemented and verified | The product owner approved the proposal as corrected through the 2026-12-10 architecture review and the final load-configuration snapshot review; the approved design is recorded unchanged, and earlier PROPOSED entries above are preserved as historical records | **Product owner approval (authoritative); documentation-only — Task 7 implementation and Tasks 8/9 remain unauthorized** |
| 2026-12-10 | **Task 7 formally ACCEPTED by the product owner** (post-implementation + corrective passes; baseline `4ebaaec`). Task 8 planning authorized as a documentation-only pass with the explicit constraint that only `LIFTLOG_PROJECT_PLAN.md`, `ARCHITECTURE.md`, and `README.md` may change | Product-owner acceptance closes the Task 7 milestone; the Task 8 pass prepares a decision-ready implementation specification without authorizing implementation | **Product owner (authoritative)** |
| 2026-12-10 | **Task 8 planning pass — documentation-only design specification delivered** (baseline `4ebaaec`; no code, schema, dependency, manifest, or test changes). Delivered: plan §25 expanded into the implementable Task 8 contract; `ARCHITECTURE.md` §11–§15 finalized (staged `.fitlog` writer/reader pipelines, 200 MB guard + memory analysis, full-restore/merge semantics, six-file CSV + JSON export column specs, app-lock implementation spec §10.1, threat table §15.1); Bouncy Castle `bcprov-jdk15to18:1.87` re-verified against the real Maven Central artifact (bytecode major 49; `ARGON2_id`; memory-ceiling property `org.bouncycastle.argon2.max_memory_exp` confirmed; iteration/parallelism ceilings NOT enforced by BC in 1.87 — LiftLog's own ceilings are authoritative; §11.6 corrected); `androidx.biometric:1.4.0` re-checked as latest stable on Google Maven (2026-12-02 metadata); Android backup/D2D policy re-verified against the official Auto Backup guide (fetched 2026-12-10). **Contradictions found and corrected:** (1) the v1 payload upgrade "`measurementMode = REPS`" wording contradicted the shipped `MIGRATION_1_2` (TIMED → DURATION) — corrected to the exact per-`exerciseType` mapping with NULL durations for TIMED (§11.2.2; plan §24A.8 corrected); (2) the §11.1 header arithmetic (fields sum to 42 bytes, doc said 40) — corrected, pending ratification (D-T8-3); (3) the §11.6 BC "iteration-ceiling properties" claim overstated BC 1.87 behavior — corrected; (4) biometric 1.4.0 and bcprov 1.87 were documented as approved but never added to `libs.versions.toml` — recorded as Task 8 deliverables. **D-T7-5 made decision-ready (Option A recommended: readers accept v1+v2 with the corrected mapping, writers emit v2, indefinite v1 support, container stays `0x01`); new owner items D-T8-1 (passphrase floor ≥ 12 recommended), D-T8-2 (JSON export export-only recommended), D-T8-3 (header-length ratification) opened.** All remain **PROPOSED — AWAITING PRODUCT OWNER APPROVAL** | The planning pass resolved every technical unknown the authorization listed (container bytes, KDF artifact facts, v1 upgrade semantics, restore/merge invariants, export columns, app-lock status) so the owner can approve D-T7-5/D-T8-x and authorize implementation in one review | **PROPOSED — awaiting product-owner review; Task 8 implementation NOT authorized; Task 9 remains unauthorized** |
| 2026-12-10 | **Task 8 design-correction pass — documentation-only (baseline `f1a61c4`; Task 7 accepted; NO implementation).** Five reviewed findings corrected in `ARCHITECTURE.md` §11–§12/§15.1/§19/§20.6 and plan §25/§28 before owner approval: (1) **legacy v1 payload compatibility resolved** — pre-Task-7 code traced (`5a0956c`: numeric-only `requireSetEntry`, UI input gating, routine slot defaults for any slot incl. TIMED, custom-exercise retypeability); two normal-flow anomaly classes (L1/L2) proved unable to pass strict v2 validation and already present in live migrated DBs via the shipped `MIGRATION_1_2`; strict lossless Option A declared impossible without a schema change; **Option A′ recommended** (verbatim L1/L2 preservation + mandatory pre-import disclosure mirroring migration semantics; strict rejection of `actualReps`-on-DURATION, duration fields in v1 payloads, and every other violation; v2 strict) — recorded as a prominent D-T7-5 known limitation with the owner-facing B/C alternatives (§11.2.2.1); (2) **backup/restore memory made credible** — chunked keyset reads in one consistent SQLite read transaction (writer O(chunk)), DataStore preferences captured separately and documented non-atomic with the DB snapshot, byte-counted **64 MiB** import ceiling (from 200 MB; SAF sizes untrusted; raise = measured API 24 gate), streaming parse with a lightweight index (O(unique IDs + one record)), stale-stage sweep, cacheDir precheck (§11.3/§11.4); (3) **graph-aware merge** — grouped resolution units (routine→slots; session→session-exercises→sets), immutable snapshots preserved exactly, retained/replaced parents validated against the exact governing snapshot, whole-subtree skips, merged-graph revalidation, one transaction, non-double-counted reporting, single-active-workout validated in payload AND merged result (§11.4.2); (4) **seventh CSV export** `liftlog_session_exercises.csv` + full Room-record coverage review (§12); (5) **BC memory exponent corrected** — verified against `bcprov-jdk15to18-1.87-sources.jar` (`withMemoryAsKB` ceiling = `1 << exponent` KiB): `max_memory_exp = 21` (2 GiB) was mislabeled as a guard below the 256 MiB reader ceiling; corrected to **18** (§11.6). JSON member-order clarification added (§11.2.1/§11.2.3). D-T8-1 clarified: 12-character floor counts **Unicode code points**; UTF-8 exactly-as-typed KDF input unchanged. **D-T7-5/D-T8-1/D-T8-2/D-T8-3 remain OPEN — PROPOSED; no D1–D5 or Task 7 decision altered; Task 8/9 implementation NOT authorized** | The corrections remove a data-integrity contradiction (Finding 1), an implausible memory claim (Finding 2), an unsound merge argument (Finding 3), an export-completeness gap (Finding 4), and a wrong crypto defense-in-depth constant (Finding 5) before the design reaches the owner | **PROPOSED — awaiting product-owner review; Task 8 implementation NOT authorized; Task 9 remains unauthorized** |
| 2026-12-10 | **Task 8 design-correction FOLLOW-UP — documentation-only (baseline `c5d99ea`; Task 7 accepted; NO implementation).** Six findings resolved in `ARCHITECTURE.md` §11/§15.1/§17/§19/§20 and plan §17/§24A/§25/§28/§30 + README before owner decisions: (1) **v2 round-trip** — the shipped `MIGRATION_1_2` produces L1/L2 anomaly rows in live v2 databases and the Task 8 writer serializes them verbatim (no transformation/filtering specified), so a strict-v2 reader would reject the app's own backups; the recommended Option A allows the exact enumerated L1/L2 shapes in **BOTH payload versions** (verbatim + disclosure; everything else rejects in both, incl. `actualReps` under a DURATION snapshot); Options B (user-confirmed normalization) and C (provenance marker / schema change — investigated, not introduced) documented; D-T7-5 revised, still OPEN/PROPOSED; seven round-trip regression scenarios mandated (`ARCHITECTURE.md` §11.4.4); (2) **bounded import plan** — multi-pass replay of the authenticated stage file with disk-backed index + decision log (§11.4.3); the in-memory "complete import plan" contradiction removed; 64 MiB ceiling PROVISIONAL pending the API 24 near-limit heap gate; (3) **stage-file concurrency** — application-wide backup/restore operation mutex acquired before the stale-stage sweep; concurrent requests fail fast (§11.3); (4) **writer mutex claim corrected** — codebase inspection: the only mutex is `ActiveWorkoutViewModel.writeMutex` (UI-ViewModel-scoped; no repository/DAO path shares it); the single consistent SQLite read transaction is the entire snapshot guarantee (§11.3); (5) **restore preference semantics** — applied after the DB commit with honest partial-failure reporting; no cross-store atomicity claim (§11.4.1); (6) **current-status corrections** — Task 7 implemented/accepted and schema version 2 stated consistently (ARCHITECTURE.md §0/§5.4/§17/§20.3; plan §24A.4/§24A.9/§24A.10; README layout `LiftLogDatabase` v1 → v2); historical planning/session records preserved unrewritten | These corrections remove a round-trip data-integrity contradiction, an unbounded-memory design contradiction, a concurrency hazard, a false mutex claim, an implicit cross-store-atomicity claim, and stale current-status statements BEFORE the design reaches the owner | **PROPOSED — awaiting product-owner review; no decision approved by this pass; Task 8/9 implementation NOT authorized** |
| 2026-12-10 | **Task 8 design-correction FINAL pass — documentation-only (baseline `18830a5`; Task 7 accepted; NO implementation).** Six remaining findings resolved in `ARCHITECTURE.md` §11/§15.1/§20.6 and plan §25/§28/§30 + README before owner decisions: (1) **merge concurrency** — Pass C resolves conflicts against ONE internally consistent local snapshot (ONE Room read transaction) and the disk-backed plan records an expected-local-state baseline (per-relevant-row 8-byte SHA-256 content fingerprints over complete row serialization + ordered per-group local-child UUID lists + global counters; `updatedAt` alone explicitly NOT relied on); after confirmation Pass D re-verifies the entire baseline AND re-validates the merged graph INSIDE its one Room write transaction before the first mutation — any relevant local change aborts with zero writes and the typed message "Your workout data changed while reviewing this import. Please review the import again."; no write lock is held across the confirmation dialog; six stale-plan scenarios + control mandated (`ARCHITECTURE.md` §11.4.4 scenarios 11–16); (2) **strictly bounded heap** — "one parent group in heap" was not a strict bound; parent groups (session subtrees, set collections, routine slot groups) now process as O(1)-heap streaming state machines over two exact disk-backed index layouts (I1 `(typeTag, uuid)`; I2 `(typeTag, parentKey, orderOrdinal, uuid)`) with a fixed-4 MiB-budget external merge sort; snapshots resolved by one stage-file seek per group; conflict lists, batch choices, and the finalized decision log live on disk (batch choices fold into an immutable final decision log before Pass D); temp-storage precheck recomputed — the 3× estimate WITHDRAWN, worst case ≈ 7.8 × P, precheck ≥ 8 × P + 16 MiB; the 64 MiB ceiling stays PROVISIONAL pending the API 24 measurement; large-parent-group heap test mandated (§11.4.4 scenario 18); (3) **L1 allowlist tightened** — DURATION/`NO_EXTERNAL_LOAD`/`NONE` snapshot triple + frozen built-in TIMED identity (`isCustom = false`, legacy `exerciseType = TIMED`, fixed catalog UUID) + original numeric rep-range rules required; rep targets on any other DURATION exercise (incl. custom) rejected; `actualReps` under DURATION still rejected; residual structural-indistinguishability stated; L1 provenance tests mandated (§11.4.4 scenarios 8–9); (4) **L2 limitation made explicit** — no migration marker exists in schema or payload, so Option A permits ANY structurally valid L2 record including unverifiable external/third-party records; the disclosure describes them as legacy-compatible anomalies whose origin cannot be distinguished by the current schema; D-T7-5 must explicitly acknowledge this; (5) **DataStore atomicity** — the three portable preferences are applied in ONE DataStore `edit { }` update (all three change together or none do), atomic WITHIN DataStore but explicitly NOT with the Room transaction; five preference tests mandated (§11.4.4 scenario 17); (6) **stale migration comment fixed** — plan §24A.4 SQL block now reads "IMPLEMENTED AND SHIPPED" (leftover "proposed" wording in the §2 current-status requirement lists fixed; genuinely historical planning/session records preserved unrewritten) | These corrections close the last merge-concurrency gap, make the heap bound strict, narrow the L1 allowance to its traced migration provenance, state the L2 provenance limitation honestly, and make the restore preference step atomic within DataStore — BEFORE the design reaches the owner | **PROPOSED — awaiting product-owner review; no decision approved by this pass; Task 8/9 implementation NOT authorized** |

## 28. Open decisions / items requiring user input

Add only decisions that genuinely require user input. Do not use this section to defer ordinary engineering choices.

**Items D1–D5 were resolved by product-owner approval on 2026-12-05 (`LIFTLOG_APPROVAL_AND_TASK1_PROMPT.md`); recorded in §27. Items D-T7-1, D-T7-2, D-T7-3, D-T7-4, and D-T7-6 were **APPROVED by the product owner on 2026-12-10** (recorded in §27): the corrected measurement model, the three-mode UI scope, the stopwatch DEFER, the frozen-catalog rule, and the task sequence. **Task 7 was implemented, verified, and formally ACCEPTED by the product owner on 2026-12-10.** **OPEN owner decisions for Task 8 (all PROPOSED — awaiting owner approval):** **D-T7-5** (the `.fitlog` v2 payload policy — decision-ready with options and a recommendation in the table below, including the corrected TIMED upgrade rule and the §11.2.2.1 legacy-anomaly compatibility limitation added by the 2026-12-10 design-correction pass and revised by the 2026-12-10 follow-up to the recommended dual-version L1/L2 allowance — required because the v2 writer serializes live migrated databases that already contain those shapes — and further narrowed by the 2026-12-10 FINAL pass: the L1 allowlist now requires the frozen built-in TIMED provenance conditions, and the L2 external-provenance limitation (no migration marker exists; unverifiable third-party L2 records are accepted by shape) must be explicitly acknowledged by the owner), plus three new items from the Task 8 planning pass: **D-T8-1** (passphrase minimum-length policy), **D-T8-2** (JSON export importability), **D-T8-3** (container header length correction ratification, 40 → 42 bytes). Task 8 implementation is NOT authorized; Task 9 remains unauthorized.**

| Item | Why input is needed | Options / recommendation | Status |
|---|---|---|---|
| **D1 — Minimum SDK (BLOCKING)** | Review audit found Compose UI 1.13.1, Navigation 2.10.2, DataStore 1.3.0, Biometric 1.4.0, and Vico 3.4.0 all declare **minSdk 24** (AAR-manifest-verified 2026-12-05), conflicting with this plan's minSdk 23 requirement; plan §4.1 reserves minimum-SDK changes to the user | **Option A:** minSdk 24 — all-latest coherent stack; drops only Android 6.0; Android 12 device unaffected. **Option B:** minSdk 23 — verified pinned stack (Compose BOM 2026.09.00, Navigation 2.9.8, DataStore 1.2.1, Vico 3.2.3, Biometric 1.1.0) at the cost of five libraries 1–4 versions behind. Full detail: `ARCHITECTURE.md` §2.3. **Recommendation: Option B if a real Android 6.0 device must be supported; otherwise Option A.** Task 1 must not start until resolved | **RESOLVED 2026-12-05 — Option A approved (minSdk 24, Stack A); Stack B rejected; Task 1 authorized** |
| D2 — Task 0 architecture approval | Required before application code begins | Review `ARCHITECTURE.md` (DRAFT, reviewed/corrected 2026-12-05) and the review approval package in the session report | **RESOLVED 2026-12-05 — APPROVED (D2), corrected review-audited version; Task 1 authorized only** |
| D3 — `applicationId` for the app | Permanent once the app is installed | Recommendation: `com.liftlog.app`; user may supply their own before Task 1 | **RESOLVED 2026-12-05 — `com.liftlog.app` approved (D3)** |
| D4 — Backup KDF parameters (Argon2id 64 MiB / t=3 / p=1) + reader-side ceilings (256 MiB / t=10 / p=4) | Security-vs-device-performance trade-off baked into `.fitlog` v1; ceilings protect against malicious backups | Recommendation: keep; stronger settings require a format-version discussion before implementation | **RESOLVED 2026-12-05 — approved as documented, including reader ceilings (D4)** |
| D5 — App-lock fallback policy | Security policy choice | Recommendation: no app-specific PIN; disable lock on devices with neither biometrics nor a device credential; UI-level gating only, never a data lock-out (`ARCHITECTURE.md` §10) | **RESOLVED 2026-12-05 — device-authentication-only approved (D5); no LiftLog PIN; lock disabled (never blocking access) if no biometric/device credential available; DB encryption independent** |
| **D-T7-1 — Timed-exercise measurement model (BLOCKING Task 7)** | Task 7 changes the schema and record semantics; §24A.3 (corrected 2026-12-10 after architecture review) proposes three independent dimensions — `measurement_mode` (`REPS` / `DURATION` / `REPS_AND_DURATION`), a new `load_mode` (`EXTERNAL_WEIGHT` / `BODYWEIGHT_PLUS_LOAD` / `BODYWEIGHT_ONLY` / `NO_EXTERNAL_LOAD`), and the existing `weight_convention` — with `exercise_type` deprecated as a legacy classification (retained, never rewritten, frozen legacy-alias shim for new rows), a `session_exercises` measurement/load-configuration snapshot (`measurement_mode`, `load_mode`, `weight_convention`) freezing each session's governing configuration, first-class duration columns, and an additive Room v1 → v2 migration of 12 columns + 5 backfills (design + rejected alternatives B1–B5/F1–F3 in §24A) | **Recommendation: approve §24A.3 as corrected.** Reusing `actual_reps` for seconds was already rejected (KI-9/Task 4); extending `ExerciseType` conflates load and measurement; keeping the dual-meaning `exercise_type` as the load column (F1) leaves validation permanently era-split. The `exercise_type` deprecation + legacy-alias policy and the session-snapshot mechanism are included in this approval | **APPROVED 2026-12-10 — §24A.3 approved as corrected, including the `exercise_type` deprecation/legacy-alias policy and the session measurement/load-configuration snapshots; existing stored set values are never rewritten or reinterpreted. Task 7 implementation still requires explicit authorization** |
| **D-T7-2 — `REPS_AND_DURATION` UI scope** | The schema supports exercises that record both reps and duration; whether the first implementation ships the both-channel logging UI (per-set channel choice) or only `REPS` + `DURATION` now is a scope choice | **Recommendation: schema supports all three modes in Task 7; ship the `REPS_AND_DURATION` per-set logging UI in the same task** (the model makes it cheap) — fallback if scope pressure appears: schema-only now, UI documented as a follow-up | **APPROVED 2026-12-10 — Task 7 supports all three measurement modes (`REPS`, `DURATION`, `REPS_AND_DURATION`) including the per-set channel-selection UI; the initial implementation is NOT silently reduced to reps-only and duration-only exercises** |
| **D-T7-3 — Stopwatch timer in Task 7?** | A running timer is an optional enhancement, not essential to logging past durations; it adds timer-state persistence and process-death semantics | **Recommendation: NOT in Task 7** — numeric-seconds entry + steppers are the fast, reliable core; revisit the timer in a later polish window | **APPROVED: DEFER 2026-12-10 — no running stopwatch or timer in Task 7; numeric duration entry + increment/decrement controls only; stopwatch may be considered in a future milestone** |
| **D-T7-4 — Built-in TIMED rows and the frozen-catalog rule** | Built-ins are rename + archive only (Task 3). With duration support, should users be allowed to change a built-in's measurement configuration (e.g. add external weight to Plank), or stay frozen with weighted variants created as custom exercises? | **Recommendation: keep built-ins frozen** (rename + archive only); built-in TIMED rows become value-loggable as DURATION via the migration backfill; weighted timed exercises are custom exercises | **APPROVED 2026-12-10 — built-in exercises stay frozen with respect to measurement/load configuration (renameable/archivable under the existing rules); existing built-in `TIMED` exercises become duration-loggable through the migration mapping; weighted timed exercises are custom exercises; no built-in configuration editing** |
| **D-T7-5 — `.fitlog` payload-schema `liftlog-backup-v2` policy** — **RESOLVED (2026-12-10, simplified Task 8): restore validates STRUCTURE only and accepts legacy rows verbatim (including L1/L2 anomaly shapes); see BACKUP.md** | D4 policy: format-semantics changes need documented compatibility impact and fresh approval. **Decision-ready as of the 2026-12-10 Task 8 planning pass.** The decision: (a) approve payload schema v2 with the Task 7 fields and frozen session snapshots; (b) approve the reader/writer compatibility policy; (c) approve the **corrected v1 upgrade rules** (§11.2.2 — per-`exerciseType` mapping matching the shipped migration; the earlier blanket-`REPS` wording was wrong for `TIMED` and is superseded). **Options:** **A (RECOMMENDED)** — readers accept v1 + v2 (v1 upgraded in memory per the corrected mapping, original file never rewritten), writers emit v2, unknown versions rejected, v1 support maintained **indefinitely** (no compatibility window); a future v3 payload is a new payload-schema value with documented upgrade rules while the container stays `0x01`. **B** — v2-only readers (reject v1): simpler single code path, but breaks the documented portability promise and strands any v1-shaped file (none exist in the wild — no LiftLog build ever shipped a `.fitlog` writer — but third-party v1 writers remain possible per the spec). **C** — bump the container `formatVersion` to `0x02` for the payload change: **rejected** — container/crypto semantics are unchanged; conflating the two version layers would needlessly break independent importers and misapply the D4 rule (which governs algorithm/parameter changes). **Compatibility impact of A:** none for existing files (none exist); indefinite import of any v1-shaped file; desktop importers implement one documented upgrade table (§11.2.2). **Risk of dropping v1 support (B):** future format abandonment of the documented v1 design; low practical cost today, high credibility cost. Evidence/sources: shipped `MIGRATION_1_2` + `ExerciseEnums.kt` mapping (source-of-truth, inspected 2026-12-10); `ARCHITECTURE.md` §11.2/§11.2.1/§11.2.2/§20.6; plan §24A.8 (corrected 2026-12-10). **KNOWN COMPATIBILITY LIMITATION (added by the 2026-12-10 design-correction pass; REVISED by the 2026-12-10 follow-up — §11.2.2.1, MUST be acknowledged with this decision; anomaly-axis options below are numbered independently of the version-support options A/B/C above):** the pre-Task-7 code trace proved that strict lossless preservation of ALL v1 values under strict v2 validation is **impossible without a schema change** — two anomaly classes exist (L1: rep targets on TIMED sets copied from routine slot defaults, invalid under the DURATION snapshot; L2: `weightKg` on sets of custom exercises later reclassified to a non-weight load mode, invalid under the derived non-weight snapshot), and the shipped `MIGRATION_1_2` already produces exactly these row shapes in live v2 databases. **The follow-up established the decisive fact: the Task 8 writer serializes that live database VERBATIM (no transformation or filtering is specified anywhere in §11.3), so a strict-v2 reader would reject backups the app's own writer produces — the anomaly shapes must be allowed in v2 payloads too.** Recommended resolution **Option A (follow-up numbering; L1 PROVENANCE-SCOPED by the 2026-12-10 FINAL pass): a narrow compatibility allowance for BOTH payload versions** — preserve the exact enumerated L1/L2 shapes verbatim (imported/restored-DB behavior identical to a migrated live DB; a true round-trip), disclose their counts in the pre-import summary, and reject everything else before any database write. **L1 is allowed ONLY when every provenance condition holds: DURATION/`NO_EXTERNAL_LOAD`/`NONE` session-exercise snapshot triple; referenced exercise `isCustom = false`, legacy `exerciseType = TIMED`, and one of the frozen built-in TIMED catalog UUIDs; original numeric all-or-nothing rep-range validation** — rep targets under a DURATION snapshot of any other exercise (including custom DURATION) reject the file, as does `actualReps` under DURATION, any duration field in a v1 payload, and any non-allowance rule violation in either version. **The owner must explicitly acknowledge the residual provenance limitation (FINAL pass): the allowance is structural, not historical — no migration marker exists in the schema or payload, so L2 accepts ANY structurally valid record matching the allowlisted shape, including an external/third-party record whose historical provenance cannot be verified, and L1 records impersonating the frozen TIMED fingerprint are structurally indistinguishable from genuine ones; the user disclosure therefore describes these as legacy-compatible anomalies whose origin cannot be distinguished by the current schema — never as definitely-migrated historical values.** The alternatives the owner may choose instead: **B** (explicit normalization — user-visible preview + confirmation before clearing/changing any stored value, original backup preserved, data loss explicit; less desirable under LiftLog's data-integrity principle: it contradicts the D-T7-1 never-rewrite rule, makes restoring one's own history lossy and confirmation-heavy) or **C** (versioned provenance marker — a persistent anomaly flag via a new schema migration + payload v3 + a compatibility window to distinguish migrated records from invalid new ones; investigated with full migration/payload/compatibility costs in §11.2.2.1 — disproportionate, and NOT introduced by this documentation-only pass). | **Recommendation: APPROVE the dual-version anomaly allowance (Option A, follow-up numbering) with the §11.2.2.1 rules** — it preserves the documented compatibility promise AND real user history AND makes v1/v2 round-trips lossless at trivial implementation cost (one pure upgrade function + the enumerated two-shape anomaly allowlist, JVM-tested for all five legacy types incl. TIMED and for the v2 round-trip scenarios), with the stated limitation that imported or restored databases can contain rows the v2 edit boundary refuses — identical to today's live migrated databases. **PROPOSED — AWAITING PRODUCT OWNER APPROVAL. Decision statement: "Approve D-T7-5 Option A (dual-version anomaly allowance): payload schema `liftlog-backup-v2`; readers accept v1 + v2 with the corrected per-`exerciseType` v1 upgrade (TIMED → DURATION, NULL durations) and the §11.2.2.1 allowance of the exact enumerated L1/L2 anomaly shapes in BOTH payload versions — L1 only under the frozen built-in TIMED provenance conditions (DURATION/`NO_EXTERNAL_LOAD`/`NONE` snapshot triple, `isCustom = false`, legacy `exerciseType = TIMED`, fixed built-in TIMED catalog UUID, valid rep range), L2 as any structurally valid record under a non-weight load snapshot WITH explicit acknowledgment that no migration marker exists and the historical origin of L2 records cannot be verified by the current schema (disclosed as legacy-compatible anomalies, never as definitely-migrated values); preserved verbatim with disclosure counts; everything else rejected in both); writers emit v2; unknown versions rejected; v1 supported indefinitely; container `formatVersion` stays `0x01`."** Blocks the Task 8 `.fitlog` writer/reader implementation (everything else in Task 8 except exports/app lock could technically proceed, but backup is the task's core — treat as fully blocking) | **OPEN — decision-ready 2026-12-10 with the §11.2.2.1 compatibility limitation prominent; recommendation revised by the 2026-12-10 follow-up (dual-version allowance; v2 round-trip) and by the 2026-12-10 FINAL pass (L1 provenance-scoped allowlist; explicit L2 external-provenance limitation the owner must acknowledge); PROPOSED — AWAITING PRODUCT OWNER APPROVAL** |
| **D-T8-1 — Backup passphrase minimum-length policy** — **NOT APPLICABLE (2026-12-10): the simplified backup file is plain unencrypted JSON with no passphrase — see BACKUP.md** | New: the backup passphrase is the ONLY secret protecting the file; Argon2id mitigates weak passphrases but cannot protect a 4-character one from offline guessing. Whether to enforce a floor is a user-facing product rule. **Recommendation:** minimum **12 characters**, hard-enforced at backup creation, with a confirmation field and a plain-language "a forgotten passphrase makes the backup unrecoverable" warning; **no composition rules, no strength meter, no blocklist** (composition rules add friction without entropy; a breach blocklist needs a corpus an offline app lacks). **Counting clarification (added by the 2026-12-10 design-correction pass): the length is counted in Unicode CODE POINTS, not UTF-16 code units** (an emoji or other astral character counts as one character; Kotlin `String.length` counts UTF-16 units and would need `codePointCount` — an implementation note for Task 8). The cryptographic input is unchanged and independent of this policy: the passphrase's **UTF-8 bytes exactly as typed** — no trimming, no case folding, no Unicode normalization, no silent text modification (§11.6); the length check never transforms the input. Rejected alternatives: no floor (invites unusable backups); NIST-style rules (friction without security benefit here). **Blocks:** only the backup-creation UI validation — implementable immediately after decision. **PROPOSED — AWAITING PRODUCT OWNER APPROVAL** (§11.6) | **OPEN — proposed 2026-12-10 (Task 8 planning pass); code-point counting clarification added 2026-12-10 (design-correction pass)** |
| **D-T8-2 — JSON export importability** — **RESOLVED (2026-12-10): the JSON backup IS importable by this feature — it is the only backup format — see BACKUP.md** | Whether the plaintext JSON export is importable back into the app, or export-only. **Recommendation: export-only** — `.fitlog` is the single import path; making JSON importable would add an untrusted-plaintext import surface and duplicate the validation pipeline with no identified user need. Rejected alternative: importable JSON (convenience for edited exports; cost = second import surface + users could bypass the encryption guarantee they were warned about). **Blocks:** the JSON export's documentation contract only (the export itself is unaffected). **PROPOSED — AWAITING PRODUCT OWNER APPROVAL** (§12) | **OPEN — proposed 2026-12-10 (Task 8 planning pass)** |
| **D-T8-3 — Container header length correction ratification (40 → 42 bytes)** — **NOT APPLICABLE (2026-12-10): no container exists in the simplified design (plain JSON file) — see BACKUP.md** | The approved §11.1 layout's field sizes sum to **42 bytes** (6+1+1+1+16+1+3+1+12), not the stated "40-byte header" — an arithmetic error in the approved document (the 12-byte nonce at offset 30 ends at 42). **No compatibility impact**: no `.fitlog` file has ever been written by any build; the field list, algorithm ids, KDF parameters, and AAD concept (D4) are unchanged — only the derived length/AAD boundary is corrected. **Recommendation: ratify the corrected 42-byte layout** (`ARCHITECTURE.md` §11.1, corrected 2026-12-10). Rejected alternative: keeping "40" (would require shrinking a D4-approved field — e.g. a 10-byte nonce — which is a genuine crypto-parameter change and strictly worse). **Blocks:** nothing except independent-importer documentation accuracy; ratify together with the D-T7-5 review. **PROPOSED — AWAITING PRODUCT OWNER APPROVAL** | **OPEN — proposed 2026-12-10 (Task 8 planning pass)** |
| **D-T7-6 — Task resequencing (7 = timed, 8 = backup, 9 = QA)** | The milestone table and §25/§26 titles renumber; the timed milestone spec lives in §24A to preserve section cross-references (§27 decision log, 2026-12-10) | **PROPOSED — awaits product-owner approval (not yet confirmed):** the data model must be stable before the backup format is implemented (§25 prerequisites) | **APPROVED 2026-12-10 — sequence approved: Task 7 (timed exercises) → Task 8 (backup, restore, security, exports) → Task 9 (final QA). Milestone sequence only — Tasks 8 and 9 are NOT authorized** |

## 29. Known issues and limitations

Record confirmed issues only. Include severity, affected area, reproduction details, and status.

| ID | Severity | Issue | Status |
|---|---|---|---|
| KI-1 | ~~Medium (blocks builds)~~ | Development machine has no JDK, Android SDK, Gradle, or emulator installed (inspected 2026-12-05). No build/test/lint/device check can run until Task 1 provisioning. | **RESOLVED 2026-12-05** — user approved user-level installation: Homebrew `openjdk@17` (17.0.21.1) + `android-commandlinetools` cask + sdkmanager `platform-tools`/`platforms;android-37.0`/`platforms;android-37.2`/`build-tools;36.0.0`/`emulator`/`system-images;android-31;google_apis;arm64-v8a`/`system-images;android-24;google_apis;arm64-v8a`. Gradle 9.6.0 wrapper committed; builds/tests/lint/device checks all ran successfully (§30). AVDs `liftlog_api31`/`liftlog_api24` created. |
| KI-2 | ~~Medium~~ | No KSP release paired with Kotlin 2.5.0 exists on Maven Central; review selected version-independent KSP 2.3.15 + KGP 2.5.0 (aligned via compose/serialization plugin declarations), but the combination is not build-verified (no JDK/SDK on host). | **RESOLVED 2026-12-05 (Task 2)** — KSP 2.3.15 × KGP 2.5.0 × AGP 9.5.3 × Room 2.8.5 build-verified: Room compiler processed all 7 entities, generated all DAO implementations + `LiftLogDatabase_Impl`, and exported `app/schemas/.../1.json`. Fallback ladder not needed (`ARCHITECTURE.md` R1 closed) |
| KI-4 | ~~High (blocked Task 1)~~ | Compose UI 1.13.x, Navigation 2.10.x, DataStore 1.3.0, Biometric 1.4.0, and Vico 3.4.0 all declare minSdk 24 (AAR-verified 2026-12-05), conflicting with the plan's original minSdk 23 requirement. | **RESOLVED 2026-12-05 — D1 approved: Option A (minSdk 24, Stack A); Stack B rejected. Plan and `ARCHITECTURE.md` updated consistently to API 24** |
| KI-5 | Low | `androidx.biometric` 1.4.0 requires API 24. | Resolved by D1 — Stack A uses 1.4.0 (minSdk 24 matches the app minimum); runtime behavior still to be verified at Task 7 |
| KI-3 | Low | Minimum-SDK emulator availability on this Apple-Silicon host (now API 24 per D1; originally framed as API-23, where no official ARM64 image was expected). If no suitable image runs here, minimum-API runtime verification will be reported NOT RUN with reason per plan rules. | Resolved for Task 1 — an official ARM64 API-24 image (`system-images;android-24;google_apis;arm64-v8a`) exists and was installed 2026-12-05 |
| KI-6 | Low | The approved Modern-Utility secondary-text token `#737970` measures **4.06:1** against the approved background `#F5F4F0` — below WCAG AA 4.5:1 for normal-size text (passes the 3:1 large-text/UI threshold). Found by the Task 1 `PaletteContrastTest`. | Open — pending user decision: darken to ~`#6A7066` (≈4.6:1, same hue family) or restrict `#737970` to large text. Interim test threshold 4.0:1 documented in `PaletteContrastTest`. Resolve by Task 8; palette changes need user approval (user-specified tokens). **Deliberately untouched in Task 2** per `LIFTLOG_TASK2_PROMPT.md` — the assistant's ~`#6A7066` recommendation is not approval |
| KI-7 | Low | Room's annotation DSL cannot express SQLite CHECK constraints (verified against Room 2.8.5 sources), so the `ARCHITECTURE.md` §5.3 value invariants cannot live in the table DDL as originally listed. | Documented decision 2026-12-05 (§27 decision log): invariants enforced at the repository validation layer (`data/repo/Validation.kt`, pure + 13 JVM tests + instrumentation coverage) — the only sanctioned write path per §3 boundary rules. Data-integrity intent preserved; DB-level CHECKs remain available later via a non-destructive table-recreation migration if the user wants defense-in-depth. Flagged for user awareness; no action required unless the user redirects |
| KI-8 | ~~Low~~ | No unit preference exists yet: the approved canonical kilogram unit is stored and displayed everywhere (weight fields are labelled "kg", steppers step 2.5 kg), with no conversion at the input/display boundary because there is nothing to convert to | **RESOLVED 2026-12-09 (Task 6)** — exactly as this row prescribed: the kg/lb display preference is a persisted DataStore choice (default KG) with a real Settings control, and the ONE shared, unit-tested conversion (`domain/model/WeightUnits.kt`) is applied at UI boundaries only — workout entry/steppers/validation, session detail, Home, bodyweight, Progress summaries/records/charts, and history all display (and parse input in) the selected unit while the database keeps canonical unrounded kilograms and no migration was needed. Dedicated conversion tests (`WeightUnitsTest`, extended `NumericInputTest`) plus `Task6UiTest` prove a pounds-entry persists canonical kilograms and a unit switch never rewrites storage. See §24.1 and `ARCHITECTURE.md` §7.12 |
| KI-9 | ~~Low~~ | Timed exercises (planks, cardio machines) can be added to a workout but cannot be value-logged: the set shows no weight/reps input and a note that timed logging is a later enhancement; the set can still be marked complete | **RESOLVED 2026-12-10 (Task 7 implemented and verified)** — the approved §24A design shipped exactly as specified: three independent dimensions (`measurement_mode` + new `load_mode` + existing `weight_convention`, with `exercise_type` deprecated as a never-rewritten legacy classification), an additive Room v1 → v2 migration (12 columns + 5 backfills, `MigrationTestHelper`-proven on a representative legacy fixture with loud failure on unexpected legacy values), immutable `session_exercises` snapshots of all three configuration fields copied at session-exercise creation (later exercise edits can never reinterpret history), first-class per-set duration columns (integer seconds; 1…86 400 s band; never stored in `actual_reps`; no synthesized values for old rows), duration logging with steppers (no stopwatch — D-T7-3 DEFER), duration analytics/records fully separated from rep analytics (no 1RM from durations), and 148/148 JVM + 186/186 instrumentation on each of API 24/API 31 + adb production smokes. Built-in `TIMED` catalog rows became duration-loggable via the backfill without renaming/re-typing them (D-T7-4). See §24A, `ARCHITECTURE.md` §20, and the §27/§30 records. The `.fitlog` payload-v2 compatibility policy remains a documented proposal — **D-T7-5 stays OPEN for Task 8** | 
| KI-10 | ~~Low~~ | Post-completion editing is reachable only from the workout screen that was just finished (summary → "Edit sets"). Browsing a past session and editing/deleting it from History is Task 5, so a finished workout cannot currently be corrected from the History tab | **RESOLVED 2026-12-07 (Task 5)** — History now provides a session-detail screen with edit (through the `SessionRepository.saveCompletedSession` boundary, which freezes the session's identity, timestamps, and routine provenance) and delete-with-confirmation, so a finished workout can be corrected or removed directly from the History tab; the historical-edit and deletion-scoping invariants are covered by `HistoryTask5Test` and `Task5UiTest`. See §27 and `ARCHITECTURE.md` §7.7 |
| KI-11 | Low | Save-error and one-shot confirmation snackbars are effectively invisible: the screens consume the message and then call `showSnackbar` inside a `LaunchedEffect` keyed on it; the consume triggers a recomposition, the effect restarts, and the restart **cancels the suspended `showSnackbar` coroutine** — material3 (1.5.0, verified from the library sources: `mutex.withLock { suspendCancellableCoroutine { … } }` + the "If the caller is cancelled, the snackbar will be removed" KDoc) removes it from display/queue within ~1 frame. Introduced by the Task 4 snackbar pattern (commit `1e04b4a`); affects flush-failure messages, the blocked-exit validation message (the inline field errors still show — the user is never silently blocked), and the "Prefilled from …" confirmation. Confirmed during the Task 5 corrective follow-up (snackbar awaits timed out in test development; the library sources confirm the cancellation semantics) | **RESOLVED 2026-12-08 — Task 5 final polish** (the authorized fix): one-shot messages are now buffered in an unbounded `Channel` (`snackbarEvents`) exposed as `snackbarMessages = receiveAsFlow()` and presented by ONE screen-level collector — `showSnackbar` suspends until dismissal, so consecutive events queue in order and none cancels another; `onCleared` cancels the channel, so buffered events die with the screen (no stale replay after navigation). The `message`/`saveErrorMessage` state fields and their consume seams are removed. The chosen option was "queue messages through a separate event flow"; the other two were rejected (see §27). Verified by `Task5SnackbarUiTest` (presentation, consecutive-event queuing, save-error survival, blocked-exit message) plus the corrected pre-existing UI tests, on both emulators. See §23.3 and `ARCHITECTURE.md` §7.10. **Hardened 2026-12-09 — Task 5 final corrective pass** (§23.4): the unlimited `Channel` buffered messages emitted while the workout screen was inactive (switching tabs keeps the ViewModel on the back stack) and could resurface them on return; the stream is now a `replay = 0` `SharedFlow` (`extraBufferCapacity = 8`, `BufferOverflow.SUSPEND`) collected inside `repeatOnLifecycle(STARTED)` — events emitted while the screen has no active collector are discarded permanently, ordinary bursts still queue in order, and an over-capacity burst suspends the producer instead of dropping. Verified by `Task5SnackbarLifecycleTest` (4) on both emulators plus the production stale-message guard (finish + tab-switch + return). See §23.4 and `ARCHITECTURE.md` §7.11 |

## 30. Session and milestone history

Append one concise entry per completed or blocked development session. Do not delete prior entries.

| Date | Task | Result | Build / tests | Git commit | Notes |
|---|---|---|---|---|---|
| 2026-12-04 | Initial specification | Project plan created; implementation not started | Not applicable | — | Awaiting Task 0 architecture planning |
| 2026-12-05 | Task 0 — Architecture and technical planning | `/ARCHITECTURE.md` created as DRAFT — AWAITING USER APPROVAL; covers all Section-15 areas. Dependency versions verified against Maven repository metadata and official docs (AGP 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00, Room 2.8.5, sqlcipher-android 4.21.0, Vico 3.4.0, Bouncy Castle 1.87, DataStore 1.3.0, Biometric 1.4.0, Navigation 2.10.2, kotlinx-serialization 1.13.0). Legacy Zetetic SQLCipher library found deprecated; successor selected. Phaser found unavailable on Maven Central; Bouncy Castle Argon2id selected. Environment inspected: no JDK/Android SDK/Gradle/emulators installed (KI-1). No application source code or configuration created/changed. Task 0 → WAITING FOR USER APPROVAL; Task 1 remains blocked. README not created (none existed; no commands verifiable yet). | No builds/tests — documentation-only task; no Gradle project exists (NOT RUN, reason: environment/project absent) | `0eb5a71` (docs commit; `c19c391` added .gitignore) | User-input items recorded in plan §28 and `/ARCHITECTURE.md` §18 (applicationId, KDF params, app-lock fallback, approval). Pre-existing uncommitted documentation edits to this plan were preserved. |
| 2026-12-05 | Architecture review per `LIFTLOG_ARCHITECTURE_REVIEW_PROMPT.md` | Full re-verification of `ARCHITECTURE.md` against primary sources, including direct AAR-manifest inspection of Compose UI, Navigation, DataStore, Biometric (1.4.0 + 1.1.0), Vico (3.0.0/3.2.3/3.4.0), SQLCipher, core-ktx, activity-compose, lifecycle; corrected the doc in place (built-in-Kotlin toolchain mechanism, KSP resolution, chart artifact switch to Vico `compose-android`, biometric policy + anti-lock-out rules, `.fitlog` KDF ceilings/passphrase normalization, `bcprov-jdk15to18`, SQLCipher dual integration paths, change history). **Found and escalated the minSdk-24 conflict as decision D1.** Task 0 remains `WAITING FOR USER APPROVAL`; Task 1 remains `BLOCKED`. | No builds/tests — review-only task (NOT RUN: no Gradle project, JDK, or SDK on this host; verification was metadata/AAR-manifest/source inspection) | `a8cf2cb` (review corrections; hash recorded in follow-up commit) | Audit window 2026-12-05 02:51–04:30 UTC = 2026-12-04 18:51–20:30 US Pacific. Pending user decisions: D1 (minSdk), D2 (approval), D3 (applicationId), D4 (KDF params), D5 (app-lock policy). `LIFTLOG_ARCHITECTURE_REVIEW_PROMPT.md` left untracked (user-supplied input file). |
| 2026-12-05 | Task 0 approval recorded + **Task 1 — Project foundation and design system** | Documentation phase: D1–D5 recorded as approved in this plan (§17/§27/§28/§29/§31) and `ARCHITECTURE.md` (§0/§2/§3/§4/§10/§16/§17/§18/§19); Stack B marked rejected; minSdk references unified to API 24. Implementation phase: full Gradle project scaffolded (wrapper 9.6.0 committed, version catalog from approved Stack A, AGP 9.5.3 built-in Kotlin); single `:app` module `com.liftlog.app`, minSdk 24, compileSdk 37 (+`compileSdkMinor=2` — Compose UI 1.13.1 requires ≥37.1; platform `android-37.2` installed), targetSdk 37; token-based theme system (Modern light/dark per plan §3.2 tokens, Retro structure provisional for Task 8, tabular-numeral typography, 4dp spacing, Modern/Retro shape sets); type-safe Navigation bottom shell with 5 destinations; DataStore-backed appearance/visual-style preferences (`SettingsRepository` + `SettingsViewModel`); polished demo placeholder screens badged "DEMO DATA"; `allowBackup=false` + fully-excluding backup/D2D rules; launcher icon; README with verified commands. User approved user-level toolchain install (KI-1 resolved): openjdk@17 17.0.21.1, android-commandlinetools cask, platform-tools, platforms 37.0/37.2, build-tools 36.0.0, emulator, system-images android-31/24 arm64; AVDs `liftlog_api31`/`liftlog_api24` created. | `./gradlew assembleDebug` ✅ BUILD SUCCESSFUL (APK ~21 MB); `./gradlew testDebugUnitTest` ✅ 8/8 pass; `./gradlew lintDebug` ✅ no errors/warnings (1 info: Gradle 9.9.3 available — 9.6.0 intentional, AGP-blessed). Device: API 31 + API 24 arm64 emulators — install/launch/resume ✅, all 5 tabs render ✅, 0 fatal exceptions ✅, dark preference persisted across force-stop/reinstall/restart ✅ (DataStore file inspected; dark rendering verified by screenshot luminance 0.142; light rendering on API 24 luminance 0.965). `connectedDebugAndroidTest` NOT RUN (no instrumentation tests exist yet — first arrive in Task 2). Release build NOT RUN (Task 8 gate). | `10d2597` (Task 1; hash recorded in this follow-up commit) | Findings recorded in `ARCHITECTURE.md` §19: KGP-2.5.0-alignment mechanism build-verified (R1/R11, KSP still pending Task 2); R8 resolved via compileSdkMinor=2/android-37.2; `material-icons-extended` + junit 4.13.2 added (documented deviations); `Modifier.minimumInteractiveComponentSize` unresolved in Compose 1.13.1 (used `heightIn(min=48.dp)`); `collectAsStateWithLifecycle` in lifecycle 2.11.1 requires explicit initialValue+LifecycleOwner; new KI-6 (approved `#737970` secondary text = 4.06:1, pending user decision). Prompt `.md` files left untracked per user instruction. |
| 2026-12-05 | **Task 2 — Database and persistence foundation** (per `LIFTLOG_TASK2_PROMPT.md`; 21:28 UTC = 13:28 US Pacific) | Encrypted persistence foundation implemented: Room 2.8.5 v1 schema for all 7 core entities (UUID TEXT PKs, UTC-ms INTEGER timestamps, REAL kg canonical weights, enum TEXT converters, CASCADE owned-child FKs, RESTRICT exercise FKs, provenance-only `workout_sessions.routine_id` + `routine_name_snapshot`, all §5.3 indexes; `UNIQUE(routine_id, exercise_order)` intentionally absent per §5.3); schema exported to `app/schemas/com.liftlog.app.data.db.LiftLogDatabase/1.json` (committed); DAOs + repository interfaces/implementations with domain models/mappers (entities never leak past repositories, §3) and pure validation layer (`data/repo/Validation.kt`) enforcing §5.3 invariants (Room cannot express CHECK constraints — decision log + KI-7); SQLCipher 4.21.0 via documented `SupportOpenHelperFactory` + `openHelperFactory` path with explicit `System.loadLibrary("sqlcipher")`; Keystore AES-256-GCM wrap key (`liftlog_db_wrap_key`, no user-auth, no biometric-enrollment invalidation) wrapping a 32-byte SecureRandom DB key stored as `files/db_key.enc` `[version][IV][ct‖tag]` (atomic writes); §9.2 lifecycle incl. `DatabaseUnusableException` RecoveryRequired (KEY_LOST / DB_UNREADABLE) — never creates a new DB over existing data, no destructive migration, no plaintext fallback; lazy `AppContainer` wiring (DB never touched at startup). KSP 2.3.15 first consumer verified (R1/KI-2 resolved). KI-6 deliberately untouched. | `./gradlew assembleDebug` ✅ BUILD SUCCESSFUL; `./gradlew testDebugUnitTest` ✅ 21/21 (RepositoryValidationTest 13 + Task 1 theme/contrast 8); `./gradlew lintDebug` ✅ no errors/warnings (2 info: Gradle 9.9.3 available — intentional; sqlite 2.7.1 available — 2.7.0 is the documented SQLCipher pairing, intentional); `./gradlew connectedDebugAndroidTest` ✅ **24/24 on EACH of liftlog_api24 (7.0) and liftlog_api31 (12)** — encryption header check, key lifecycle + RecoveryRequired simulation, schema contract vs committed JSON, FK cascade/restrict, transaction rollback, CRUD all entities, enum TEXT round-trip, reopen read-back. App launch smoke ✅ on both emulators (MainActivity resumed, 0 fatal exceptions). Emulators shut down after. Release build NOT RUN (Task 8 gate). | `2a741e0` (Task 2; hash recorded in this follow-up commit) | Findings recorded in `ARCHITECTURE.md` §19: R1 resolved (KSP×KGP×AGP×Room build-verified); §9.3 verification obligations all satisfied by named tests; Keystore `KeyGenerator` requires `getInstance("AES", "AndroidKeyStore")` (algorithm+provider — single-arg provider-name lookup is invalid; caught by the instrumentation suite and fixed); test-APK asset reading requires the instrumentation context (not targetContext); `FileInputStream.readNBytes` unavailable on Android. Seed deferral to Task 3 and CHECK-enforcement decision recorded in §27. Prompt `.md` files left untracked per user instruction. |
| 2026-12-06 | **Task 3 — Exercise library and workout routines** (per `LIFTLOG_TASK3_PROMPT.md`; completed 2026-12-06 05:50 UTC = 2026-12-05 21:50 US Pacific) | Frozen 53-exercise catalog (`data/db/SeedExercises.kt`, fixed UUID literals, all ten §6.1 categories, every named §6.1 example) seeded idempotently via `ExerciseDao.insertIfAbsent` + `ExerciseRepository.ensureCatalogSeeded()` with the schema staying at **version 1** — no migration, no version bump, no `onCreate`-only path; already-created v1 dev databases are populated, user edits/archives/customs are never overwritten, externally-removed built-ins are restored. Exercise library (Settings row → library): name search + category chips composing with AND, archived-visibility toggle, built-in/custom labeling; custom-exercise create/edit/archive editor with type↔weight-convention-consistent options (inconsistent combinations unreachable through the UI); built-in exercises rename/archive-only (catalog-owned fields read-only); exercises never deleted. Routine flows: Train list over real persisted data; routine editor with add/remove/reorder slots (explicit move controls), per-slot default sets / target rep range / rest seconds with inline validation mirroring the repository boundary, duplicate-as-independent-copy, delete behind confirmation; transactional persistence (`createRoutineWithExercises` / `saveRoutineWithExercises` / `duplicateRoutine` via `withTransaction`; multi-row failures roll back completely). History preservation: provenance-only `routine_id` + `routine_name_snapshot` untouched by every routine/exercise operation. Navigation sub-destinations added without disturbing the five-tab shell (selected tab still derived from the back stack). Compose UI-test infrastructure introduced (`ui-test-junit4` BOM-managed with the platform constraint re-declared for AGP 9's androidTest configuration; `AppContainer` test-only constructor params + `LiftLogApp.replaceContainerForTesting` internal seam; isolated `TestDatabaseHarness` databases per UI test class — production DB never opened by UI tests). KI-6 deliberately untouched. | `./gradlew assembleDebug` ✅ BUILD SUCCESSFUL; `./gradlew testDebugUnitTest` ✅ 37/37 (RepositoryValidationTest 16 + SeedCatalogTest 7 + ExerciseFilterTest 6 + Task 1 theme/contrast 8); `./gradlew lintDebug` ✅ 0 errors (2 known intentional warnings); `./gradlew connectedDebugAndroidTest` ✅ **50/50 on EACH of liftlog_api24 (7.0) and liftlog_api31 (12)** — Task 2 foundation (encryption proof, key lifecycle, schema contract, FKs, rollback, CRUD) + catalog seeding idempotency (4) + routine templates (8) + history preservation (5) + 9 Compose UI flow tests. Production-app smoke on both emulators ✅: launch, catalog seeds ("53 exercises"), search, routine create via the exercise picker, force-stop/relaunch → routine + catalog persist, reseed idempotent, 0 fatal exceptions in logcat. Emulators uninstalled + shut down after. Release build NOT RUN (Task 8 gate). | `22b226c` (Task 3; hash recorded in this follow-up commit) | Findings recorded in `ARCHITECTURE.md` §19: seeding-without-version-bump supersedes the §5.4 migration option; type/convention invariant added to the validation boundary; transactional routine primitives; UI-test isolation seam; API 24 constraints (LazyColumn below-fold composition → search-driven test assertions; bottom-sheet clipping → internally scrollable defaults sheet; IME-injection races → verified retrying field helper). Six decision-log entries added in §27 (dated 2026-12-06 UTC). Prompt `.md` files left untracked per user instruction. |

| 2026-12-06 | **Task 4 — Active workout and set logging** (per `LIFTLOG_TASK4_PROMPT.md`; completed 2026-12-06 01:30 UTC = 2026-12-05 17:30 US Pacific) | Workout execution implemented on the unchanged version-1 schema: transactional start flows (`startWorkoutFromRoutine` with frozen name snapshot + provenance-only `routine_id` + copied target ranges + fresh UUIDs, `startEmptyWorkout`, `startWorkoutFromPreviousSession` copying order/structure/weight/target/warm-up but never reps/RIR/completion); in-session exercise and set management (`addExercise`, transactional `replaceSessionExercises`, `deleteExercise` with CASCADE, `appendSet`, `removeSet` with 1..n renumbering, ordering-validated `replaceSets`); previous-performance history from the newest **completed** session excluding the active one; opt-in `prefillFromPrevious` built on the pure `PrefillSets` merge; finish via `completeSession` with a pure `SessionSummary`/`SetCounts` computation and post-completion editing that preserves identity and `completed_at`; `ui/workout` active-workout screen (per-set rows, ± steppers + direct entry, explicit completion, warm-up chip, per-set details sheet, collapsible exercise headers, confirmations for destructive removal, session/exercise notes, summary view) and the four Train-tab entry paths with resume detection; `WorkoutDestination(sessionId)` sub-destination; exercise picker extracted to `ui/components/ExercisePickerSheet.kt` and shared with the routine editor; validation extended (session name/timestamps, ordering permutations); workout-path catalog seeding. Two real defects were found and fixed by the new tests: reps/RIR commits parsed the weight field's text (wrong-field read-modify-write), and concurrent field commits lost an update (now serialized through one mutex). | `./gradlew assembleDebug` ✅ BUILD SUCCESSFUL; `./gradlew testDebugUnitTest` ✅ **53/53** (RepositoryValidationTest 19 + SeedCatalogTest 7 + ExerciseFilterTest 6 + theme/contrast 8 + WorkoutDomainTest 8 + NumericInputTest 5); `./gradlew lintDebug` ✅ 0 errors (2 known intentional informational notes); `./gradlew connectedDebugAndroidTest` ✅ **75/75 on EACH of liftlog_api24 (7.0) and liftlog_api31 (12)** — Task 2/3 suites unchanged + `WorkoutTask4Test` (15: start flows, resume policy, reorder/reopen persistence, per-set independence, completion isolation, previous-performance selection, prefill, finish, post-completion edit, routine independence, rollback, boundary validation) + `ActiveWorkoutUiTest` (10 Compose UI flows on an isolated encrypted test database). Production smoke on both emulators ✅ via adb against the **production** app: empty workout → catalog pick → 3 sets → weight/reps/warm-up/completion → leave → `am force-stop` → relaunch → resume → every logged value, the warm-up flag, and the completion flag intact → finish → summary (duration + completed/incomplete counts) → relaunch → "No workout in progress" and the finished session offered as history; 0 fatal exceptions. Emulators shut down after. Release build NOT RUN (Task 8 gate). | ``1e04b4a`` (Task 4; hash recorded in this follow-up docs commit) | Findings recorded in `ARCHITECTURE.md` §7.5: schema unchanged (no migration); single-in-progress-session policy; plan-vs-results copy semantics; debounced + serialized autosave; picker extraction; workout-path seeding; three new known issues (KI-8 kg/lb omission, KI-9 timed logging, KI-10 History editing boundary). Six decision-log entries added in §27. Prompt `.md` files left untracked per user instruction. |
| 2026-12-06 | **Task 4 corrective review** (per `LIFTLOG_TASK4_CORRECTIVE_REVIEW_PROMPT.md`; completed 2026-12-06 20:55 UTC = 12:55 US Pacific; Task 4 only — Task 5 NOT started) | All three review findings confirmed against `28afcef` and fixed within Task 4 scope, schema unchanged (v1, no migration): **(A)** `replaceSessionExercises` updates retained rows in place (Room 2.8.5 upsert = INSERT-then-UPDATE-on-PK-conflict, verified in the generated DAO — cascade-safe) with ownership validation (cross-session row ids / exercise reassignment / unknown adds / duplicates / bad orderings rejected before any write); only omitted rows are deleted; one transaction — reordering no longer destroys logged sets. **(B)** `finish()` validates every buffer (uncommittable text blocks completion with inline errors, buffer kept until corrected/cleared), cancels pending debounced jobs, and synchronously flushes all buffers under the write mutex before `completed_at` — leaving the screen can no longer drop a last edit. **(C)** all three start paths check-and-insert in one serialized transaction; losers receive the typed `ActiveSessionConflictException` routed into the existing resume/finish dialog; `isStarting` in-flight guard + disabled start actions prevent accidental double taps. Two latent autosave defects confirmed by the new tests and fixed: note buffers now survive reloads (previously a set-field reload reset unsaved notes and the note's own commit persisted the reset); in-place refreshes no longer swap in the loading state (flash + scroll reset + flaky UI-test clicks). 11 new regression tests. | `./gradlew assembleDebug` ✅ BUILD SUCCESSFUL; `./gradlew testDebugUnitTest` ✅ 53/53; `./gradlew lintDebug` ✅ 0 errors (2 known intentional informational notes); `./gradlew connectedDebugAndroidTest` ✅ **86/86 on EACH of liftlog_api24 (7.0) and liftlog_api31 (12)** (fresh cold-booted emulators, final sources) — Task 2/3/4 suites unchanged + `Task4CorrectiveTest` (8) + `Task4CorrectiveUiTest` (3). Production smoke on both emulators ✅ (adb-driven, fresh installs of the final APK): two-exercise workout with populated sets, reorder without set-data loss, type-then-immediately-finish persisted through completion / leaving the screen / re-opening (Edit sets + previous-session suggestion 82.5 kg), rapid double-tap start → one screen → refusal dialog → resume → finish → fresh start succeeds; 0 fatal exceptions in logcat. Emulators shut down after. Release build NOT RUN (Task 8 gate). | ``e1a8353`` (corrective implementation; hash recorded in this follow-up docs commit) | Findings recorded in `ARCHITECTURE.md` §7.6/§19; four decision-log entries added in §27. Test-infrastructure notes (API 24 zero-bounds semantics quirk; below-fold composition; smoke swipe viewport bound ≈ y 1480) recorded in §22.2 and the test files. Prompt `.md` files left untracked per user instruction. |
| 2026-12-07 | **Task 5 — Workout history and bodyweight tracking** (per `LIFTLOG_TASK5_PROMPT.md`; completed 2026-12-07 08:46 UTC = 2026-12-07 00:46 US Pacific) | History + historical editing + bodyweight + real Home summaries implemented on the unchanged version-1 schema (no migration, `app/schemas` untouched): a reactive completed-session History list (newest `completed_at` first, deterministic `session_id` tie-break) whose rows are summary projections (exercise / completed-set / total-set counts as correlated SQL subqueries, never full trees) that self-update after finish/edit/delete; a session-detail screen showing every exercise/set, target ranges, and duration; historical edit/delete from History resolving **KI-10** through the new `SessionRepository.saveCompletedSession` boundary (the stored row freezes `session_id`/`started_at`/`completed_at`/`routine_id`/`routine_name_snapshot`/`created_at`, so an edit can never reopen the session, move timestamps, or re-point provenance; the edit route maps to the History tab, never Train, with an explicit Done) and delete-with-confirmation (only the session + owned rows go via FK CASCADE; a missing session is a safe no-op); bodyweight add/edit/delete on Progress with timestamp-ordered latest/previous/difference analytics (pure `BodyweightAnalytics`, never insertion order; "first measurement" below two entries) and `Validation.requireBodyweight` (positive finite weight + positive `measured_at`); local↔UTC via `java.util.Calendar` (minSdk 24) with unit-tested DST gap/overlap rules; and real Home summaries (newest completed-session summary + newest two measurements, both navigable) replacing the demo cards. kg/lb display conversion deferred (KI-8). | `./gradlew assembleDebug` ✅ BUILD SUCCESSFUL; `./gradlew testDebugUnitTest` ✅ **70/70** (RepositoryValidationTest 21 + BodyweightInputTest 11 + WorkoutDomainTest 8 + SeedCatalogTest 7 + ExerciseFilterTest 6 + BodyweightAnalyticsTest 4 + PaletteContrastTest 5 + NumericInputTest 5 + DarkThemeResolutionTest 3); `./gradlew lintDebug` ✅ 0 errors (2 known intentional informational notes); `./gradlew connectedDebugAndroidTest` ✅ **113/113 on EACH of liftlog_api24 (7.0) and liftlog_api31 (12)** (final sources) — Task 2/3/4 suites unchanged + `HistoryTask5Test` (10) + `BodyweightTask5Test` (7) + `Task5UiTest` (10 Compose UI flows on isolated encrypted test databases). adb-driven production smoke on both emulators ✅ (fresh installs, full §9 checklist): multi-session History ordering, edit-from-History persisted through force-stop/relaunch, routine provenance (editing one session leaves its sibling + the routine's defaults untouched), delete-with-confirmation scoping (cancel writes nothing), non-chronological bodyweight entry with correct latest/previous/difference + edit/delete recalculation, Home summaries + tap-through navigation, unfinished workout absent from History yet resumable — 0 fatal exceptions. Emulators shut down after. Release build NOT RUN (Task 8 gate). | ``44eacc1`` (Task 5; hash recorded in this follow-up docs commit) | Findings recorded in `ARCHITECTURE.md` §7.7/§19: unchanged v1 schema; history summary projections; `saveCompletedSession` frozen-identity edit boundary; History-tab edit route; FK/CASCADE deletion scoping; timestamp-ordered bodyweight analytics; `java.util.Calendar` local↔UTC with tested DST rules; real Home. Four decision-log entries added in §27. KI-10 resolved; KI-6/KI-8/KI-9 unchanged. Prompt `.md` files left untracked per user instruction. |
| 2026-12-07 | **Task 5 corrective pass — flush historical edits before exit** (per the Task 5 corrective-pass authorization delivered in-session; completed 2026-12-07 19:37 UTC = 11:37 US Pacific; Task 5 only — Task 6 NOT started) | Historical-edit data-loss defect confirmed against `e16736a` and fixed on the unchanged version-1 schema (no migration, `app/schemas` untouched): Done/Back exits from the completed-session editor popped the route immediately while 450 ms debounced commits were pending, and the cleared ViewModel silently discarded the last edits (the finish flow's flush existed but completed sessions never used it; the system/gesture back was a second unguarded route). The new `ActiveWorkoutViewModel.requestExit` gate validates every buffer with the finish flow's own rules, cancels pending debounce jobs, flushes every buffer through the existing `flushAllBuffers` under `writeMutex` (completed-session writes via the `saveCompletedSession` frozen-identity boundary — identity/`started_at`/`completed_at`/provenance/`created_at` stay frozen; retained rows updated in place; no set cascade), and navigates only after every write succeeds; invalid text blocks the exit with inline errors and the buffers stay on screen; a persistence failure keeps the user in the editor with the text intact (retryable, synchronous double-tap guard). Every exit route — completed-edit Done, summary Done, top-bar back, and system/gesture back (`BackHandler`) — goes through the gate; no route pops directly. `collectInvalidBuffers`/`InvalidBuffer` extracted as top-level pure internal functions (`MAX_RIR` → `NumericInput.kt`) for JVM testability. 13 new tests (`ExitValidationTest` 7 + `Task5CorrectiveUiTest` 6). | `./gradlew testDebugUnitTest` ✅ **77/77** (+ `ExitValidationTest` 7); `./gradlew lintDebug` ✅ 0 errors (2 known intentional informational notes); `./gradlew connectedDebugAndroidTest` ✅ **119/119 on EACH of liftlog_api24 (7.0) and liftlog_api31 (12)** (final sources; first run 118/119 — the system-back test's `KEYCODE_BACK` injection was consumed by the field IME on both emulators, re-routed through the `OnBackPressedDispatcher` per §23.1, then green) — Task 2/3/4/5 suites unchanged + `Task5CorrectiveUiTest` (6). adb-driven production smoke on both emulators ✅ (fresh installs): weight/reps/notes edits followed immediately by Done, top-bar Back, and system Back persisted with identity/timestamps/provenance unchanged; invalid weight blocked the exit with the inline error and buffer retained, correction unblocked with the corrected value stored; force-stop/relaunch reloaded every edited value — 0 fatal exceptions. Emulators shut down after. Release build NOT RUN (Task 8 gate). | ``e95a599`` (corrective implementation; hash recorded in this follow-up docs commit) | Findings recorded in `ARCHITECTURE.md` §7.8/§19; full record in §23.1; two decision-log entries added in §27. KI-6/KI-8/KI-9 unchanged; KI-10 remains resolved. Prompt `.md` files left untracked per user instruction. |
| 2026-12-08 | **Task 5 corrective follow-up — prevent edits during the exit flush** (per the Task 5 corrective-follow-up authorization delivered in-session; completed 2026-12-08 00:09 UTC = 2026-12-07 16:09 US Pacific; Task 5 only — Task 6 NOT started) | Mid-flush-edit race confirmed against `e95a599` and fixed on the unchanged version-1 schema (no migration, `app/schemas` untouched): the editor stayed interactive while `requestExit`'s flush was in flight, so an edit landing mid-flight scheduled a new 450 ms debounce job that the flush-then-navigate sequence cancelled when the route popped and cleared the ViewModel — silently discarding that last keystroke. The fix locks the editor by state in two layers: the screen derives `editable = !state.isExiting` and disables every editor control (exit routes stay enabled — re-entry is idempotent), and the ViewModel guards all 24 input/mutation callbacks (`isEditorLocked`) plus `finish()` as a second line of defense; a failed flush still restores editability with the entered text intact. New deterministic test seams: `lockWriteMutexForTesting()`/`unlockWriteMutexForTesting()` (tryLock; kotlinx Mutex has no thread affinity) hold the flush suspended mid-flight, and a debug-only host activity (`app/src/debug`) gives the Compose rule a clean window. 3 new instrumentation tests. A confirmed snackbar defect — the consume-then-show `LaunchedEffect` cancels the suspended `showSnackbar` (material3 removes it within ~1 frame), making save-error/one-shot messages effectively invisible — is recorded as **KI-11** and deliberately **not fixed** (outside the authorized scope). | `./gradlew testDebugUnitTest` ✅ **77/77** (unchanged); `./gradlew lintDebug` ✅ 0 errors (2 known intentional informational notes); `./gradlew connectedDebugAndroidTest` ✅ **122/122 on EACH of liftlog_api24 (7.0) and liftlog_api31 (12)** (final sources) — Task 2/3/4/5 suites unchanged + `Task5CorrectiveUiTest` (6) + `Task5ExitLockUiTest` (2) + `Task5ExitLockViewModelTest` (1). adb-driven production smoke on both emulators ✅ (fresh installs): weight/reps typed and **Back tapped immediately** → flushed and offered for resume; resume showed the typed values in **enabled** fields (no lock leak); completed-session weight edited and **Done tapped immediately** → persisted with frozen timestamps; force-stop/relaunch reloaded the corrected weight — 0 fatal exceptions. Emulators shut down after. Release build NOT RUN (Task 8 gate). | ``d09b878`` (corrective follow-up implementation; hash recorded in this follow-up docs commit) | Findings recorded in `ARCHITECTURE.md` §7.9/§19; full record in §23.2; two decision-log entries added in §27; new KI-11 (open, pending user decision). KI-6/KI-8/KI-9 unchanged; KI-10 remains resolved. Prompt `.md` files left untracked per user instruction. |
| 2026-12-08 | **Task 5 final polish — transient overlays dismissed at the exit boundary; KI-11 resolved** (per the Task 5 final-polish authorization delivered in-session; completed 2026-12-08 22:35 UTC = 14:35 US Pacific; Task 5 only — Task 6 NOT started) | Two authorized fixes on the unchanged version-1 schema (no migration, `app/schemas` untouched). **(1)** The exercise picker, set-details sheet, and remove-exercise/remove-set confirmations — local screen state the exit gate never closed — are now dismissed the moment `state.isExiting` becomes true, so no overlay survives the exit gate into the flush/route-pop. **(2) KI-11 resolved:** the workout screen's one-shot messages moved off the consume-before-display `UiState` latch (which cancelled the suspended `showSnackbar` on consume, making save errors/confirmations effectively invisible) to a buffered event channel — `ActiveWorkoutViewModel` owns `Channel<String>(Channel.UNLIMITED)` exposed as `receiveAsFlow()`, every message site emits through a private `trySend`, and ONE screen-level collector presents them in order; the `message`/`saveErrorMessage` fields and their consume functions are removed, and the channel is cancelled in `onCleared` (no stale replay after navigation). The §23.1/§23.2 exit-flush gate is unchanged; `TrainViewModel`'s separate message pattern was not in scope. 9 new instrumentation tests (`Task5SnackbarUiTest` 4 + `Task5OverlayExitUiTest` 5); a recorded test-harness finding — an on-screen snackbar intercepts Compose test click dispatch even for enabled buttons — led to four pre-existing tests being corrected with an `awaitCondition` wait-until-snackbar-absent pattern (production unaffected). | `./gradlew testDebugUnitTest` ✅ **77/77**; `./gradlew lintDebug` ✅ 0 errors (2 known intentional informational notes); `./gradlew connectedDebugAndroidTest` ✅ **131/131 on EACH of liftlog_api24 (7.0) and liftlog_api31 (12)** (fresh cold-booted emulators, final sources) — all pre-existing suites (4 corrected with the snackbar-absent pattern) + `Task5SnackbarUiTest` (4) + `Task5OverlayExitUiTest` (5). adb-driven production smoke on both emulators ✅ (fresh installs, 15/15 checks each): an invalid weight blocked the exit with BOTH the KI-11 snackbar and the inline error visible in production; the corrected value persisted through resume; finish showed the "Workout finished" snackbar with the honest summary — 0 fatal exceptions. (A first-run smoke failure was traced to a script bug — an exercise added to an empty workout has 0 sets, so the invalid text went into the notes fields and the gate correctly allowed the exit — not an app defect.) Emulators shut down after. Release build NOT RUN (Task 8 gate). | ``75db76a`` (final-polish implementation; hash recorded in this follow-up docs commit) | Findings recorded in `ARCHITECTURE.md` §7.10/§19; full record in §23.3; three decision-log entries added in §27; **KI-11 RESOLVED**. KI-6/KI-8/KI-9 unchanged; KI-10 remains resolved. Prompt `.md` files left untracked per user instruction. |
| 2026-12-09 | **Task 5 final corrective pass — lifecycle-aware snackbar event stream** (per the Task 5 final corrective-pass authorization delivered in-session; completed 2026-12-09 01:37 UTC = 2026-12-08 17:37 US Pacific; Task 5 only — Task 6 NOT started) | The KI-11 fix's `Channel<String>(Channel.UNLIMITED)` outlived the screen: the single NavHost keeps the workout destination's ViewModel on the back stack when the user switches tabs, and messages emitted in that window stayed buffered in the channel (nothing collecting) and resurfaced on return. Fixed on the unchanged version-1 schema (no migration, `app/schemas` untouched): the stream is now a `MutableSharedFlow(replay = 0, extraBufferCapacity = 8, BufferOverflow.SUSPEND)` exposed as a Flow — with no active subscriber an emission is not retained, so events emitted while the screen is inactive are discarded for good; delivery is suspending `emit()` (never `tryEmit`), launched in `viewModelScope` where the caller is a plain UI callback (`finish`/`requestExit` gate paths); `ActiveWorkoutScreen` collects inside `repeatOnLifecycle(Lifecycle.State.STARTED)` via the existing `LocalLifecycleOwner` — collection stops below STARTED (an in-flight presentation is cancelled with it) and resumes on return, retaining the single screen-level collector and single snackbar host. The `hasPendingSnackbarEvent()` seam, the `onCleared()` channel cleanup, and the experimental opt-in are removed; inline validation, the exit-flush gate, editor locking, overlay dismissal, and navigation are unchanged. 4 new instrumentation tests (`Task5SnackbarLifecycleTest`: discard while inactive, ordered buffering under a busy collector, over-capacity burst backpressure, lifecycle stop/resume with no replay — tests A/B on `Dispatchers.Main` collectors, test C driving a real `LifecycleRegistry` RESUMED → CREATED → RESUMED and asserting actual presentation) + `Task5ExitLockViewModelTest` updated for the removed seam; requirement D stays covered by the existing suites. | `./gradlew testDebugUnitTest` ✅ **77/77**; `./gradlew lintDebug` ✅ 0 errors (2 known intentional informational notes); `./gradlew connectedDebugAndroidTest` ✅ **135/135 on EACH of liftlog_api24 (7.0) and liftlog_api31 (12)** (final sources) — all pre-existing suites + `Task5SnackbarLifecycleTest` (4). adb-driven production smoke on both emulators ✅ (fresh installs, 8/8 checks each): invalid weight marked inline and Back blocked with the gate snackbar while the user stayed in the editor; the corrected value flushed on exit and survived resume; the stale-message guard — finish + tab-switch with no dump in between, then BACK return after an 8 s settle — showed the summary header but NO resurfaced transient snackbar (occurrence-count comparison); clean finish with summary; 0 fatal exceptions. (Three smoke-script bugs fixed during the run — snackbar polling cadence vs the ~4 s display window, below-fold scroll helpers, viewport constraints — not app defects.) Schema confirmed unchanged. Emulators shut down after. Release build NOT RUN (Task 8 gate). | ``2886a39`` (corrective implementation; hash recorded in this follow-up docs commit) | Findings recorded in `ARCHITECTURE.md` §7.10 (supersession notes)/§7.11/§19; full record in §23.4; two decision-log entries added in §27. **KI-11 remains resolved (hardened)**. KI-6/KI-8/KI-9 unchanged; KI-10 remains resolved. Prompt `.md` files left untracked per user instruction; Android Studio-generated tooling edits (`gradle.properties`, `settings.gradle.kts`) excluded from both commits. |
| 2026-12-09 | **Task 6 — Analytics and charts** (per the Task 6 authorization delivered in-session; completed 2026-12-09 06:30 UTC = 2026-12-08 23:30 US Pacific; Task 6 only — Tasks 7–8 NOT started) | Exercise progression + bodyweight charts, records, estimated 1RM, date filters, and the kg/lb preference implemented on the unchanged version-1 schema (no migration, `app/schemas` untouched): pure `ChartAggregator` (exact-pair rep-range buckets with an explicit Unspecified series, local-day grouping, max-weight values, deterministic tie representative + tie count, stable legend order), pure `RecordsAnalyzer` (PR per bucket + per actual-reps variant, labelled Epley 1RM estimates, recalculated on demand — no persisted PR table), `DateRangeFilter` (calendar-correct 1M/3M/6M/1Y/ALL from one captured reference instant), read-only `AnalyticsDao`/`RoomAnalyticsRepository` SQL-boundary projections, the exercise-progression screen (picker, Vico multi-series chart, always-visible text legend with toggles surviving the all-hidden state, text tooltip mirror, records card), and the bodyweight chart (irregular timestamps, independent filter, full-dataset latest/previous/difference, period change; the optional 7-day rolling average deliberately deferred). **KI-8 RESOLVED:** persisted kg/lb DataStore preference (default KG), a real Settings control, and one shared tested conversion applied at UI boundaries only — canonical kg storage unchanged. Three defects found and fixed: the Vico `CartesianChartModelProducer` contract violation, suspend DB reads inside `MutableStateFlow.update` in `ActiveWorkoutViewModel.load`, and the un-cleared manually constructed ViewModels in five Task 5 UI test classes (orphaned coroutines poisoned later test classes). | `./gradlew assembleDebug` ✅ BUILD SUCCESSFUL; `./gradlew testDebugUnitTest` ✅ **127/127** (+ ChartAggregatorTest, RecordsAnalyzerTest, DateRangeFilterTest, WeightUnitsTest, ExerciseProgressTooltipTest, extended BodyweightAnalyticsTest/NumericInputTest); `./gradlew lintDebug` ✅ 0 errors (2 known intentional informational notes); `./gradlew connectedDebugAndroidTest` ✅ **150/150 on EACH of liftlog_api24 (7.0) and liftlog_api31 (12)** (final sources) — all pre-existing suites + `AnalyticsTask6Test` (7) + `AnalyticsPerformanceTest` (1: 1,200-session synthetic history) + `Task6UiTest` (7). adb-driven production smoke on both emulators ✅ (fresh installs): workout → completed set → progression chart + record + labelled 1RM; all five date filters; bodyweight save → chart → filters; Settings kg → lb → kg with the stored kilogram value unchanged (82.5 kg ↔ 181.9 lb display); History in the selected unit; 0 fatal exceptions. Release build NOT RUN (Task 8 gate). | ``cda402a`` (Task 6 implementation; hash recorded in this follow-up docs commit) | Findings recorded in `ARCHITECTURE.md` §7.12/§19; full record in §24.1; seven decision-log entries added in §27. **KI-8 RESOLVED**; KI-6/KI-9 unchanged; KI-10/KI-11 remain resolved. Prompt `.md` files left untracked per user instruction; Android Studio-generated tooling edits (`gradle.properties`, `settings.gradle.kts`) excluded from both commits. |
| 2026-12-10 | **Timed-exercise planning update (documentation-only; Task 7 PLANNED; baseline `5a0956c`, Task 6 accepted)** | KI-9 resolution proposed as the dedicated Task 7 milestone (§24A) + `ARCHITECTURE.md` §20 (PROPOSED): a `measurement_mode` dimension (`REPS`/`DURATION`/`REPS_AND_DURATION`) decoupled from load handling; first-class duration columns on `exercises`/`routine_exercises`/`set_entries`; additive Room v1 → v2 migration preserving every existing record's meaning; set rows self-describing via populated channel + copied targets so later exercise-config edits never reinterpret history; duration analytics mirroring the Task 6 rules per channel (never mixed; no 1RM for duration-only); `.fitlog` payload-schema `liftlog-backup-v2` compatibility policy (container/crypto unchanged; v1 reads as NULL/`REPS`) for Task 8. Task sequence renumbered: 7 = timed exercises, 8 = backup/restore/security/exports, 9 = final QA. Open owner decisions D-T7-1…D-T7-6 recorded in §28. Product-requirement sections (§6.2, §7.2, §8.4, §9.2, §10, §11.2) updated to describe the PROPOSED model; README feature/roadmap notes updated. **No application code, entity, DAO, repository, schema export, test, Gradle, or UI file changed; schema remains version 1; KI-9 remains OPEN until Task 7 ships.** | Documentation-only task — no build/test run required (NOT RUN: no code changed); Task 6 acceptance record (§24.1) untouched | (this docs commit; hash recorded in the session report) | Authorization: documentation-only planning, stop after report; Task 7 implementation awaits owner approval + ChatGPT source/design review. Pre-existing uncommitted files (`gradle.properties`, `settings.gradle.kts`, prompt `.md` files, `screenshots/`, `gradle/gradle-daemon-jvm.properties`) preserved and left untracked/unstaged as before. |
| 2026-12-10 | **Task 7 architecture-review corrections (documentation-only correction pass; baseline `d3acff4`, Task 6 accepted; Task 7 implementation NOT authorized)** | Both review findings corrected in the PROPOSAL only (§24A + `ARCHITECTURE.md` §20 + README wording): **(Finding 1)** load handling and measurement behavior separated into three independent dimensions — `measurement_mode`, a new `load_mode` (`EXTERNAL_WEIGHT`/`BODYWEIGHT_PLUS_LOAD`/`BODYWEIGHT_ONLY`/`NO_EXTERNAL_LOAD`), and the existing `weight_convention`; `exercise_type` deprecated as a legacy classification (retained, never rewritten, every value mapped in the §24A.3 table; frozen legacy-alias shim for new rows; rejected alternatives F1–F3 documented). **(Finding 2)** `session_exercises.measurement_mode` snapshot freezes the governing mode per session exercise at creation (never updated by library edits; backfilled including `DURATION` for existing TIMED-catalog sessions), with the new-vs-historical validation split and full scenario coverage in §24A.5. Migration recalculated: **10 `ALTER TABLE` columns + 3 backfill UPDATEs** with `MigrationTestHelper` fixtures specified; actual-duration 1…86 400 s band documented as an engineering limit with existing inline-error/exit-block surfacing; duration analytics explicitly routed by stored channel only. Task-sequence wording made consistently "proposed — awaits product-owner approval" (D-T7-6). D-T7-1 updated to cover the corrected model and remains **OPEN**; D-T7-6 remains **OPEN**; KI-9 remains **OPEN**; Task 6 completion/acceptance record untouched. | Documentation-only task — no build/test run required (NOT RUN: no code changed); no schema/entity/DAO/test/Gradle/UI file touched; `app/schemas` untouched (schema remains version 1) | (this docs commit; hash recorded in the session report) | Authorization: one documentation-only correction pass, stop after report. Pre-existing uncommitted files (`gradle.properties`, `settings.gradle.kts`, prompt `.md` files, `screenshots/`, `gradle/gradle-daemon-jvm.properties`) preserved and left untracked/unstaged as before. |
| 2026-12-10 | **Task 7 final historical load-configuration snapshot review (documentation-only correction; baseline `acd5539`, Task 6 accepted; Task 7 implementation NOT authorized)** | The proposal's session snapshot extended from `measurement_mode` alone to **all three** governing configuration fields in `session_exercises` — `measurement_mode`, `load_mode`, and `weight_convention` — each copied at session-exercise creation and never updated afterwards (§24A.5). The snapshots now govern: validation of new sets and historical edits, whether external weight is permitted, interpretation of historical weight values and their convention, resuming unfinished sessions, and historical configuration display. The current exercise configuration applies only to newly created session exercises; routine templates still resolve current configuration when a new workout is started; the `REPS_AND_DURATION` per-set channel rules stay keyed on the measurement snapshot alone (dimensions not conflated). Migration recalculated: **12 `ALTER TABLE` operations + 5 backfill UPDATEs** (§24A.4) — the three snapshot backfills run after the exercise-level backfills and existing sessions containing all five legacy `ExerciseType` values retain their original configuration; `MigrationTestHelper` fixtures and assertions updated accordingly. Validation/analytics sections explicitly distinguish current exercise configuration (future sessions), session-exercise snapshots (existing session behavior), and per-set stored values (analytics/historical records); changing an exercise's load mode or weight convention provably cannot change the interpretation of an existing session's weight values. D-T7-1, D-T7-6, and KI-9 remain **OPEN**; the proposal remains **PROPOSED**; Task 6 completion/acceptance record untouched. | Documentation-only task — no build/test run required (NOT RUN: no code changed); no schema/entity/DAO/test/Gradle/UI file touched; `app/schemas` untouched (schema remains version 1) | (this docs commit; hash recorded in the session report) | Authorization: one documentation-only correction pass, stop for product-owner review; Task 7 implementation and Tasks 8/9 NOT authorized. Pre-existing uncommitted files (`gradle.properties`, `settings.gradle.kts`, prompt `.md` files, `screenshots/`, `gradle/gradle-daemon-jvm.properties`) preserved and left untracked/unstaged as before. |
| 2026-12-10 | **Task 7 product decisions recorded (documentation-only; baseline `16f3e12`, Task 6 accepted; Task 7 implementation NOT authorized)** | Decisions **D-T7-1** (corrected measurement model, §24A.3), **D-T7-2** (all three measurement modes incl. the `REPS_AND_DURATION` per-set channel-selection UI), **D-T7-3 (DEFER** — no stopwatch in Task 7; numeric entry + steppers), **D-T7-4** (built-ins stay frozen; `TIMED` built-ins become duration-loggable via the migration mapping), and **D-T7-6** (milestone sequence 7 → 8 → 9, sequence only) **APPROVED** and recorded in §27/§28; **D-T7-5 explicitly remains OPEN** (a Task 8 decision, to be reviewed when Task 8 is considered for authorization). KI-9's proposed resolution is approved for implementation, but **KI-9 remains OPEN until Task 7 is implemented and verified**. Task 7 prerequisites/scope (§24A), the §17 dashboard/milestone table, `ARCHITECTURE.md` §20, and README feature/roadmap notes aligned to the approved statuses; earlier decision-log and task records preserved unrewritten; Task 6 acceptance record (§24.1) untouched. **No application code, entity, DAO, repository, schema export, test, Gradle, or UI file changed; schema remains version 1; Tasks 8/9 NOT authorized.** | Documentation-only task — no build/test run required (NOT RUN: no code changed) | (this docs commit; hash recorded in the session report) | Authorization: documentation-only decision recording; stop after report; Task 7 implementation and Tasks 8/9 remain unauthorized. Pre-existing uncommitted files (`gradle.properties`, `settings.gradle.kts`, prompt `.md` files, `screenshots/`, `gradle/gradle-daemon-jvm.properties`) preserved and left untracked/unstaged as before. |

| 2026-12-10 | **Task 7 IMPLEMENTED AND VERIFIED — timed exercise support shipped as a single focused milestone (authorized in-session 2026-12-10; baseline `79fb737`; implementation commits `891154a` data model/migration/validation, `eb6c8aa` duration analytics/records, `1f8b661` routine defaults + history display, `3797998` verification suites; docs commit follows).** The approved §24A design implemented exactly: `MeasurementMode`/`LoadMode` enums + `exercise_type` as a deprecated never-rewritten legacy classification (frozen legacy-alias shim for new saves); additive Room v1 → v2 migration (12 `ALTER TABLE` + 5 backfill `UPDATE`s; CASE without `ELSE` fails loudly on unexpected legacy values; no destructive fallback) with `2.json` committed; immutable `session_exercises` snapshots (`measurement_mode`/`load_mode`/`weight_convention`) copied at creation on every start/add path and used for new-set validation, historical editing, external-weight permission, weight interpretation, resume, and display; first-class duration columns (integer seconds, 1…86 400 s band, all-or-nothing targets, never seconds-in-`actual_reps`, no synthesized values for v1 rows); workout logging UI for all three modes (numeric entry + ±5 s steppers, targets sheet, previous performance, channel-honest captions, no stopwatch — D-T7-3); routine-editor duration defaults; history duration display; channel-separated duration analytics (`DurationChartAggregator`/`DurationRecordsAnalyzer`, separate DAO projection, no channel mixing, no 1RM from durations) with Task 6 features preserved; **KI-9 RESOLVED**; D-T7-5 stays OPEN and the Task 8 serialization handoff is documented (not implemented) in §24A.8. | `./gradlew testDebugUnitTest` ✅ **148/148**; `./gradlew lintDebug` ✅ 0 errors; `./gradlew assembleDebug` ✅ BUILD SUCCESSFUL; `./gradlew connectedDebugAndroidTest` ✅ **186/186 on EACH of liftlog_api24 (7.0) and liftlog_api31 (12)** (final sources) — all pre-existing suites (fixture-construction updates only, assertions untouched) + `SchemaMigrationTest` (2) + `Task7WorkoutTest` (11) + `Task7UiTest` (3) + the v2 schema-contract column test. adb-driven production smoke on both emulators ✅ (fresh installs, **11/11 checks each**): catalog Plank logs 38 s typed + stepper → 43 s; no reps field on a DURATION set; finish/summary; duration progression + longest-duration records; History detail shows 43 s; the editor offers independent Load-handling + Measures pickers; 0 fatal exceptions. Release build NOT RUN (Task 9 gate). | `891154a`, `eb6c8aa`, `1f8b661`, `3797998` (implementation; this docs commit follows) | Task 7 scope only — Tasks 8/9 NOT authorized. Pre-existing uncommitted files (`gradle.properties`, `settings.gradle.kts`, prompt `.md` files, `screenshots/`, `gradle/gradle-daemon-jvm.properties`) preserved and left untracked/unstaged. Limitations recorded in the session report (no dedicated UI force-stop test for typed duration buffers; API 24 viewport/snackbar test-harness notes in the test files). |

| 2026-12-10 | **Task 8 planning/design pass (documentation-only; baseline `4ebaaec`; Task 7 accepted; NO implementation)** | Complete Task 8 implementation specification prepared for owner review: plan §25 expanded into the decision-ready contract (exact scope/exclusions/risks/test matrix/acceptance criteria); `ARCHITECTURE.md` finalized for §10–§15 — corrected container header layout (**42 bytes**, was an arithmetic "40" — no `.fitlog` ever shipped, D-T8-3 ratification pending), corrected **v1→v2 payload upgrade to the shipped `MIGRATION_1_2` per-`exerciseType` mapping (TIMED → DURATION with NULL durations** — the earlier blanket-REPS wording contradicted the shipped migration), complete v2 payload field spec (Task 7 fields + frozen snapshots; ms-precision ISO-8601 timestamps; strict decoding), reader/writer version matrix (container vs payload versions kept distinct), staged writer/reader pipelines with verify-before-success and temp-file cleanup, full-restore + merge semantics (per-record UUID resolution proven safe; single-active-workout invariant preserved), six-file CSV + JSON export column specs including duration and snapshot columns, app-lock implementation spec (§10.1), threat/abuse table (§15.1), Android backup/D2D policy re-verified against the official Auto Backup guide (2026-12-10). Research: `bcprov-jdk15to18:1.87` artifact-verified from Maven Central (bytecode major 49; Argon2id API confirmed; memory-ceiling property confirmed — BC does NOT enforce iteration/parallelism ceilings in 1.87, §11.6 corrected); `androidx.biometric:1.4.0` re-checked as latest stable (Google Maven, 2026-12-02). Neither dependency is in `libs.versions.toml` yet — both are Task 8 deliverables. **D-T7-5 PROPOSED/decision-ready (Option A recommended); D-T8-1/D-T8-2/D-T8-3 opened (§28); Task 8 implementation NOT authorized; Task 9 remains unauthorized.** | Documentation-only task — no build/test run required (NOT RUN: no code changed); no schema/entity/DAO/test/Gradle/manifest/UI file touched | (this docs commit; hash recorded in the session report) | Authorization: documentation-only planning; stop after report and wait for technical review + explicit product-owner approval. Pre-existing uncommitted files (`gradle.properties`, `settings.gradle.kts`, prompt `.md` files, `screenshots/`, `gradle/gradle-daemon-jvm.properties`) preserved and left untracked/unstaged as before. |
| 2026-12-10 | **Task 8 design-correction pass (documentation-only; baseline `f1a61c4`; Task 7 accepted; NO implementation)** | Five reviewed corrections applied to the Task 8 design (details in the §27 entry above): legacy v1 payload compatibility analysis + Option A′ recommendation (§11.2.2.1; D-T7-5 known limitation); bounded-memory writer/reader pipelines + 64 MiB byte-counted import ceiling + stale-stage sweep (§11.3/§11.4); graph-aware merge semantics with exact-snapshot preservation and single-active-workout validation (§11.4.2); seventh CSV export `liftlog_session_exercises.csv` + coverage review (§12); Bouncy Castle `max_memory_exp` corrected 21→18 (2 GiB→256 MiB, artifact-verified from `bcprov-jdk15to18-1.87-sources.jar`, §11.6); JSON member-order clarification (§11.2.1/§11.2.3); D-T8-1 code-point counting clarification (§28). Compatibility/memory/merge/CSV test matrices and Task 8 risks/acceptance criteria updated (§25.4–§25.7) | Documentation-only task — no build/test run required (NOT RUN: no code changed); no schema/entity/DAO/test/Gradle/manifest/XML/UI file touched | (this docs commit; hash recorded in the session report) | Authorization: documentation-only correction pass; stop after report and wait for ChatGPT's review + explicit product-owner decisions. Pre-existing uncommitted files (`gradle.properties`, `settings.gradle.kts`, prompt `.md` files, `screenshots/`, `gradle/gradle-daemon-jvm.properties`) preserved and left untracked/unstaged as before. |
| 2026-12-10 | **Task 8 design-correction FOLLOW-UP (documentation-only; baseline `c5d99ea`; Task 7 accepted; NO implementation)** | Six reviewed findings resolved before owner decisions: (1) **v2 backup round-trip contradiction closed** — the shipped `MIGRATION_1_2` produces L1/L2 anomaly rows in live v2 databases and the Task 8 writer serializes them verbatim (no transformation/filtering specified), so a strict-v2 reader would reject the app's own backups; the recommended **Option A** now allows the exact enumerated L1/L2 shapes in **BOTH payload versions** (verbatim + disclosure counts; everything else rejects in both, incl. `actualReps` under a DURATION snapshot); Option B (user-confirmed normalization) and Option C (provenance marker / schema change — investigated, not introduced) documented in `ARCHITECTURE.md` §11.2.2.1; D-T7-5 recommendation updated (§28) and remains OPEN/PROPOSED; seven mandatory round-trip regression scenarios added (`ARCHITECTURE.md` §11.4.4; §25.5/§25.6 here). (2) **Bounded import plan contradiction resolved** — multi-pass replay of the authenticated stage file with disk-backed index + decision log (`ARCHITECTURE.md` §11.4.3); heap bounded per phase; 64 MiB ceiling explicitly PROVISIONAL pending the API 24 near-limit heap gate. (3) **Stage-file concurrency** — application-wide backup/restore operation mutex acquired before the stale-stage sweep; fail-fast concurrent requests; cleanup/process-death semantics and tests (`ARCHITECTURE.md` §11.3). (4) **Writer mutex claim audited and corrected** — the only mutex is `ActiveWorkoutViewModel.writeMutex` (UI-scoped; no repository/DAO path shares it); the single consistent SQLite read transaction is the entire snapshot guarantee; no mutex is held for the export (`ARCHITECTURE.md` §11.3). (5) **Full-restore preference semantics** — applied after the DB commit, honest partial-failure reporting, no cross-store atomicity claim (`ARCHITECTURE.md` §11.4.1). (6) **Current-status corrections** — `ARCHITECTURE.md` §0/§5.4/§17/§20.3, plan §24A.4/§24A.9/§24A.10, and README (`LiftLogDatabase` v1 → v2) now state Task 7 implemented/accepted and schema version 2; historical planning/session records left unrewritten | Documentation-only task — no build/test run required (NOT RUN: no code changed); no schema/entity/DAO/test/Gradle/dependency/manifest/XML/UI file touched; no product-owner decision approved by this pass | (this docs commit; hash recorded in the session report) | Authorization: documentation-only correction + verification; Task 8 and Task 9 implementation NOT authorized; stop after report and await ChatGPT's source review + explicit product-owner decisions. Pre-existing uncommitted files (`gradle.properties`, `settings.gradle.kts`, prompt `.md` files, `screenshots/`, `gradle/gradle-daemon-jvm.properties`) preserved and left untracked/unstaged as before. |
| 2026-12-10 | **Task 8 design-correction FINAL pass (documentation-only; baseline `18830a5`; Task 7 accepted; NO implementation)** | Six remaining reviewed findings resolved before owner decisions: (1) **merge concurrency** — Pass C computes the merge plan against ONE internally consistent local snapshot (ONE Room read transaction) and records an expected-local-state baseline in the disk-backed plan (per-relevant-row 8-byte SHA-256 content fingerprints, ordered per-group local-child UUID lists, global counters — `updatedAt` alone explicitly not relied on); Pass D re-verifies the baseline and re-validates the merged graph inside its one Room write transaction before the first mutation, aborting with zero writes and the typed message "Your workout data changed while reviewing this import. Please review the import again." on any relevant change; no write lock across the confirmation dialog; six stale-plan test scenarios + control added (`ARCHITECTURE.md` §11.4.2/§11.4.3/§11.4.4). (2) **strictly bounded heap** — parent groups process as O(1)-heap streaming state machines over two exact disk-backed index layouts (I1 `(typeTag, uuid)`; I2 `(typeTag, parentKey, orderOrdinal, uuid)`) with a fixed-4 MiB-budget external merge sort; large session subtrees/set collections/routine slot groups never materialize in heap; conflict lists, batch choices, and the finalized decision log are disk-backed; temp-storage precheck recomputed (3× WITHDRAWN → ≥ 8 × P + 16 MiB; worst case ≈ 7.8 × P); 64 MiB ceiling stays PROVISIONAL pending the API 24 measurement; large-parent-group heap test mandated. (3) **L1 allowlist tightened** — frozen built-in TIMED provenance conditions required (DURATION/`NO_EXTERNAL_LOAD`/`NONE` snapshot triple; `isCustom = false` + legacy `exerciseType = TIMED` + fixed catalog UUID; valid rep range); rep targets on any other DURATION exercise rejected; `actualReps` under DURATION still rejected; L1 provenance tests added. (4) **L2 limitation explicit** — no migration marker exists; any structurally valid L2 record may be an unverifiable third-party record; disclosure wording corrected (legacy-compatible anomaly, never definitely-migrated); D-T7-5 decision statement updated to require owner acknowledgment. (5) **DataStore atomicity** — the three portable preferences apply in ONE DataStore `edit { }` update (all three together or none), atomic within DataStore but not with the Room transaction; five preference tests added. (6) **stale migration comment fixed** — §24A.4 SQL block now reads IMPLEMENTED AND SHIPPED; leftover proposed-wording in the §2 current-status requirement lists fixed; historical planning/session records preserved unrewritten. D-T7-5/D-T8-1/D-T8-2/D-T8-3 remain **OPEN — PROPOSED — AWAITING PRODUCT OWNER APPROVAL**; no decision approved by this pass | Documentation-only task — no build/test run required (NOT RUN: no code changed); no schema/entity/DAO/test/Gradle/dependency/manifest/XML/UI file touched | (this docs commit; hash recorded in the session report) | Authorization: documentation-only correction pass; Task 8 and Task 9 implementation NOT authorized; stop after report and await ChatGPT's source review + explicit product-owner decisions. Pre-existing uncommitted files (`gradle.properties`, `settings.gradle.kts`, prompt `.md` files, `screenshots/`, `gradle/gradle-daemon-jvm.properties`) preserved and left untracked/unstaged as before. |
| 2026-12-10 | **Task 8 design-correction TECHNICAL CORRECTION (documentation-only; baseline `a1c7e1c`; Task 7 accepted; NO implementation)** | Two remaining reviewed findings resolved in `ARCHITECTURE.md` §11.4/§11.4.2/§11.4.3/§11.4.4/§15.1 and plan §25 + README before owner decisions: (1) **local-baseline storage bound corrected** — the FINAL pass's `8 × P + 16 MiB` precheck assumed the local-state baseline is bounded by the incoming payload size; it is not — Pass C captures local rows and ordered child identities for affected parent groups, so a small backup conflicting with a very large existing local session makes the baseline `B` arbitrarily larger than `P`; the bound is now computed phase by phase (Pass A 4.2·P; Pass B 3.0·P; Pass C 5.4·P + B; finalization 6.2·P + B global worst case; Pass D 1.8·P + B) → staging requirement `6.2 × P + B + 16 MiB`, enforced by DYNAMIC free-space checks (step-1 payload-bound floor; per-≤ 1 MiB-batch `StatFs` rechecks during Pass C with typed "insufficient storage" failure + full stage cleanup — fail-safe before the live DB is ever opened for writing; known-`B` recheck `1.8 × P + B + 16 MiB` at confirmation before Pass D); the earlier figure is explicitly NOT claimed to cover arbitrarily large local conflict groups; 64 MiB ceiling stays PROVISIONAL. (2) **expected-absent preconditions + full digest** — the stale-plan baseline records an explicit `(tableTag, uuid)` expected-absent key for EVERY incoming primary key whose decision relies on local absence (all seven entity types planned for insertion, plus any other relied-upon absence; global row counts are insufficient — a concurrent insert+delete leaves counts unchanged) and FULL 32-byte SHA-256 digests replace the 8-byte truncations (correctness over 24 bytes/row; truncation is not equivalent to full SHA-256 collision resistance); Pass D streams the expected-absent keys inside its write transaction, queries the current DB per key, and requires every key still absent BEFORE the first mutation with the same typed stale-plan message; three new stale-plan scenarios added (§11.4.4 scenarios 19–21) and scenario 11 extended to deletion. D-T7-5/D-T8-1/D-T8-2/D-T8-3 remain **OPEN — PROPOSED — AWAITING PRODUCT OWNER APPROVAL**; no decision approved by this pass | Documentation-only task — no build/test run required (NOT RUN: no code changed); no schema/entity/DAO/test/Gradle/dependency/manifest/XML/UI file touched | (this docs commit; hash recorded in the session report) | Authorization: documentation-only technical-correction pass; Task 8 and Task 9 implementation NOT authorized; stop after report and await ChatGPT's source review + explicit product-owner decisions. Pre-existing uncommitted files (`gradle.properties`, `settings.gradle.kts`, prompt `.md` files, `screenshots/`, `gradle/gradle-daemon-jvm.properties`) preserved and left untracked/unstaged as before. |
| 2026-12-10 | **Task 8 design-correction FINAL design-correction pass (documentation-only; baseline `5f22b56`; Task 7 accepted; NO implementation)** | Two reviewed findings resolved in `ARCHITECTURE.md` §11.4/§11.4.3/§11.4.4 and plan §17/§25 + README before owner decisions: (1) **P-determination / pre-staging sequencing fixed** — the "verify `6.2 × P + 16 MiB` before creating any stage file" requirement was unexecutable (no plaintext-length field in the 42-byte header; SAF sizes untrusted; `P` unmeasurable before the container is read): the SAF source is now read exactly ONCE into a private encrypted stage file (`cacheDir/liftlog_import_stage.enc`, covered by the §11.3 mutex/sweep) with the byte-counted 64 MiB ceiling and incremental per-batch free-space checks, `P` is derived exactly from the staged container length (`P = C − 58`, minimum container `42 + 16` validated first), and the P-based floor `6.2 × P + 16 MiB + C` is enforced before the decrypted stage file and every later temp file; the decrypt pass must consume exactly `C` and produce exactly `P` bytes (mismatch fails closed; encrypted stage deleted after `doFinal`); reported sizes never used; GCM authentication and all rejection behavior unchanged; the count-only reopen pass and the maximum-ceiling (~414 MiB) precheck rejected with documented reasons; the "no stage file before the P-based check" claim explicitly revised (§11.4 step 1/step 4/§11.4.3). (2) **staging storage explicitly separated from transaction-time database storage** — `6.2 × P + B + 16 MiB` relabeled the TEMPORARY STAGING-FILE storage requirement only (no bound claimed for SQLCipher/SQLite journal/WAL growth, database-page changes, or other Pass D engine storage); the `1.8 × P + B + 16 MiB` confirmation recheck covers the staging-file working set only; transaction-time storage failures roll the Pass D transaction back with the live dataset unchanged (typed error + stage cleanup) — all-or-nothing via rollback, not reservation; new §11.4.4 scenario 22 mandates a deterministic fault-injected write failure after ≥ 1 attempted mutation with before/after dataset comparison (SIMULATED failure — distinct from any real-ENOSPC test). D-T7-5/D-T8-1/D-T8-2/D-T8-3 remain **OPEN — PROPOSED — AWAITING PRODUCT OWNER APPROVAL**; no decision approved by this pass | Documentation-only task — no build/test run required (NOT RUN: no code changed); no schema/entity/DAO/test/Gradle/dependency/manifest/XML/UI file touched | (this docs commit; hash recorded in the session report) | Authorization: documentation-only final design-correction pass; Task 8 and Task 9 implementation NOT authorized; stop after report and await product-owner review. Pre-existing uncommitted files (`gradle.properties`, `settings.gradle.kts`, prompt `.md` files, `screenshots/`, `gradle/gradle-daemon-jvm.properties`) preserved and left untracked/unstaged as before. |

## 31. Final release checklist

- [ ] Product requirements implemented or explicitly deferred with user approval.
- [ ] API 24 minimum (per approved D1) verified against dependencies and manifest.
- [ ] Android 12 use tested.
- [ ] Core workout logging tested end to end.
- [ ] Rep-range chart calculations validated against known datasets.
- [ ] Bodyweight history and charts validated.
- [ ] Database encryption independently verified.
- [ ] Key lifecycle and recovery behavior documented.
- [ ] Portable backup restored on a different installation/device.
- [ ] JSON/CSV exports validated independently.
- [ ] Android backup/data-extraction behavior reviewed.
- [ ] No sensitive secrets committed or logged.
- [ ] Release build succeeds.
- [ ] README, architecture, database, backup, and security documentation complete.
- [ ] Known issues clearly disclosed.
