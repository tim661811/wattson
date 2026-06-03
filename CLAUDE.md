# Wattson

Offline-first Android app that reads and controls EcoFlow portable-power gear directly over Bluetooth LE, on phone, tablet, and Android Auto, with no cloud at runtime. Public, Apache-2.0-licensed (same as the upstream protocol projects).

This is an unofficial project, not affiliated with or endorsed by EcoFlow.

## Status

Pre-implementation. The approved design lives in `docs/design/2026-06-03-architecture.md` (read it first). Work proceeds in phases; Phase 0 is dev environment + proving the reverse-engineered protocol against real hardware before any app code.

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

Gradle multi-module (`:protocol` pure-Kotlin/JVM, `:app` Android). JDK 17, Gradle 8.10.2,
AGP 8.7.3, Kotlin 2.0.21, Compose. Android SDK path is in `local.properties` (gitignored).

- `./gradlew :protocol:test` — the L2 protocol unit suite (golden vectors + simulated-device
  handshake). Runs on the JVM, no device. This is the suite to keep green.
- `./gradlew :app:assembleDebug` — builds the sideloadable spike APK
  (`app/build/outputs/apk/debug/app-debug.apk`).
- BLE/Compose (L1/L5) have no meaningful unit tests by design (radio + UI); they are verified
  on-device by sideloading the APK. The protocol port's first real-firmware proof is the spike
  reaching "auth success" on screen.

`:app` is `minSdk 33` (clean value-param BLE GATT APIs) / `compileSdk 35`. The spike has no
login screen yet: the EcoFlow User ID is typed in at runtime and kept in memory only (never
persisted, never committed).
