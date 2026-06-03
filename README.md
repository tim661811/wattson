# Wattson

Offline-first Android app to monitor and control EcoFlow portable-power gear directly over Bluetooth LE, on your phone, tablet, and Android Auto, with no cloud at runtime.

It exists because EcoFlow's own Android Auto integration is unreliable and never shows the attached power station's battery percentage. Wattson reads that, and the rest, locally over BLE.

> **Unofficial.** This project is not affiliated with, endorsed by, or supported by EcoFlow. It builds on community reverse-engineering of EcoFlow's BLE protocol. Use at your own risk.

## Status

Early but real: the protocol port is proven against actual hardware. The BLE handshake,
session crypto, and live battery decode all work on a real Delta 3 Plus (Phase 1 spike app).
See `docs/design/2026-06-03-architecture.md` for the full design and
`docs/design/phase-1-progress.md` for current state.

## How it works (short version)

- Talks the community-reverse-engineered EcoFlow BLE "V2" protocol locally.
- Needs a one-time EcoFlow login to fetch your account User ID; after that it runs fully offline.
- Extensible by design: device handlers, dashboard tile types, and derived metrics are all pluggable registries.

## Supported devices

Targeted first: EcoFlow Delta 3 Plus, Alternator Charger. Glacier fridge is planned (its BLE still needs reverse-engineering). Adding a device is a localized contribution, see the design doc.

## Credits

Wattson would not exist without the community reverse-engineering of EcoFlow's BLE protocol.
The heavy lifting was done by these projects, both by [@rabits](https://github.com/rabits)
(Apache-2.0):

- **[ef-ble-reverse](https://github.com/rabits/ef-ble-reverse)** — the original
  reverse-engineering of the EcoFlow BLE "V2" protocol: the authentication handshake, frame
  formats, and session crypto. Wattson's `:protocol` module is a Kotlin port of this work.
- **[ha-ef-ble](https://github.com/rabits/ha-ef-ble)** — the Home Assistant integration built
  on it, whose per-device modules map the protobuf fields to real readings. Wattson's device
  handlers (battery %, watts, time-to-full) use the field maps documented there.

See `NOTICE` for the formal attribution. If you find Wattson useful, those projects deserve
your star first.

## License

Apache-2.0. See `LICENSE` and `NOTICE` — the same license as the upstream projects the
protocol port derives from, so the whole repo carries one license.
