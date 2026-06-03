# Phase 1 progress

Date: 2026-06-03
Branch: `phase-1` (not merged)
Status: **COMPLETE — proven on-device against the real Delta 3 Plus**

## Done — L2 protocol layer (verified)

The highest-risk piece is ported and unit-tested on the JVM, no device needed:
`./gradlew :protocol:test` → 31/31 green.

- Gradle multi-module scaffold + wrapper (`:protocol` pure-Kotlin/JVM; `:app` Android).
- `:protocol` (`dev.wattson.protocol`): `Crc`, `Packet`, `EncPacket`, `AesCbc`, `Auth`,
  `SessionKey` (+ bundled `login_key.bin`), `EcdhSession` (SECP160r1, BouncyCastle),
  `FrameReader` (0x5A5A stream reassembly), `Handshake` (state machine) + `Session`,
  `ProtobufReader` (minimal scalar wire reader).
- Validated against **real Phase 0 frames** and independent Python/ECDH references.
- License: ef-ble-reverse + ha-ef-ble are Apache-2.0 (compatible with our MIT); see repo-root `NOTICE`.

## Done — handshake state machine (verified)

`Handshake` runs the full sequence (pubkey exchange → ECDH shared key → getKeyInfo →
session key → getAuthStatus → auth) as a transport-agnostic state machine returning a
`HandshakeResult`. `Session` encrypts outgoing packets and decrypts steady-state traffic.
Proven offline by `HandshakeTest`: a `SimulatedDevice` plays the device half with the same
primitives, so mutual-ECDH agreement, session-key derivation, and the auth payload are
exercised end-to-end without hardware. The auth-to-steady-state boundary is covered too:
heartbeats bundled into the auth-success notification surface via
`Authenticated.pendingFrames`, and the `FrameReader` buffer carries over from `Handshake`
to `Session` so a frame split across that boundary reassembles.

## Done — Delta 3 battery-% decode (verified vs real captures)

- The Delta 3 heartbeat is `DisplayPropertyUpload`, routed src 0x02 / cmdSet 0xFE / cmdId 0x15,
  version-19 **XOR-masked** with `seq[0]` (undone by `Packet.fromBytes(isXor = true)`).
- `Delta3PlusHandler` (`dev.wattson.handler`) decodes battery % (`cms_batt_soc`, field 262),
  throughput watts (fields 3/4), and time-to-full/empty (fields 269/268) into `Reading`s.
  Field numbers are facts taken from ha-ef-ble's `pd335_sys` / `_delta3_base` (no schema copied).
- Golden-tested against the committed Phase 0 fixtures: `payload-0010` decodes to
  battery 98.77%, time-to-empty 3959 min, time-to-full 12927 min (`Delta3PlusHandlerTest`).
- Telemetry is split across heartbeats (battery block and power block arrive in different
  messages); the app merges latest-per-key.

## Done — `:app` Android module (BLE spike, builds; on-device run pending)

`./gradlew :app:assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk` (sideloadable).

- L1 `BleConnection`: GATT connect, MTU raise, notify-enable, write (device-agnostic).
- `WattsonViewModel`: scan (manufacturer 0xb5b5) → connect → `Handshake` over the transport →
  on auth, decode heartbeats via `Delta3PlusHandler` and show readings + a raw-frame log.
- Compose UI: User ID field (runtime, in-memory only), scan/connect button with runtime BLE
  permissions, live state, readings (battery % first), raw-frame log.
- minSdk 33 / compileSdk 35, AGP 8.7.3, Compose. No foreground service yet (Phase 2 per design).

## Done — on-device proof (2026-06-03, real Delta 3 Plus)

Sideloaded the spike APK; Tim ran it on his phone against the real device (`P351...`):
reached `AUTHENTICATED`, live battery 98.6% (differs from the 98.77% fixture, so genuinely
live), input/output watts, and time-to-full/empty all decoding; heartbeats (`cmd fe/15`,
the same three frame shapes as the Phase 0 captures) stream continuously.

Findings from the run:
- **Heartbeats stream without the RTC-reply logic.** The `connect.py` `sendUtcTime` /
  `replyPacket` fallback was not needed for the Delta 3 Plus; the device pushes
  DisplayPropertyUpload on its own after auth.
- Cosmetic: the readings UI formats with the device locale ("98,6 %"); fix in Phase 2.

This was the Phase 1 exit criterion (design roadmap: "scan, connect to the Delta 3, run the
handshake, decode battery %, print on screen"). Phase 1 is complete.

## Next — Phase 2 (not started)

Phone/tablet app v1 (read-only), per the design roadmap: both devices (adds the
**Alternator Charger handler**, decode against the committed `alternator` fixtures),
onboarding/login, foreground service, responsive Compose dashboard (declarative
Dashboard/Tile model + tile-type and derived-reading registries).

## Notes for resuming

- Real captured frames for testing: `tests/fixtures/protocol/` (committed, decrypted+scrubbed),
  now wired into the `:protocol` test classpath. Raw logs in `tools/phase0/captures-raw/`
  (gitignored, local only).
- The user provides the EcoFlow User ID at runtime; never commit it. The spike keeps it in
  memory only; persistent encrypted storage is the Phase 2 onboarding flow.
- ef-ble-reverse clone on Windows: `C:\Users\TimvandeVen\wattson-phase0\ef-ble-reverse`
  (reachable from WSL at `/mnt/c/...`). ha-ef-ble (the device field maps, incl. `pd335_sys` for
  Delta 3 and the per-device handlers) is at `github.com/rabits/ha-ef-ble` — clone when needed.
