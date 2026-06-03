# Phase 1 progress

Date: 2026-06-03
Branch: `phase-1` (not merged)

## Done — L2 protocol layer (verified)

The highest-risk piece is ported and unit-tested on the JVM, no device needed:
`./gradlew :protocol:test` → 15/15 green.

- Gradle multi-module scaffold + wrapper (`:protocol` pure-Kotlin/JVM; `:app` not yet created).
- `:protocol` (`dev.wattson.protocol`): `Crc`, `Packet`, `EncPacket`, `AesCbc`, `Auth`,
  `SessionKey` (+ bundled `login_key.bin`), `EcdhSession` (SECP160r1, BouncyCastle).
- Validated against **real Phase 0 frames** (`Packet` parses the real auth-status frame;
  `EncPacket` reproduces the real key-exchange frame) and independent Python/ECDH references.
- License: ef-ble-reverse is Apache-2.0 (compatible with our MIT); see repo-root `NOTICE`.

## Next — the on-device half (resume here)

1. **Handshake state machine** — sequence the L2 steps (see `protocol/README.md`) over a
   transport interface. Codeable + partly testable in `:protocol`.
2. **`:app` Android module** — L1 BLE transport (scan EF-* / manufacturer 0xb5b5, connect,
   notify char `00000003-…`, write char `00000002-…`), foreground service, Compose UI,
   BLE permissions. Build needs AGP + google-maven.
3. **Decode battery %** — OPEN DEPENDENCY: needs the Delta 3 protobuf field map (connect.py
   lacks it). Extract from `ha-ef-ble` `eflib`. Until then the app can show connection state +
   raw decrypted frames.
4. **On-device run** — Tim sideloads the APK and runs against the real Delta 3 (no BLE in WSL).
   This is where the ECDH/handshake port gets its first true end-to-end proof.

## Notes for resuming

- Real captured frames for testing: `tests/fixtures/protocol/` (committed) and the full raw
  logs in `tools/phase0/captures-raw/` (gitignored, local only).
- The user provides the EcoFlow User ID at runtime; never commit it. In the app it goes into
  Android secure storage (the design's Setup flow).
- ef-ble-reverse clone on Windows: `C:\Users\TimvandeVen\wattson-phase0\ef-ble-reverse`
  (reachable from WSL at `/mnt/c/...`) — the reference implementation for the rest of the port.
