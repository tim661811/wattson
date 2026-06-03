# Design prompt: phone dashboard

For the "open design" tool. Target: Android phone, Jetpack Compose, Material 3.

## Prompt

Design the live monitoring dashboard for **Wattson**, an offline-first Android app that
reads EcoFlow portable-power gear over Bluetooth in a camper. This is the screen the
user lives on: glanceable power data, updating every second or two. Dark-theme-first
(night use in a camper); a light variant is secondary.

The dashboard is a grid of tiles bound to live readings. Design the tile system, not
just one layout: a "number" tile (label + big value + unit) and a "status" tile
(label + a state word). The hero of the screen is the power station's battery
percentage.

Content to show, roughly in this priority order:

1. Per-device connection status, compact, above or around the grid. Two devices:
   "Delta 3 Plus" and "Alternator Charger". States: connecting, connected,
   reconnecting, disconnected. The reconnecting state needs an unobtrusive hint that
   another app or device may be holding the Bluetooth connection (EcoFlow devices
   accept only one connection at a time; the official EcoFlow app is the usual
   culprit).
2. Battery percentage of the Delta 3 Plus (hero tile, e.g. "98.6 %").
3. Alternator charger status (status tile): Idle / Charging / Battery maintenance /
   Reverse charging.
4. Net power in watts (positive = battery filling, negative = draining); a visual cue
   for the sign is welcome.
5. Input watts and output watts of the power station (e.g. "250 W" / "80 W").
6. Alternator DC power in watts.
7. Time to full and time to empty, formatted as "3 h 20 min" / "45 min". The device
   sometimes reports an effectively-infinite value rendered as "99+ h"; the tile must
   not break on it.
8. Car battery voltage from the alternator (e.g. "12.6 V").

States to design: a device discovered but not yet connected (its tiles empty or
skeleton), no devices found yet ("scanning" state for the whole screen), and the happy
path with everything live. Values change every second or two; the layout must not jump
when a value's width changes.

No editing, no drag-and-drop, no settings on this screen (dashboard editing is a later
release). Portrait first; it should degrade gracefully in landscape.
