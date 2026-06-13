# Phase 3 progress

Date: 2026-06-13
Branch: `phase-3` (not merged)
Status: **CODE-COMPLETE, pending the Android Auto on-device (head unit / DHU) pass**

Android Auto car surface plus the toolchain refresh and the staleness groundwork it
needed. Built task-by-task from `docs/superpowers/plans/2026-06-13-phase-3-android-auto.md`
with per-task spec and quality reviews, then a two-stage `post-subagent-phase-review`
(whole-branch cross-task pass, then a full-diff external-reviewer read). The car surface
is a second window onto the SAME `DeviceFleetStateStore`, not a new app and not a second
BLE path.

## Done, the toolchain refresh (Task 1, verified on hardware)

- AGP 8.7.3 -> 9.2.0, Gradle 8.10.2 -> 9.5.1, Kotlin 2.0.21 -> 2.3.21, compileSdk/targetSdk
  35 -> 36. minSdk stays 33, JDK 17.
- This was a real AGP 9 structural migration: the app dropped the `org.jetbrains.kotlin.android`
  plugin for AGP's built-in Kotlin, `kotlinOptions { jvmTarget }` became a top-level
  `kotlin { jvmToolchain(17) }`, and the root `buildscript` pins KGP to 2.3.21 so the app's
  built-in Kotlin compiler matches the Compose plugin (without the pin the app fails with a
  compiler-version mismatch). The `:core`/`:protocol` JVM modules still apply `kotlin("jvm")`.
- Verified live on the S24 Ultra: full onboarding, foreground service, and the dashboard
  rendering with live draining data, no regression. Both JVM suites green on the new toolchain.

## Done, the `:core` groundwork (verified on JVM)

- `ChargerMode` enum: the single source of charger-mode labels, carrying both the phone's
  `longLabel` ("Battery maintenance") and the car's `shortLabel` ("Maintenance"). Routed
  `DefaultDashboardGenerator` (its `valueLabel.<code>` options now come from the enum) and
  `DashboardScreen.chargerModeValue` through it, killing the duplicated 0-3 mapping. The
  phone's four long labels are byte-identical to before (no behavior change).
