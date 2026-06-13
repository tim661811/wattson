# Design prompt: tablet dashboard

For the "open design" tool. Target: Samsung Tab S11 Ultra (14.6", landscape),
Jetpack Compose, Material 3.

## Prompt

Design the tablet variant of the **Wattson** live monitoring dashboard. Same content
as the phone dashboard prompt (same tiles, same readings, same connection-status
states), but for a large tablet mounted on a camper wall as a permanent power
dashboard, viewed in landscape from a couple of meters away.

That mounting changes the design goals:

1. Readable from a distance: bigger type ramp, generous tiles, high contrast.
   Dark-theme-first; the screen may be on for hours at night, so deep blacks
   (AMOLED-friendly) matter.
2. Use the width: a roomier multi-column arrangement rather than a stretched phone
   layout. The battery percentage stays the hero and should be findable in half a
   second from across the camper.
3. The two devices' connection status should read at a glance (color or icon
   states), with the same "another app may hold the connection" hint as on the
   phone, but never as a wall of text.
4. The layout is static and calm: values tick every second or two, nothing else
   moves. No carousels, no auto-rotation of content.

Content priority is identical to the phone prompt: battery % (hero), alternator
charger status (Idle / Charging / Battery maintenance / Reverse charging), net watts,
input/output watts, alternator DC watts, time to full / time to empty ("3 h 20 min",
tolerate "99+ h"), car battery voltage.

Deliver the landscape layout; a portrait fallback is nice to have but not required.
