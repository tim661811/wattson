# Phase 2 progress

Date: 2026-06-04
Branch: `phase-2` (not merged)
Status: **CODE-COMPLETE, pending the on-device verification pass**

Phone/tablet app v1, read-only, per the design roadmap. Built task-by-task from
`docs/superpowers/plans/2026-06-03-phase-2-phone-tablet-v1.md` with per-task spec and
quality reviews plus two converged whole-branch review loops (one after the
protocol/service slice, one after the UI slice).

## Done, L3: the device-handler registry (verified on JVM)

- `DeviceHandler` interface formalized: handlers take raw decrypted frame bytes (per-device
  XOR unmasking is an L3 concern), expose `deviceId`/`displayName`/`matches`/`parse`.
  `commands()` deliberately waits for Phase 4's command/ack machinery.
- `AlternatorChargerHandler` added (src 0x14 / cmdSet 0xFE / cmdId 0x15, dc009 field map
  from ha-ef-ble): battery %, DC power, car battery voltage, charger enabled/mode,
  charge/discharge remaining, battery temperature. Golden-tested against the committed
  Phase 0 alternator captures (payload-0005: soc 99.0, 12.57 V, mode 1, 143999/3959 min).
  Unlike the Delta 3, one alternator heartbeat carries every field.
- `DeviceHandlerRegistry` is the contributor extension point: one class + one list entry.

## Done, L2 additions (verified on JVM)

- `ProtobufWriter` (varint fields; the encode counterpart of `ProtobufReader`).
- `TimeSync`: detection of the device's empty-payload time request (real captured
  alternator fixture) and the three reply packets ported from ha-ef-ble `TimeCommands`
  (utc 0x55 v19, rtcRespond 0x52 v3, rtcCheck 0x53 v3), ordering-tested.

## Done, the new `:core` module (verified on JVM)

- Declarative `Dashboard`/`Tile` model with forward-compatible JSON
  (`ignoreUnknownKeys`), the design's L5 core abstraction.
- `TileTypeRegistry` (number/status v1) with human-readable dashboard validation.
- `DerivedReadingRegistry` + `NetPowerProvider` (`derived:net_power` = input - output).
- `DefaultDashboardGenerator`: zero-configuration dashboard in fixed priority order,
  absent readings skipped.
- `ReadingFormat`: Locale.ROOT values (fixes the Phase 1 "98,6 %" shortcut) and
  "3 h 20 min" / "99+ h" minute formatting.
- `EcoFlowLoginClient`: injectable HTTP transport, EU-then-global host fallback,
  body-only error classification (documented contract; the Android poster reads
  error streams so EcoFlow's rejection messages surface).
- `DeviceFleetStateStore` (L4 single source of truth: per-device phases, latest-per-key
  reading merge, namespaced `flattenReadings` with derived readings) + `ReconnectBackoff`
  (1s..30s doubling).

## Done, `:app` (builds; on-device pass pending)

- `WattsonService`: foreground (connectedDevice type), status notification, owns the fleet.
- `FleetCoordinator` + `DeviceCoordinator`: continuous low-power scan, registry match, one
  coordinator per device (connect -> handshake -> heartbeats through the handler -> TimeSync
  replies -> reconnect with backoff). All coordinator state is main-thread-confined (review
  fix: a binder-thread check-then-act race could have created duplicate GATT connections,
  violating the one-connection constraint). Undecryptable frames are dropped without
  killing the link.
- `UserIdStore`: User ID encrypted at rest via an Android Keystore AES-256/GCM key;
  only unrecoverable decrypt failures clear it (transient Keystore errors do not).
- Onboarding per the returned design (5 frames: login, busy, error, User ID fallback,
  permission rationale); credentials never logged, never in saved-instance state.
- Dashboard per the returned design (4 read-only states: live tiles with hero battery,
  skeleton, reconnecting with the one-connection hint + stale dimming, scanning) rendered
  from the declarative model through the tile registry; tablet gets the expanded two-pane
  wall layout via window size class with a `TileScale` carrier (phone path unchanged).
- Permission handling heals on resume: denying at onboarding no longer strands the
  dashboard until relaunch.

## Scope decisions of record

- **Read-only confirmed by Tim (2026-06-04):** the updated designs' toggle rows (alternator /
  USB / AC switches) and confirm flows are Phase 4; nothing renders a control in Phase 2.
- Reading keys are namespaced by handler `deviceId`, never serial (shareable dashboards
  must not carry account identifiers).
- The Android Auto design (`docs/design/UI/android-auto.html`) is committed and waits for
  Phase 3.

## Verification

- JVM: 74/74 tests green (46 `:protocol`, 28 `:core`); `:app:assembleDebug` builds.
- Emulator (2026-06-04, Pixel 7 AVD): full onboarding flow (manual User ID path),
  permission grants, service start, and the scanning dashboard verified visually.
