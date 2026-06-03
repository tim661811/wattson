# Wattson

Offline-first Android app to monitor and control EcoFlow portable-power gear directly over Bluetooth LE, on your phone, tablet, and Android Auto, with no cloud at runtime.

It exists because EcoFlow's own Android Auto integration is unreliable and never shows the attached power station's battery percentage. Wattson reads that, and the rest, locally over BLE.

> **Unofficial.** This project is not affiliated with, endorsed by, or supported by EcoFlow. It builds on community reverse-engineering of EcoFlow's BLE protocol. Use at your own risk.

## Status

Early. The design is approved and implementation has not started. See `docs/design/2026-06-03-architecture.md` for the full design and `docs/design/HANDOFF.md` for current state.

## How it works (short version)

- Talks the community-reverse-engineered EcoFlow BLE "V2" protocol locally.
- Needs a one-time EcoFlow login to fetch your account User ID; after that it runs fully offline.
- Extensible by design: device handlers, dashboard tile types, and derived metrics are all pluggable registries.

## Supported devices

Targeted first: EcoFlow Delta 3 Plus, Alternator Charger. Glacier fridge is planned (its BLE still needs reverse-engineering). Adding a device is a localized contribution, see the design doc.

## License

MIT. See `LICENSE`.
