# Protocol golden fixtures

Real decrypted payloads captured in Phase 0 from actual hardware, scrubbed of
account identifiers. These are the golden vectors the Kotlin L2/L3 decode is
validated against in Phases 1-2 (the happy-path test must bite on this real data).

## Layout

`<device>/payload-NNNN.hex` — one captured decrypted payload, hex-encoded,
after redaction of User ID, serials, and MACs.
`<device>/manifest.json` — device model, firmware version, capture date,
source basename, payload count, `"scrubbed": true`, and notes.

## Guarantee

Every committed file here has been run through `tools/phase0/scrub_capture.py`
and grep-verified to contain no User ID, serial number, or MAC address.
