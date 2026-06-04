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
- On-device: PENDING. The checklist (plan Task 17): fresh-install onboarding with a real
  login plus the manual-User-ID path; both devices AUTHENTICATED with all default tiles
  live; backgrounding for 10+ minutes; device power-cycle -> RECONNECTING -> self-heal;
  the official-app conflict surfaced honestly; tablet expanded layout on the Tab S11
  Ultra. Specifically record: whether the Alternator needs the TimeSync replies to
  stream, alternator advertisement serial padding (spaces vs NULs in `parseSerial`),
  scan battery cost, and any duplicate-connection sighting.
- Emulator (no BLE) can exercise onboarding visuals and the scanning state only; KVM
  access on the dev machine pending.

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
