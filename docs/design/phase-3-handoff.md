# Phase 3 handoff

Date: 2026-06-13
For: the session that starts Phase 3. Read `docs/design/2026-06-03-architecture.md`
(approved design) and `docs/design/phase-2-progress.md` (what exists and is proven on
hardware) first; this file only adds what those do not carry.

## Where things stand

- `main` @ `github.com/tim661811/wattson` (public). Phases 0, 1, 2 merged and pushed.
  Phase 2 landed as merge commit `addc775` (branch `phase-2`, ~44 commits).
- Phase 2 is verified on Tim's real hardware (Delta 3 Plus `P351*` + Alternator Charger
  `DC01*`): both devices authenticate and stream on phone and tablet, the dashboard
  matches the returned design across steady / draining states, reconnect and
  Bluetooth-adapter-cycle recovery work, onboarding + encrypted User ID storage work.
- `./gradlew :protocol:test :core:test` is the JVM suite to keep green (`:protocol`
  golden vectors + handlers, `:core` dashboard/login/state/power-flow). `:app:assembleDebug`
  builds the sideloadable APK. BLE/Compose are verified on-device, not unit-tested.

## Phase 3 scope (design roadmap): Android Auto

The car head-unit surface, a second window onto the SAME running state, not a new app.
A `CarAppService` / `Session` / `Screen` rendering the existing `DeviceFleetStateStore`
through the Car App Library's template grid. Sideloaded in developer mode (no Play Store
in v1; that gating is a known constraint, see the design doc).

- The design is already written and committed: `docs/design/UI/android-auto.html`
  (template-constrained: a grid of at most six cells, each one icon + primary + secondary
  line). The prompt that produced it is `docs/design/ui-prompts/2026-06-03-android-auto-pane.md`.
- Hard platform limit (do not fight it): Android Auto renders fixed system templates.
  Customization is which readings show and their order, not arbitrary layout. The host
  controls type/color. The committed design already respects this.
- The car surface is read-only too (consistent with Phase 2). Controls are Phase 4.

## How to start

1. The design is approved; skip brainstorming. Write the Phase 3 implementation plan
   (`superpowers:writing-plans`), then execute it the same way Phase 2 was run
   (`superpowers:subagent-driven-development` + `parallel-subagent-implementation`,
   per-task spec + quality reviews, then `post-subagent-phase-review`).
2. Work on a `phase-3` branch off `main`. Do not commit/push without Tim's say-so for
   the merge (pushing the working branch is fine).

## Phase 3 task one (decided with Tim): toolchain refresh

Before the Android Auto work, refresh the build toolchain. Everything except the Compose
BOM is 2024-vintage and Tim flagged it. Current versions to bump:

- Kotlin 2.0.21, AGP 8.7.3, Gradle 8.10.2 (root `build.gradle.kts`, `gradle/wrapper`).
- Compose BOM is already current at 2026.05.01 (bumped during Phase 2 for the autofill
  ContentType API; it forced a `packaging { resources { excludes += ... OSGI-INF/MANIFEST.MF } }`
  block in `app/build.gradle.kts`, keep it).
- Treat this as its own reviewed task: bump, build all three modules, run both suites,
  sideload once to confirm nothing regressed, THEN start Android Auto.

## Technical context the docs do not spell out

- **Where Android Auto plugs in.** `WattsonApplication` already holds the app-scoped
  `DeviceFleetStateStore` (the L4 single source of truth). The car `Screen` collects the
  same `devices: StateFlow` and maps it through `DeviceFleetStateStore.flattenReadings(...)`,
  exactly like `DashboardScreen` does. No new state layer. The foreground `WattsonService`
  already owns BLE and survives backgrounding, which is what the car needs.
- **Reading keys are stable and namespaced** `"deviceId:readingKey"` (e.g.
  `delta-3-plus:battery_soc`, `derived:net_power`). The Auto cell list binds the same keys
  the design names. `ReadingFormat.value` / `.minutes` and the `PowerFlowClassifier`
  (CHARGING/DRAINING/STEADY) are in `:core` and should be reused for the car copy so the
  "steady at 0 W" handling and "99+ h" formatting stay consistent across surfaces.
- **Charger-mode label mapping** lives as `valueLabel.<n>` options on the dashboard's
  status tile (0 Idle / 1 Charging / 2 Battery maintenance / 3 Reverse charging). If the
  car needs the same words, lift that mapping into `:core` rather than duplicating it.
- **Car App Library dependency** is not yet in the build (`androidx.car.app:app` +
  `app-projected`). Adding it, the `AndroidManifest` `CarAppService` declaration, and the
  `automotive_app_desc.xml` is part of Phase 3. minSdk stays 33.
- **One-connection-per-device still applies.** The phone hosts BLE; Android Auto is a
  second view onto the phone's state, it does not open its own GATT. Nothing new to guard,
  but do not introduce a second scan/connect path from the car service.

## Known follow-ups carried from Phase 2 (with triggers)

From `phase-2-progress.md`, none blocking Phase 3:

- Drift-guard test tying `DefaultDashboardGenerator` keys to handler-emitted keys: add
  before a third device handler lands (Phase 5 Glacier).
- Handler `fromBytes`+routing preamble: lift into a shared helper when a third XOR-masked
  handler appears.
- Staleness age counter ("14s STALE" in the design): needs reading timestamps in
  `DeviceState`; currently a commented v1 omission. Android Auto may want it more than the
  phone did (a frozen car reading is dangerous), so consider adding timestamps to
  `DeviceState` as part of Phase 3 if the car design implies freshness.
- Charging-state on-device capture: Phase 2 verified steady + draining live; the CHARGING
  path (green fill, "CHARGING FROM ALTERNATOR", time-to-full) is built and design-matched
  but was assumed-good, not photographed with the alternator pushing watts. Confirm
  opportunistically.
- The few remaining manual Phase 2 checks (recents-swipe notification, 10-min background,
  official-app conflict) are confidence checks, not blockers; fold into the next on-device
  session.

## Conventions quick list (full versions in CLAUDE.md)

Real captured fixtures for protocol tests; no abbreviated names; no em-dashes in any prose
or comments; plain commit messages (personal repo, no ticket prefix); synthetic test MACs
use `AA:BB:CC:*`, synthetic User ID `1234567890123456789`; secrets (User ID, credentials,
device keys) live only on-device, encrypted, never committed; the pre-commit secret scanner
is active (`git config core.hooksPath tools/git-hooks` per clone). The visual spec of
record for every surface is `docs/design/UI/` plus the Compose palette at
`docs/design/UI/assets/compose-palette.md` and the bundled JetBrains Mono.
