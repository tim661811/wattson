# Design prompt: Android Auto screen

For the "open design" tool. Target: Android Auto head unit, Car App Library
(template-based). Written ahead of Phase 3; the implementable surface is
deliberately narrow.

## Prompt

Design the Android Auto screen for **Wattson**, an app that monitors EcoFlow
portable-power gear (a power station and an alternator charger) over Bluetooth while
driving a camper.

Hard platform constraints, not Wattson choices: Android Auto renders apps through
fixed system templates. Assume a grid of at most six cells, where each cell is one
icon, one short primary line, and one short secondary line. The host (the car)
controls typography, colors, and exact layout. So this design is about **content,
not pixels**: which six-or-fewer readings earn a cell, their order, their icon
concepts, and their exact label copy. Treat any free-form layout as out of scope.
Glanceability rules apply: a driver gets roughly one second per look.

Candidate readings to choose from and order (pick at most six):

1. Power station battery percentage (the single most important value; EcoFlow's own
   integration famously fails to show it).
2. Alternator charger state: Idle / Charging / Battery maintenance / Reverse
   charging. While driving, "is the alternator actually charging the battery" is
   the second most important fact.
3. Alternator DC power in watts (proof of charging, e.g. "412 W").
4. Time to full (e.g. "3 h 20 min"; tolerate a "99+ h" sentinel).
5. Net power of the power station in watts (positive = filling).
6. Input watts / output watts of the power station.
7. Car battery voltage (e.g. "12.6 V").
8. Time to empty.

Also specify: what each cell shows when its device is not yet connected (short
placeholder copy), and the screen's title line. No controls in this version; the
screen is read-only. Deliverables: the chosen cells in order, icon concept per cell
(simple, monochrome-friendly), primary/secondary text per cell with real example
values, and the disconnected-state copy.
