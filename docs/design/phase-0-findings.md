# Phase 0 findings

Date: 2026-06-03

## Headline

The community-reverse-engineered EcoFlow BLE "V2" handshake **authenticates on our
real firmware** for both v1 target devices. The protocol port is viable; Phase 1
(Kotlin BLE spike) is unblocked.

## Handshake on real firmware

Driven with the upstream `rabits/ef-ble-reverse` `connect.py` running on Windows
(Python 3.12, bleak WinRT backend), against the real hardware.

- **Delta 3 Plus** (`EF-D3...`, SN prefix `P351`): `Auth success`, then **230 decrypted
  payloads** captured in a 90s window. Confirmed.
- **Alternator Charger** (`EF-F37...`, SN prefix `DC01`): `Auth success`, then **86
  decrypted payloads** in 90s. Confirmed.

The full flow works: ECDH session-key exchange -> `getKeyInfo` -> auth status ->
`autoAuthentication` (MD5 of UserID + serial) -> subscribed data heartbeats.

## Two issues found and resolved

1. **`connect.py` crashed on these models.** It only whitelists known SN prefixes
   (`Device.SUPPORTED_DEVICES`); ours (`P351`, `DC01`) were unrecognized, so it left
   the serial `None` and crashed right after auth (`self._dev_sn.startswith(...)` and
   `USER_ID + self._dev_sn`). The crypto is model-agnostic, so accepting the advertised
   serial for unknown models fixes it. Our orchestrator (`tools/phase0/windows/phase0_capture.py`)
   applies this patch idempotently before each run.
2. **Signal was a red herring.** First run captured only 1 payload at RSSI -85/-92 dBm,
   which looked like a range problem. It was not: the same weak-signal setup streamed
   230/86 payloads once the crash was fixed. The link sustains fine at that range; the
   blocker was code, not physics. (Windows bleak-WinRT `The object has been closed`
   reconnect errors only appear *after* a disconnect, so a stable connection avoids them.
   This is a Windows-only artifact and will not exist on Android.)

## Readings observed

connect.py only decodes the SHP2/PD303 protobuf, not the Delta 3 / Alternator message
types, so it logged their heartbeats as `WARN: listenForDataHandler not processed packet`
(decrypted, but not parsed into named fields). We therefore have the **raw decrypted
frames but not yet named readings** (battery %, watts, time-to-full).

Both devices stream one repeating data-heartbeat message type (routing `...4f 02 21 01 01 fe 15...`)
plus a few setup/info frames. Decoding these into readings is Phase 1/2 work, using
`ha-ef-ble`'s `eflib` protobuf definitions (which do support these models) as the reference.

**Spec open question (time-to-full / runtime): not yet resolved.** It requires decoding
the captured heartbeat frames, which Phase 0's tooling could not do for these models. The
raw frames are captured and committed as fixtures, so it is answerable in Phase 1 without
re-capturing hardware.

## Golden fixtures

Curated, scrubbed samples of the real decrypted payloads (deduped; setup frames + an
evenly-spaced sample of heartbeats):

- `tests/fixtures/protocol/delta3plus/` — 20 payloads (of 230 captured).
- `tests/fixtures/protocol/alternator/` — 20 payloads (of 86 captured).
- Each dir has a `manifest.json`. Verified secret-free: grep-clean of the User ID, full
  serials, and BLE-name short forms in both ASCII and hex encodings.
- Firmware version: `undetermined-phase0` (connect.py did not decode device-info for
  these models; fill in once Phase 1 decode lands).
- Raw full logs stay in `tools/phase0/captures-raw/` (gitignored), so the complete
  230/86-frame captures are available locally for Phase 1 decode work.

## Toolchain (verified 2026-06-03)

Already fully provisioned, no install needed:
- Android SDK at `~/Android/Sdk`: platform-tools 37, build-tools 34/35/36, platforms
  android-30/33/34/35/36, NDK 28.2.13676358, CMake 3.22.1.
- JDK 17 on PATH.
- Android Studio GUI: not verified (not required for Phase 0).
- Git identity already correct (personal GitHub noreply, not the work email).

## TODO carried into Phase 1

- **Check `ef-ble-reverse`'s license** for compatibility before porting any of its logic
  into this MIT repo.
- Pull the Delta 3 / Alternator protobuf definitions from `ha-ef-ble`'s `eflib` and decode
  the captured fixtures into named readings; resolve the time-to-full question and fill in
  real firmware versions.
- The device-handler registry's `matches()` can key on the advertised SN prefix
  (`P351` = Delta 3 Plus, `DC01` = Alternator Charger).
- Capture is reproducible any time via `tools/phase0/windows/Invoke-Phase0Capture.ps1`
  (bump `--capture-seconds` for longer runs, or re-capture after a firmware update to
  refresh fixtures).