- `DeviceState.lastReadingAt` (epoch millis, null until the first reading), stamped in
  `onReadings` via an injectable clock (`DeviceFleetStateStore(now = ...)`, defaulting to
  `System::currentTimeMillis` so the app's no-arg construction is unchanged). Plus a pure
  `Staleness` helper (`STALE_THRESHOLD_MILLIS = 15_000`, `isStale`, `ageSeconds`).
- `ReadingFormat.signedWatts` ("+245 W" / "-180 W" / "0 W").
- `CarDashboard`: the pure, JVM-tested builder of the five `CarCell` descriptors (slot,
  primary, secondary, tint, isStale, isPlaceholder). ALL car content logic lives here, so the
  Android `Screen` is glue: cell selection, placeholder-vs-value, per-device staleness,
  charger short label, contextual time-to-full/empty, signed net watts, and tint. A device is
  a placeholder when absent or before its first reading; stale (keeps its last value) when not
  AUTHENTICATED or its reading age passes the threshold; so a reconnecting device with prior
  data shows its last value marked stale rather than a placeholder.

## Done, the Android Auto surface (`:app`; builds; head-unit pass pending)

- Car App Library (`androidx.car.app:app:1.7.0` + `app-projected:1.7.0`), the manifest
  `CarAppService` declaration (IOT category), `automotive_app_desc.xml`, and the
  `minCarApiLevel` / GMS car-application metadata.
- `WattsonCarAppService` (ALLOW_ALL host validator in debuggable v1; a release-hardening TODO
  marks the host-allowlist branch that is dead code in the sideloaded build), `WattsonSession`
  (reads the app-scoped store; starts the existing `WattsonService` only if `BLUETOOTH_CONNECT`
  is already granted, wrapped in `runCatching` so a denied foreground-service start cannot crash
  the car surface), and `WattsonCarScreen` (a `GridTemplate` of the five cells, re-templated on
  every state emission and on a 1 s tick so a frozen device crosses the staleness threshold
  without a new reading; tint mapped to `CarColor` best-effort; the modern `Header`/`setHeader`
  API, not the deprecated `setTitle`/`setHeaderAction`).
- Five vector drawables (battery, alternator bolt, net-flow, clock, car battery). These are
  simple monochrome glyphs and are placeholder-quality; revisit on-device if they read poorly.

## Done, the phone hero staleness (`:app`)

- The phone dashboard hero now shows a live "Ns STALE" marker when the Delta's reading freezes
  past the threshold while the link stays nominally up, consuming the new timestamps. It reuses
  the hero's existing reconnecting-frame "STALE" tag styling and `colors.warning` (no new color).
  Reconnecting takes precedence: a dropped link keeps the existing "STALE" + awaiting-link
  treatment rather than the frozen-reading counter, so no stale condition under-reports.

## Scope decisions of record

- **AC-ports cell deferred to Phase 4 (Tim, 2026-06-13).** The committed car design has six
  cells, but cell 03 (AC ports On/Off) has no backing reading: no handler parses the Delta's
  AC-inverter switch state, and adding it needs a real captured fixture plus the Phase 4 toggle.
  Phase 3 ships the FIVE cells with live data. A reviewer comparing to `android-auto.html` should
  read the missing cell as deliberate, not a bug. The design's toggle flows for cells 02/03 are
  also Phase 4.
- **Toolchain: latest AGP 9.x (Tim, 2026-06-13)**, chosen over a conservative 8.x bump.
- **Staleness added now (Tim, 2026-06-13):** timestamps on `DeviceState`, consumed on both the
  car cells and the phone hero. Threshold 15 s.
- **Car staleness copy is `" - stale"` appended to the secondary line; the phone hero uses
  `"Ns STALE"`.** Neither is in the committed car design (which draws no car staleness); both are
  Phase 3 inventions and want Tim's eye on-device.
- **`chargerModeValue` precedence is tile-option first, then `ChargerMode`, then raw number**
  (corrected from the plan's enum-first draft): a shared/imported dashboard's custom `valueLabel`
  must win over the default. Identical output for the auto-generated dashboard.
- **Tablet hero staleness is NOT wired** (phone hero only); the tablet hero is a deliberate
  follow-up to decide during the on-device pass.

## Verification

- JVM: all green. `:protocol` 46 tests, `:core` 44 tests. `:app:assembleDebug` builds clean
  (only a pre-existing `LocalLifecycleOwner` deprecation in `MainActivity`, from Phase 2).
- On-device, S24 Ultra (Task 1): onboarding, foreground service, live dashboard rendering
  with draining data, no regression on the AGP 9 toolchain.
- On-device, Tab S11 Ultra (whole-branch install smoke): the full `phase-3` HEAD installs,
  launches, runs the foreground service, and renders the bespoke tablet dashboard with live
  draining data (Delta connected, alternator absent so its cells show placeholders). Confirms
  the AGP 9 build and the new car classes/manifest do not regress the phone/tablet app.
- Whole-branch review (Stage 1): no cross-task regressions. The reading-key and `deviceId`
  cross-check between `CarDashboard` and the handlers/derived registry/generator PASSED against
  the actual emitted keys (the main "silent placeholder forever" risk).
- Full-diff review (Stage 2): converged; no Critical/Important. Two knowingly-kept trade-offs
  below.

## Still open (needs Tim's hardware / a head unit)

- **The Android Auto grid itself is not yet seen rendering.** It builds and installs, but the
  car surface needs a Desktop Head Unit (DHU) or a real head unit to render. Verify the five
  cells, order, charging vs draining tints/copy, the "Finding alternator" placeholders, and the
  "- stale" treatment on a frozen device.
- **Staleness freeze-test on both surfaces:** power off (or range-drop) a device and confirm the
  phone hero "Ns STALE" counter climbs and the car cell flips to "- stale" within ~15 s, then
  clears on resume.
- **Charging-path car cell** (green tint, "Charging", "To full") with the alternator actually
  pushing watts; only steady/draining were seen live in Phase 2.

## Known follow-ups (deliberate, with triggers)

- **Reading-key drift-guard:** the key strings now live in `CarDashboard`, `DashboardScreen`, and
  `DefaultDashboardGenerator`. Extracting a shared `ReadingKeys` (or a drift-guard test tying the
  generator's keys to handler-emitted keys) is the handoff's deferred task; add it before a third
  device handler lands (Phase 5 Glacier).
- **`WattsonCarScreen` refresh duplication:** the state-collector and the 1 s tick each rebuild
  and invalidate (two lines, twice) from intentionally different sources (live emission vs
  snapshot). Left as-is so the two triggers stay legible.
- **Release host allowlist:** replace the Car App Library sample allowlist with Wattson's real
  Android Auto host signatures before any non-debuggable build (TODO in `WattsonCarAppService`).
- **AC-ports cell + the two car toggles (alternator, AC)** are Phase 4 (control), along with the
  MessageTemplate confirm flows the design draws for cells 02/03.
- **Tablet hero staleness** if the phone-only scope grates on-device.

## Next: Phase 4 (control)

Command/ack machinery (`DeviceHandler.commands()`), the dashboard toggle rows, and the car's two
power-flow toggles with their confirm flows. The car surface and the staleness infra from this
phase are the foundation.
