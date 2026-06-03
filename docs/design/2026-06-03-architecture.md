# Wattson: design

Date: 2026-06-03
Status: approved design, pre-implementation
License: Apache-2.0 (same as the upstream protocol projects)
Repo: public, github.com/tim661811/wattson

## What this is

Wattson is an offline-first Android app that reads (and controls) EcoFlow portable-power gear directly over Bluetooth LE and shows it on a phone, a tablet, and the Android Auto car screen. It exists because EcoFlow's own Android Auto integration is unreliable and never shows the attached power station's battery percentage.

The protocol is not official. It is built on the community reverse-engineering of EcoFlow's BLE "V2" protocol (notably the `rabits/ef-ble-reverse` and `rabits/ha-ef-ble` projects), ported into the app so there is no cloud dependency at runtime.

This is an unofficial project, not affiliated with or endorsed by EcoFlow. The README must say so.

## Goals

- Show, on the Android Auto head unit, the readings EcoFlow's app gets wrong or omits: power-station battery %, alternator charging on/off, throughput watts, and time-to-full / runtime.
- Work fully offline once set up. No internet in the camper, ever, for normal use.
- Run as one app across three form factors: phone, tablet (Samsung Tab S11 Ultra), and Android Auto.
- Support basic control (toggle AC/DC outputs, set charge limits), not just display.
- Be extensible: adding a new EcoFlow device should be a localized change, not a rewrite.
- Be customizable on-device: users build their own dashboards (which readings, which tiles, in what order), not just a fixed "device X, status Y" render.
- Be shareable: a dashboard is a JSON document users can export/import, so the community can swap setups.
- Be a clean, contributor-friendly open-source project with documented extension points (devices, tiles, derived metrics).

## Non-goals

- Cloud / remote access over the internet. Out of scope by design (offline-first).
- iOS / CarPlay. Android only.
- Replacing the official EcoFlow app for first-time device binding (we rely on it for that, see Setup).
- A published Play Store car app in v1. Personal sideloading in developer mode is the v1 distribution.

## Target surfaces

| Surface | Role | BLE host? |
| --- | --- | --- |
| Phone (Android) | Full UI; feeds Android Auto | Yes |
| Tablet (Tab S11 Ultra) | Same app, tablet layout; mounted camper dashboard | Yes |
| Android Auto | Car head-unit display + basic controls | No (driven by phone) |

One app, responsive UI. Android Auto is a second window onto the phone's running state, not a separate app.

## Device feasibility (current reality)

| Device | Local BLE (offline) | Cloud (needs internet) | Plan |
| --- | --- | --- | --- |
| Delta 3 Plus | Decoded, reported working | Works | v1 |
| Alternator Charger 500W | Decoded, reported working | Works | v1 |
| Glacier Classic 35L | Not decoded by anyone | Works | Phase 5: reverse-engineer BLE |

The Glacier is the one genuine unknown. Its BLE is undecoded; cloud is the only known path and cloud is useless off-grid. So the complete offline picture (including the fridge) requires us to reverse-engineer the Glacier's BLE ourselves. That work is isolated to its own phase so it cannot block the rest.

Caveat: the BLE handshake/decode is confirmed by upstream on other models (Smart Home Panel 2, Delta Pro Ultra). The Home Assistant integration reports Delta 3 + Alternator working, but it is not proven on our exact firmware. Phase 0 settles this before any app investment.

## Architecture

Five layers. Each has one job and a defined interface to the next. The two UI surfaces are consumers of one shared state, so they never disagree.

### L1: BLE transport
Android `BluetoothLeScanner` + `BluetoothGatt`. Scans for EcoFlow devices (by `EF-*` name / service UUID), holds one GATT connection per device, handles notify/write characteristics, auto-reconnects with backoff. Device-agnostic: knows about bytes, not about Delta 3s.

