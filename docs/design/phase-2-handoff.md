# Phase 2 handoff

Date: 2026-06-03
For: the session that starts Phase 2. Read `docs/design/2026-06-03-architecture.md` (approved
design) and `docs/design/phase-1-progress.md` (what exists and is proven) first; this file only
adds what those don't carry.

## Where things stand

- `main` @ `github.com/tim661811/wattson` (public). Phases 0 and 1 merged and pushed.
- Phase 1 proven on-device: handshake reaches auth on the real Delta 3 Plus, live battery %
  decodes on screen. `./gradlew :protocol:test` 31/31; `./gradlew :app:assembleDebug` builds
  the spike APK. Pre-commit secret scanning is active (`tools/git-hooks/README.md`).

## Phase 2 scope (design roadmap)

Phone/tablet app v1, read-only: both devices, all four metrics, onboarding/login, foreground
service, responsive Compose dashboard. Introduces the declarative `Dashboard`/`Tile` model and
the tile-type + derived-reading registries (the auto-generated default dashboard uses them;
the editing UI is Phase 6).

## How to start

1. The design is approved; skip brainstorming. Write the Phase 2 implementation plan
   (`superpowers:writing-plans`), then execute.
2. UI workflow (design doc §UI workflow): before building screens, write prompts for Tim's
   "open design" tool (phone dashboard, tablet layout, onboarding/login) and wait for the
   returned designs. Flag these handoff points in the plan.

## Technical context the docs don't spell out

- **Per-device XOR is an L3 concern.** The app parses `Session.receiveRaw` bytes with
  `Packet.fromBytes(bytes, isXor = true)` for the Delta 3. For the Alternator, check
  ha-ef-ble's `devices/alternator_charger.py` (clone `github.com/rabits/ha-ef-ble`, Apache-2.0,
  already attributed in NOTICE): which protobuf, which routing (src/cmdSet/cmdId), whether XOR.
  Use field NUMBERS only (facts), never copy schema files; same approach as `Delta3PlusHandler`.
- **Alternator golden fixtures** are committed at `tests/fixtures/protocol/alternator/`
  (decrypted, scrubbed) and already on the `:protocol` test classpath. Same test shape as
  `Delta3PlusHandlerTest`. Telemetry may be split across heartbeats (it is for the Delta 3).
- **`ProtobufReader` reads top-level scalars only** (varint + fixed32). Nested/repeated fields
  need an extension if the Alternator map requires them. Protobuf *serialization* (for Phase 4
  control writes) does not exist yet.
- **The L3 registry doesn't exist yet**: `Delta3PlusHandler` is a bare class. Phase 2 should
  formalize the handler interface (`matches`/`parse`/`commands`) and registry while adding the
  Alternator handler.
- **Onboarding/login**: `tools/phase0/fetch_user_id.py` shows the EcoFlow login API flow that
  yields the User ID. In-app: login -> store User ID encrypted (Android Keystore /
  EncryptedSharedPreferences). The spike's runtime text field then goes away.
- **RTC-reply logic** (`connect.py` `sendUtcTime`/`replyPacket`) was NOT needed for the Delta 3
  to stream. Unknown for the Alternator; if it stays quiet post-auth, that's the first suspect.

## Known spike shortcuts to clean up in Phase 2

- Locale-dependent number formatting in the readings UI ("98,6 %"); use an explicit locale.
- `Phase.AUTHENTICATED` persists after a disconnect; real connection lifecycle (reconnect with
  backoff, surfacing the one-connection-per-device constraint) is Phase 2 work.
- No foreground service yet (deliberately deferred from Phase 1); BLE dies with the activity.
- `Session.receiveRaw` throws on a bad-padding frame; harden when the lifecycle lands.
- `:app` has no test setup; keep decode/dashboard logic in JVM-testable modules.

## Conventions quick list (full versions in CLAUDE.md)

Real fixtures for protocol tests; no abbreviated names; plain commit messages; synthetic test
MACs use `AA:BB:CC:*`; synthetic test User ID is `1234567890123456789`; activate the hook per
clone (`git config core.hooksPath tools/git-hooks`). Machine-local secrets live in
`tools/git-hooks/local-secrets.txt` and `tools/phase0/captures-raw/secrets.txt` (both
gitignored); the design's secrets-hygiene constraints are hard rules.
