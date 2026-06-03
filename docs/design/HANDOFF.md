# Wattson: continuation handoff

Date: 2026-06-03

## Where we are

Brainstorming is complete and the design is **approved**. We were about to write the Phase 0 implementation plan when we paused to switch into this folder (`~/wattson`).

Read these first (in order):
1. `CLAUDE.md` (repo root) — project summary, architecture, hard constraints, conventions.
2. `docs/design/2026-06-03-architecture.md` — the full approved design spec.
3. Visual design page (Windows): `~/.agent/diagrams/wattson-design.html`.

## What's next

Write the **Phase 0** implementation plan, then execute it. Use the `superpowers:writing-plans` skill. Plan Phase 0 ONLY first — its results (does the handshake work on Tim's firmware, what real packets look like) shape every later phase, so planning 2-5 in detail now would be guessing.

Phase 0 scope (from the spec):
- Install Android Studio + Android SDK.
- Before any Kotlin: run the existing Python ef-ble tooling (`rabits/ef-ble-reverse`) against Tim's real Delta 3 Plus + Alternator Charger to (a) confirm the V2 handshake works on his firmware, (b) capture real packet traces to commit as golden test fixtures (scrubbed of account identifiers), (c) obtain the EcoFlow User ID.

Much of Phase 0 is Tim-side actions on real hardware, so the plan should be explicit about what Tim runs vs what the agent writes.

## Open items before first commit

- **Git identity:** personal / tim661811. The personal git email has NOT been provided. ASK Tim for it before `git init` + first commit. Do NOT use the work email (Admin@simac-access.com) on this public repo.
- **No Android dev environment yet.** Phase 0 sets it up from scratch.
- Repo not yet `git init`-ed. Commit the spec + CLAUDE.md as the first commit once identity is set.

## How to resume

From `~/wattson`, say something like:
> "Continue Wattson: write the Phase 0 plan with superpowers:writing-plans (Phase 0 only)."