### L2: Protocol and crypto (highest risk)
Port of the ef-ble V2 protocol from Python to Kotlin: the authentication handshake (keyed by the user's EcoFlow User ID), session encryption, frame assembly, and protobuf encode/decode. This is the load-bearing, riskiest part. It is validated against real captured packets used as golden test vectors (see Testing).

### L3: Device-handler registry (the extension point)
Not hardcoded to three devices. Each supported device is a self-contained handler implementing a common interface:

- `matches(advertisement / serial prefix)`: does this handler own this device?
- `parse(frame) -> Reading[]`: decode a frame into typed readings.
- `commands()`: the controllable actions this device exposes, with builders.

Each `Reading` carries metadata: key, label, unit, value, and whether it is controllable. Adding a future EcoFlow device = add one handler module + its protobuf definitions + register it. L1, L2 (shared crypto), L4, and L5 do not change. This registry is also the natural place for outside contributors to add their own devices.

The first three handlers: `Delta3PlusHandler`, `AlternatorChargerHandler`, and (Phase 5) `GlacierHandler`.

### L4: State and foreground service
Holds the latest readings and per-device connection status, exposed reactively (StateFlow). Runs as a foreground service so BLE stays alive while driving and when the app is backgrounded. Single source of truth for both UIs.

### L5: UI surfaces (data-driven, customizable)
Both surfaces render from a declarative dashboard model rather than hardcoded screens, so new devices appear without bespoke UI and users can build their own layouts.

Dashboard model (the core abstraction):
- A `Dashboard` is an ordered list of `Tile`s. A `Tile` is `{ type, boundReadingKeys[], options }`. The whole thing is a serializable JSON document.
- Stored on-device; exportable / importable as JSON so dashboards can be shared in the community ("here is my camper dashboard").
- Multiple dashboards are supported (e.g. a minimal "Driving" one and a rich "Campsite" one), and a dashboard can be designated per surface.
- v1 ships an auto-generated default dashboard built from whatever devices are connected, so it works with zero configuration. The on-device editor that lets users create/rearrange dashboards comes in a later phase (see Roadmap), but the model is declarative from day one so nothing has to be rebuilt.

Two contributor-facing extension registries parallel to the device registry:
- Tile-type registry: built-in tiles (number, gauge, sparkline, on/off toggle, status, charge-flow); contributors can add new visualization types. Each tile declares which reading types it can bind to.
- Derived-reading registry: providers that compute new readings from raw ones (e.g. net watts = input − output, projected time-to-empty). Registered like devices, surfaced to the UI like any other reading.

Surfaces:
- Phone / tablet: Jetpack Compose. Onboarding/login, full custom dashboards, settings, control toggles. Responsive: phone layout and a roomier tablet layout. Full-fidelity custom dashboards live here.
- Android Auto: Car App Library (`CarAppService` / `Session` / `Screen`). A `Pane` / `Grid` of the readings plus a few action buttons. Template-constrained: customization here is limited to which readings appear and in what order, not arbitrary layouts. This is a hard platform limit, not a Wattson choice.

## Auth and setup model

ef-ble is not zero-cloud. It needs the user's EcoFlow User ID, obtained via a one-time login, and devices must already be bound to the account in the official EcoFlow app.

Setup (needs internet, once, at home):
1. User binds devices in the official EcoFlow app (normal first-time setup).
2. User logs into EcoFlow inside Wattson's onboarding screen.
3. Wattson fetches and stores the User ID + device keys, encrypted on-device.

Runtime (offline, forever):
1. Scan and connect to devices over BLE.
2. Decode heartbeats locally. No servers, no signal.
3. Display + control on phone, tablet, and Android Auto.

## Constraints and gotchas

- One BLE connection per device. While Wattson holds a device's link, the official EcoFlow app cannot connect to that same device (and vice versa). Likewise only one host (phone or tablet) connects to a given device at a time. Surface this clearly in the UI.
- Android Auto distribution: publishing a car app to the Play Store is gated by category. Personal sideloading in developer mode is not, so v1 ships that way.
- Firmware drift: an EcoFlow firmware update could change the protocol and break decoding. Golden-vector tests catch it fast; re-capturing fixtures fixes it.
- Secrets hygiene (public repo): User ID, account credentials, and device keys live only on-device, encrypted, and are never committed. No real captured fixtures containing secrets in the repo without scrubbing.

## UI workflow

When a phase needs UI design, the agent writes a prompt describing the screen (phone dashboard, tablet layout, Android Auto pane) for Tim's "open design" tool. Tim runs it, returns the design, and the agent implements against it. Handoff points are flagged in the implementation plan (Phases 2, 3, and any control UI in 4).

## Testing strategy

- Protocol layer (L2): golden-vector unit tests using real packets captured from the actual hardware in Phase 0. Real fixtures, not synthetic, because reverse-engineered protocols vary in ways hand-written data misses.
- Device handlers (L3): decode unit tests per device against captured frames.
- BLE transport (L1) and Car App Library (L5): manual on-device verification (the radio and the car surface cannot be unit-tested meaningfully).

## Roadmap

Phased so the two uncertain things (does the handshake work on our firmware; how hard is the Glacier) sit at the front and the end, where they cannot sink the project.

- Phase 0: Dev environment + protocol proof on a laptop. Install Android Studio + SDK. Before any Kotlin, run the existing Python ef-ble against the real Delta 3 + Alternator to (a) confirm the handshake on our firmware, (b) capture real packet traces as fixtures, (c) get the User ID.
- Phase 1: Kotlin BLE spike. Minimal app: scan, connect to the Delta 3, run the handshake, decode battery %, print on screen. Proves the port works on-device.
- Phase 2: Phone/tablet app v1 (read-only). Both devices, all four metrics, onboarding/login, foreground service, responsive Compose dashboard.
- Phase 3: Android Auto surface. Car App Library screen onto the same state. Sideloaded in dev mode.
- Phase 4: Control. Basic control (AC/DC output, charge limit) on phone/tablet + car, with command builders and ack/timeout handling.
- Phase 5: Glacier reverse-engineering. Capture the app-to-fridge BLE traffic (HCI snoop log), decode the protobuf, add a Glacier handler + UI. Open-ended; isolated.
- Phase 6: On-device dashboard editor. Create/rearrange multiple dashboards, choose tile types per reading, JSON export/import, per-surface dashboard assignment. Lower-risk than Phase 5; phases 5 and 6 are independent and can be done in either order.

Note: the declarative dashboard model, the tile-type registry, and the derived-reading registry are introduced in Phase 2 (they back even the auto-generated default dashboard). Phase 6 adds the editing UI on top, it does not introduce the model.

## Risks

- Handshake on our firmware: confirmed elsewhere, not on our exact firmware. De-risked cheaply in Phase 0.
- Glacier is real R&D: no existing decode; timeline unknown; isolated to Phase 5.
- Android Auto distribution: Play Store gating; mitigated by personal sideload for v1.
- Firmware updates: may break the protocol; mitigated by golden-vector tests and re-capture.

## Open questions

- Exact field mapping for "time-to-full / runtime": confirm the Delta 3 reports it directly or whether it must be derived. Resolved during Phase 0 capture.
- Whether to support designating either phone or tablet as the BLE hub via an in-app setting in v1, or defer to a later phase.