- On-device (2026-06-04, S24 Ultra + Tab S11 Ultra over wireless adb, real hardware):
  - Both devices AUTHENTICATED and streaming on the phone AND the tablet; all default
    tiles live (battery %, charger mode, net power, in/out/DC watts, time-to-full,
    car battery voltage). **The Alternator streams with the TimeSync replies in play**
    (whether it strictly requires them remains unproven and now moot).
  - The one-connection constraint surfaced honestly end-to-end: the tablet acquired
    the Delta while the phone's link was down, and the phone said so.
  - Frame-03 reconnecting UI verified live (warn note, STALE hero, dimmed tiles).
  - Tablet expanded two-pane layout verified with live data (portrait; landscape
    wall check still open).
  - Alternator advertisement serials parse fine with the space-trim (no NUL issue).
  - **Two field bugs found via a Bluetooth off/on cycle, both fixed:** (1) Stop /
    recents-swipe left an orphaned notification (teardown re-posted it; service was
    sticky), fixed in `d96635f`; (2) an adapter cycle stranded coordinators
    (no per-connection callbacks on adapter death; null `connectGatt` never
    reported), fixed in `8f6e4ef` via fleet-level adapter-state handling.
- Adapter-cycle fix FIELD-VERIFIED (2026-06-05, Tab S11 Ultra, real devices): Bluetooth
  off flips BOTH devices to RECONNECTING ("bluetooth is off") including the one that
  previously kept a zombie session; Bluetooth on restarts the scan and both reconnect
  within ~30 s with live data. The fix also survived its own review cycle (a stale
  late-callback flap was caught and closed with connection-identity guards, `f1073c6`).
- Tablet landscape wall layout verified live (hero left pane, secondary column right).
  Note for the Phase 6 dashboard work: the columns are top-aligned, so a wall-mounted
  canvas leaves the bottom third empty; the design's mock fills the height.
- Still open (manual, minutes): one recents-swipe to confirm the notification fix's
  second path, 10+ minute backgrounding, a physical device power-cycle, the
  official-EcoFlow-app conflict test, and scan battery cost over a long session.

## Design-fidelity pass (2026-06-13, verified on phone + tablet over USB)

Tim asked for a 99% match to the returned designs. The first build was structurally
right but visually off; this pass closed the gap:

- Bundled JetBrains Mono (OFL, in NOTICE) for all numerics and mono caps; Android's
  generic monospace was the biggest tell.
- Centralized number rendering in one `MonoValue` composable (shared phone + tablet),
  plus shared `HeroCap`, `netFlowVisual`, `TabletCard`, `TabletLabel`; no duplicated
  baseline rows.
- Label rows match the design: right-aligned tags (SOC, BATTERY FLOW, the live
  "@ N W" rate on time tiles), the status tile titled "Alternator charger".
- Glow rings on chip dots and the hero cap glyph; real line icons (Bluetooth, bell,
  bolt) instead of placeholder glyphs; edge-to-edge insets; design label metrics.
- **Neutral power-flow state** (Tim's bug: 0 W read as "charging" with "99+ h to
  full"). New tested `PowerFlow` classifier in :core (CHARGING / DRAINING / STEADY
  band at |net| <= 5 W). Every surface agrees: hero cap, net-power tile/bar, and the
  contextual time tile (dropped entirely when steady).
- Tablet rebuilt from a scaled phone grid into the design's bespoke layout: giant SoC
  hero with the charging cap + time-to-full in the left column, a center-origin
  net-power bar gauge, a grouped INPUT/OUTPUT throughput tile, and an
  alternator-DC / car-battery 2-up row. Toggles remain Phase 4.

Verified live on real hardware: STEADY (HOLDING STEADY, no fill, no time tile) and
DRAINING (orange leftward bar fill, time-to-empty, no cap) on phone and tablet. The
CHARGING path (green rightward fill, "CHARGING FROM ALTERNATOR", time-to-full) is
built and design-matched but not yet seen with the alternator actually pushing watts.

## Known follow-ups (deliberate, with triggers)

- Drift-guard test tying `DefaultDashboardGenerator`'s hardcoded keys to handler-emitted
  keys: add before a third device handler lands (Phase 5).
- Handler preamble duplication (fromBytes + routing guard): lift into a helper when a
  third XOR-masked handler appears.
- Staleness age counter ("14s STALE" in the design): needs reading timestamps in
  `DeviceState`; deferred with a comment.
- Rotation mid-login cancels the attempt (re-tap); ViewModel machinery not justified for
  a once-per-install screen, owned in a comment.
- Tile icons: permission rows and the scan core use simple glyphs instead of the design's
  SVG line icons; revisit if it grates on-device.
- Expanded canvas does not scroll (wall-tablet assumption, commented); revisit for
  foldables.

## Next: Phase 3 (Android Auto)

The car screen is a `CarAppService` rendering the same `DeviceFleetStateStore` through the
Car App Library's grid template. The committed Android Auto design specifies the six cells,
their order, and disconnected-state copy. The Phase 3 plan should also pick up the
follow-ups above that have hit their triggers, plus pushing `phase-2` and merging once the
on-device pass is green.
