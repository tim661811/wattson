# Wattson

Offline-first Android app that reads and controls EcoFlow portable-power gear directly over Bluetooth LE, on phone, tablet, and Android Auto, with no cloud at runtime. Public, Apache-2.0-licensed (same as the upstream protocol projects).

This is an unofficial project, not affiliated with or endorsed by EcoFlow.

## Status

Phases 0-2 implemented and verified on hardware. Phase 3 (Android Auto) is code-complete on the `phase-3` branch, pending the head-unit/DHU on-device pass. The approved design lives in `docs/design/2026-06-03-architecture.md` (read it first); per-phase state is in `docs/design/phase-N-progress.md`. Phase 3 added the read-only car surface (five-cell `GridTemplate` reading the same `DeviceFleetStateStore`, design at `docs/design/UI/android-auto.html`), the AGP 9.2 / Gradle 9.5.1 / Kotlin 2.3.21 toolchain refresh, and reading-staleness (timestamps on `DeviceState`, the `Staleness` helper, the phone hero "Ns STALE" marker). Next: Phase 4 (control; the dashboard designs' toggle rows and the car's two power-flow toggles belong to it).

## What it is, in one breath

The protocol is the community-reverse-engineered EcoFlow BLE "V2" protocol (`rabits/ef-ble-reverse`, `rabits/ha-ef-ble`), ported Python to Kotlin into the app. Not zero-cloud: a one-time EcoFlow login fetches the User ID, after which everything runs offline over BLE.

## Architecture (see the design doc for detail)

Five layers, one shared state, three UI surfaces (phone / tablet / Android Auto):

- L1 BLE transport (`BluetoothGatt`, device-agnostic)
- L2 protocol + crypto (ported ef-ble; highest risk; validated by golden-vector tests from real captured packets)
- L3 device-handler registry (extension point: `matches()`, `parse()->readings`, `commands()`)
- L4 foreground-service state (`StateFlow`, single source of truth)
- L5 data-driven UI from a declarative `Dashboard` = ordered `Tile`s (JSON, exportable/shareable)

Three contributor extension registries: device handlers, tile types, derived metrics. Adding any of these should be a localized change, not a core edit. This is the heart of the open-source design.

## Hard constraints (do not "fix" by violating these)

- Offline-first. No internet dependency at runtime. Cloud/remote access is an explicit non-goal.
- One BLE connection per EcoFlow device at a time (our app vs the official app; phone vs tablet). Surface this in the UI, do not work around it silently.
- Android Auto uses the Car App Library (template-based). Arbitrary custom dashboards are impossible there; customization is limited to which readings show and their order. Full custom dashboards are phone/tablet only.

## Conventions

- Secrets hygiene: the User ID, EcoFlow credentials, and device keys live only on-device, encrypted. Never commit them. Real captured BLE fixtures must be scrubbed of account identifiers before committing.
- A pre-commit secret scanner enforces this (see `tools/git-hooks/README.md`). Activate per clone: `git config core.hooksPath tools/git-hooks`. Synthetic test MACs use the `AA:BB:CC:*` space; the synthetic test User ID is `1234567890123456789`.
- Full, descriptive names for variables, parameters, and functions. No abbreviations ("description" not "desc", "request" not "req"). Single letters only for trivial loop counters.
- Test fixtures for protocol/handler code are real captured packets, not synthetic. The happy-path test must bite on real data.
- Commit messages: plain, no ticket prefix (personal repo).

## Build / test

Gradle multi-module (`:protocol` pure-Kotlin/JVM, `:core` pure-Kotlin/JVM, `:app` Android).
JDK 17, Gradle 8.10.2, AGP 8.7.3, Kotlin 2.0.21, Compose, kotlinx.serialization. Android SDK
path is in `local.properties` (gitignored).

- `./gradlew :protocol:test` — the L2/L3 suite (golden vectors from real captures,
  simulated-device handshake, device handlers). JVM only, no device.
- `./gradlew :core:test` — the L4/L5 logic suite (dashboard model + registries, login client,
  fleet state store). JVM only. Both suites together are what must stay green.
- `./gradlew :app:assembleDebug` — builds the sideloadable APK
  (`app/build/outputs/apk/debug/app-debug.apk`).
- BLE/Compose (L1/L5 rendering) have no meaningful unit tests by design (radio + UI); they are
  verified on-device by sideloading the APK. Keep decode/dashboard logic in the JVM modules.

`:app` is `minSdk 33` (clean value-param BLE GATT APIs) / `compileSdk 35`. Onboarding logs in
to EcoFlow once and stores the User ID encrypted via Android Keystore (`UserIdStore`); the
visual spec of record for all screens is `docs/design/UI/` plus the Compose palette at
`docs/design/UI/assets/compose-palette.md`.
