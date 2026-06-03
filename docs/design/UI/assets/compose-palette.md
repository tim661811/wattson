# Design tokens as Compose colors

The design system (`wattson.css`) defines its palette in oklch, which Android/Compose
cannot parse. This is the same palette converted to sRGB hex (oklch -> oklab -> linear
sRGB -> gamma-encoded, clamped), for direct use as `Color(0xFF......)` values in the
Tasks 14-16 UI implementation.

| Token | oklch | Hex |
| --- | --- | --- |
| bg | 8% 0.005 240 | #010202 |
| surface-1 | 13% 0.010 240 | #05080B |
| surface-2 | 17% 0.013 240 | #0A1015 |
| surface-3 | 21% 0.015 240 | #12191F |
| fg | 96% 0.005 240 | #EFF2F5 |
| fg-strong | 99% 0.003 240 | #FAFCFE |
| muted | 62% 0.012 240 | #80878D |
| subtle | 44% 0.012 240 | #4D5459 |
| faint | 30% 0.010 240 | #292F32 |
| border | 24% 0.012 240 | #1A2024 |
| border-2 | 30% 0.014 240 | #282F34 |
| accent | 72% 0.14 230 | #16B3EB |
| accent-dim | 48% 0.10 230 | #00678B |
| accent-ink | 12% 0.05 240 | #000616 |
| positive | 72% 0.18 150 | #32C364 |
| positive-dim | 38% 0.10 150 | #085023 |
| negative | 74% 0.18 50 | #FF822A |
| negative-dim | 40% 0.10 50 | #713408 |
| warning | 76% 0.15 75 | #E8A127 |
| warning-dim | 38% 0.08 75 | #5B3B00 |
| error | 68% 0.18 25 | #F3625D |
| error-dim | 38% 0.10 25 | #6E2826 |
| hero gradient start | 15% 0.014 230 | #060C10 |
| hero gradient end | 10% 0.008 240 | #020405 |

Type: body = system sans (Roboto on Android); numerics = JetBrains Mono with
tabular figures (the design relies on width-stable values). Radii: 8 / 14 / 20 / 28 px.
