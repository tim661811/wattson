# `:protocol` — EcoFlow BLE "V2" protocol (L2)

Pure-Kotlin/JVM port of the EcoFlow BLE "V2" protocol, the load-bearing,
highest-risk layer of Wattson. No Android dependencies, so it builds and unit-tests
on the JVM (`./gradlew :protocol:test`) without a device. Ported from
`rabits/ef-ble-reverse` (Apache-2.0; see repo-root `NOTICE`).

## What's here

| File | Responsibility |
| --- | --- |
| `Crc.kt` | CRC-8/SMBUS (header) and CRC-16/ARC (frame) |
| `Packet.kt` | Inner application frame (prefix `0xAA`): routed command + payload |
| `EncPacket.kt` | Outer transport frame (prefix `0x5A5A`) + AES-CBC payload |
| `SessionCrypto.kt` | `AesCbc` (shared/session crypto) and `Auth` (MD5(userId+serial) payload) |
| `SessionKey.kt` | `LoginKey` (bundled 64KB table) + `SessionKey.derive` |
| `EcdhSession.kt` | Ephemeral ECDH on SECP160r1 -> shared key + IV |
| `FrameReader.kt` | Reassembles the 0x5A5A transport stream into per-frame inner payloads (CRC-checked) |
| `Handshake.kt` | The handshake state machine + `HandshakeResult` (transport-agnostic) |
| `Session.kt` | Authenticated session: encrypt outgoing packets, decrypt steady-state traffic |

## Handshake (the sequence these pieces implement)

1. **Key exchange** — generate a SECP160r1 keypair, send our 40-byte public key in an
   unencrypted `EncPacket` (FRAME_TYPE_COMMAND, payload `01 00` + pubkey).
2. **Shared key** — from the device's public key, derive the ECDH shared secret;
   `iv = MD5(sharedX)`, `sharedKey = sharedX[0..16]`.
3. **getKeyInfo** — send command `02`; decrypt the reply with the shared key to get
   `srand` (16 bytes) + `seed` (2 bytes).
4. **Session key** — `SessionKey.derive(seed, srand, loginKey)` = `MD5(loginKey[pos..pos+16] + srand)`.
5. **Auth** — `Packet(0x21,0x35,0x35,0x86, Auth.payload(userId, serial))`, AES-CBC with the
   session key; device replies `00` on success.
6. **Data** — heartbeats arrive as session-encrypted `EncPacket`s; decrypt → `Packet` → decode.

## Validation

Tests run against **real frames captured from the hardware in Phase 0** where possible
(`Packet` parses the real auth-status frame; `EncPacket` reproduces the real key-exchange
frame byte-for-byte) and against independent Python reference vectors (`SessionKey`), plus
the ECDH symmetry property. Decryption of live heartbeats and end-to-end auth are verified
on-device (Phase 1 app), since the session keys are ephemeral and cannot be replayed offline.

## The handshake state machine

`Handshake` runs the sequence above as a pure state machine with no BLE dependency:
`start()` returns the key-exchange frame to write; each device notification is fed to
`onReceive(bytes)`, which returns a `HandshakeResult` (`Send` the next frame, `Authenticated`
with a ready `Session`, `NeedMoreData`, or `Failed`). L1 only has to write bytes and forward
notifications. It is proven end-to-end offline by `HandshakeTest`, which drives the full
sequence against a `SimulatedDevice` that plays the device half with the same primitives, so
the mutual-ECDH key agreement, session-key derivation, and auth payload are all exercised
without hardware. On-device the same machine gets its first real-firmware proof in the app.

## Not yet here (next steps)

- **Reading decode**: turning a decrypted Delta 3 / Alternator heartbeat `Packet` into named
  readings (battery %, watts, time-to-full) — needs the device protobuf field map.
- The steady-state listener (RTC handshake replies, per-packet acks) that keeps the device
  streaming after auth. `Session` already does the encrypt/decrypt; the dispatch is L3/L4.
