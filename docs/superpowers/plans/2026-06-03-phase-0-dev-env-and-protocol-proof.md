# Phase 0: Dev Environment + Protocol Proof Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

> **EXECUTED 2026-06-03 — outcome: handshake CONFIRMED on real firmware.** This plan was followed but the tooling evolved against real captures during execution (Windows needed Python 3.12 for bleak; `connect.py` needed an unknown-SN patch; the real payload format is a quoted hex string, not `b'...'`; the scrubber gained curation). The **committed files under `tools/phase0/` are authoritative** where the code blocks below have drifted. See `docs/design/phase-0-findings.md` for results.

**Goal:** Prove the community-reverse-engineered EcoFlow BLE "V2" handshake works on Tim's real Delta 3 Plus and Alternator Charger firmware, capture real decrypted packets as scrubbed golden fixtures, and confirm the Android toolchain is ready, all before any Kotlin is written.

**Architecture:** No app code in this phase. The existing Python `ef-ble-reverse` tooling runs on Tim's Windows laptop (its built-in Bluetooth via bleak's WinRT backend) to drive the live handshake and dump decrypted payloads. The agent works in WSL: it authors a tiny local login script (HTTPS, no BLE) and a fixture scrubber (pure data), and reads Tim's raw Windows-side captures through `/mnt/c/...` to produce committable, secret-free golden fixtures. Phase 0's findings (does the handshake work, what the readings look like, where time-to-full comes from) shape every later phase.

**Tech Stack:** Python 3.11+ (Windows, for `ef-ble-reverse` + bleak WinRT BLE), Python 3.8 system interpreter (WSL, for our login + scrub tools, standard library only: `urllib` + `unittest`, no venv/pip), Android SDK (already at `~/Android/Sdk`), git.

---

## Actor and host legend

Every task and step is tagged so it is unambiguous who runs it and where:

- **[WSL · agent]** — the agent runs this in WSL, in the `~/wattson` repo. No Bluetooth needed.
- **[WSL · Tim]** — Tim runs this in WSL (interactive, e.g. entering credentials). No Bluetooth needed.
- **[Windows · Tim]** — Tim runs this on the Windows side, using the laptop's real Bluetooth. The agent cannot do this (WSL2 has no Bluetooth stack).

The agent reads Windows-side files from WSL via the `/mnt/c/...` mount. Tim's raw captures are produced on Windows and scrubbed by the agent in WSL.

## State already confirmed before this plan (do not redo)

- **Git identity is correct.** The existing initial commit used `tim661811 <tim661811@users.noreply.github.com>` (personal GitHub noreply), not the work email. No history rewrite is needed. No remote is configured yet.
- **Android SDK is already installed** at `~/Android/Sdk` (`adb` and `sdkmanager` present). The HANDOFF's "no Android dev environment" note is stale. Task 7 only verifies and fills gaps.
- **WSL2 has no Bluetooth** (`/sys/class/bluetooth` absent). This is why all BLE-touching steps are **[Windows · Tim]**. Do not attempt usbipd forwarding; BLE-over-USB/IP is unreliable for sustained GATT.
- **Existing `.gitignore`** already ignores `captures-raw/`, `*.btsnoop`, `*.pcap*`, `/captures-raw/`, keystores, and `local.properties`. Task 1 extends it; it does not start from scratch.

## Decisions locked for this phase

- **Protocol proof runs as Python `ef-ble-reverse` on Windows** (bleak WinRT backend), not on Linux and not as an Android spike. Preserves the spec's "prove cheaply before Kotlin" intent using hardware Tim has.
- **One-off User ID via a minimal local login script** we author. Credentials entered at a prompt, used for a single HTTPS call to EcoFlow, never stored, never committed. The proper login-in-app-with-Android-secure-storage remains the Phase 2 onboarding deliverable per the design doc; it is out of scope here.
- **Upstream `ef-ble-reverse` is NOT vendored** into this repo (third-party, its own license). It is cloned to a Windows path outside `~/wattson`. Phase 0 records a TODO to check its license before any Kotlin port in Phase 1.

---

## File Structure

Created or modified in this phase:

- `.gitignore` (modify) — add Python venv / bytecode, `login_key.bin`, and the Phase 0 raw-capture dir.
- `tools/phase0/README.md` (create) — the Windows-vs-WSL split and the full capture runbook Tim follows.
- (No `requirements.txt`) — the WSL-side tools use the Python standard library only, so there is nothing to install.
- `tools/phase0/fetch_user_id.py` (create) — interactive EcoFlow login -> prints User ID. HTTPS only, runs in WSL. Never stores or commits the User ID.
- `tools/phase0/scrub_capture.py` (create) — turns a raw `connect.py` stdout log into secret-free golden fixtures.
- `tools/phase0/tests/test_fetch_user_id.py` (create) — unit tests for the login body builder and response parser.
- `tools/phase0/tests/test_scrub_capture.py` (create) — unit tests for payload extraction and redaction.
- `tools/phase0/captures-raw/` (create, gitignored) — Tim's raw Windows-side captures land here for the agent to read. Never committed.
- `tests/fixtures/protocol/README.md` (create) — the golden-fixture format and the scrubbing guarantee.
- `tests/fixtures/protocol/delta3plus/` and `tests/fixtures/protocol/alternator/` (create) — committed scrubbed fixtures + per-device `manifest.json`.
- `docs/design/phase-0-findings.md` (create) — the phase's output of record: handshake result, firmware versions, fixture paths, time-to-full resolution, license TODO.

Each tool is a single small file with one responsibility (login, or scrub). Tests live beside the tools under `tools/phase0/tests/`.

---

## Task 1: Repo hygiene + Phase 0 working layout

**Host/actor:** [WSL · agent]

**Files:**
- Modify: `/home/tim/wattson/.gitignore`
- Create: `/home/tim/wattson/tools/phase0/README.md`
- Create: `/home/tim/wattson/tools/phase0/captures-raw/.gitkeep` (so the dir exists; the dir itself is ignored, see below)
- Create: `/home/tim/wattson/tests/fixtures/protocol/README.md`

- [ ] **Step 1: Extend `.gitignore` for Phase 0 tooling**

Append this block to `.gitignore` (the capture/keystore ignores already exist; this adds Python and the Phase 0 raw dir):

```gitignore

# Phase 0 Python tooling (ef-ble-reverse runs on Windows; our tools run in WSL)
.venv/
__pycache__/
*.pyc

# ef-ble-reverse device-auth artifact; never commit
login_key.bin

# Raw connect.py captures may contain the User ID, serials, and MACs.
# Only scrubbed fixtures under tests/fixtures/protocol/ are committed.
# Ignore the dir CONTENTS (not the dir) so the .gitkeep negation works;
# git cannot re-include a file inside an excluded directory.
/tools/phase0/captures-raw/*
!/tools/phase0/captures-raw/.gitkeep
```

- [ ] **Step 2: Force-keep the raw-capture directory without committing its contents**

The dir is ignored, but Tim needs it to exist as a drop target. Create a kept placeholder that is explicitly un-ignored:

```bash
mkdir -p /home/tim/wattson/tools/phase0/captures-raw
printf '%s\n' '# This directory is gitignored. Tim drops raw connect.py logs here;' \
  '# the agent scrubs them into tests/fixtures/protocol/. Nothing here is committed.' \
  > /home/tim/wattson/tools/phase0/captures-raw/.gitkeep
```

The dir-contents ignore plus negation in Step 1 already keeps only this placeholder tracked.

- [ ] **Step 3: Write the Phase 0 runbook README**

Create `tools/phase0/README.md` with the actor/host split and a one-screen overview (the detailed capture steps live in Tasks 3-4; this is the map):

```markdown
# Phase 0 tooling

Proves the EcoFlow BLE "V2" handshake on real hardware and captures golden
fixtures, before any Kotlin. See the full plan in
`docs/superpowers/plans/2026-06-03-phase-0-dev-env-and-protocol-proof.md`.

## Where things run

WSL2 has no Bluetooth, so BLE work runs on Windows; data work runs in WSL.

| Step | Host | Why |
| --- | --- | --- |
| `fetch_user_id.py` (get User ID) | WSL | HTTPS only, no BLE |
| `scrub_capture.py` (make fixtures) | WSL | pure data |
| unittest for both tools | WSL | pure Python |
| `ef-ble-reverse` clone + venv | Windows | needs the BLE adapter |
| `login_key_gen.py` | Windows | part of upstream tooling |
| `connect.py` scan / handshake / capture | Windows | needs the BLE adapter |

## Secrets rule

The User ID, EcoFlow credentials, device serials, BLE MACs, and `login_key.bin`
never get committed. Raw captures go in `captures-raw/` (gitignored). Only
scrubbed output under `tests/fixtures/protocol/` is committed.
```

- [ ] **Step 4: Write the fixtures README**

Create `tests/fixtures/protocol/README.md`:

```markdown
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
```

- [ ] **Step 5: Commit**

```bash
cd /home/tim/wattson
git add .gitignore tools/phase0/README.md tools/phase0/captures-raw/.gitkeep tests/fixtures/protocol/README.md
git commit -m "Phase 0: scaffold tooling layout, gitignore, fixture format"
```

---

## Task 2: EcoFlow User-ID login script (TDD on the pure functions)

**Host/actor:** [WSL · agent] writes and tests; [WSL · Tim] runs once with real credentials.

This script does a single HTTPS login to EcoFlow and prints the User ID. It is ported from `ha-ef-ble`'s `custom_components/ef_ble/eflib/login.py` (`EcoFlowLogin.login`): POST to `https://<region-host>/auth/login`, JSON body with a base64-encoded password, User ID read from `data.user.userId`. No BLE, so it runs in WSL.

**Environment note (deviation from original draft):** the system Python in WSL is 3.8 with no `venv` module and only pip 20.0.2, and `sudo` needs a password. Rather than installing packages, these tools use the **Python standard library only** (`urllib` for HTTPS, `unittest` for tests). No `requirements.txt`, no virtualenv, no pip. Tests run with `python3 -m unittest`.

**Files:**
- Create: `/home/tim/wattson/tools/phase0/fetch_user_id.py`
- Test: `/home/tim/wattson/tools/phase0/tests/test_fetch_user_id.py`

- [ ] **Step 1: Write the failing tests (stdlib unittest)**

Create `tools/phase0/tests/test_fetch_user_id.py`:

```python
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from fetch_user_id import build_login_body, extract_user_id


class ExtractUserIdTests(unittest.TestCase):
    def test_reads_nested_field(self):
        response = {"code": "0", "data": {"user": {"userId": "1234567890123456789"}}}
        self.assertEqual(extract_user_id(response), "1234567890123456789")

    def test_raises_on_bad_credentials(self):
        response = {"code": "1", "message": "account not exist", "data": None}
        with self.assertRaises(ValueError):
            extract_user_id(response)


class BuildLoginBodyTests(unittest.TestCase):
    def test_base64_encodes_password_and_uses_email(self):
        body = build_login_body("tim@example.com", "hunter2")
        self.assertEqual(body["email"], "tim@example.com")
        self.assertNotIn("phone", body)
        self.assertEqual(body["password"], "aHVudGVyMg==")  # base64("hunter2")
        self.assertEqual(body["userType"], "ECOFLOW")

    def test_uses_phone_for_non_email_identifier(self):
        body = build_login_body("+31612345678", "pw")
        self.assertEqual(body["phone"], "+31612345678")
        self.assertNotIn("email", body)


if __name__ == "__main__":
    unittest.main()
```

- [ ] **Step 2: Run the tests to verify they fail**

```bash
cd /home/tim/wattson/tools/phase0
python3 -m unittest discover -s tests -v
```

Expected: FAIL with `ModuleNotFoundError: No module named 'fetch_user_id'` (or import error for the not-yet-defined functions).

- [ ] **Step 3: Write the implementation (stdlib urllib)**

Create `tools/phase0/fetch_user_id.py`:

```python
#!/usr/bin/env python3
"""Fetch the EcoFlow account User ID for Phase 0 protocol proving.

Credentials are entered at an interactive prompt, used once for a single HTTPS
login call to EcoFlow, and never stored or written to disk. The only output is
the User ID printed to stdout. Do NOT commit the User ID.

Ported from ha-ef-ble custom_components/ef_ble/eflib/login.py. Standard library
only (no third-party deps), so it runs on the system Python in WSL with no
virtualenv. HTTPS only; no Bluetooth needed.
"""
import argparse
import base64
import getpass
import json
import urllib.error
import urllib.request

# Region-specific API hosts. AUTO tries them in order until one returns a
# userId. EU (api-e) first since this account is in the Netherlands. If a
# different region is ever needed, confirm the full host list against the
# Region enum in ha-ef-ble custom_components/ef_ble/eflib/login.py.
BASE_URLS_BY_REGION = {
    "EU": ["api-e.ecoflow.com"],
    "GLOBAL": ["api.ecoflow.com"],
    "AUTO": ["api-e.ecoflow.com", "api.ecoflow.com"],
}


def build_login_body(identifier: str, password: str) -> dict:
    encoded_password = base64.b64encode(password.encode()).decode()
    body = {
        "scene": "IOT_APP",
        "appVersion": "1.0.0",
        "password": encoded_password,
        "oauth": {"bundleId": "com.ef.EcoFlow"},
        "userType": "ECOFLOW",
    }
    if "@" in identifier:
        body["email"] = identifier
    else:
        body["phone"] = identifier
    return body


def extract_user_id(response_json: dict) -> str:
    """Pull data.user.userId out of an EcoFlow login response, or raise."""
    try:
        return response_json["data"]["user"]["userId"]
    except (KeyError, TypeError) as error:
        message = response_json.get("message") if isinstance(response_json, dict) else None
        raise ValueError(f"No userId in response (message: {message!r})") from error


def post_login(base_url: str, body: dict) -> dict:
    """POST the login body to one host and return the parsed JSON response."""
    request = urllib.request.Request(
        url=f"https://{base_url}/auth/login",
        data=json.dumps(body).encode(),
        headers={"Accept": "application/json", "Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(request, timeout=15) as response:
        return json.loads(response.read().decode())


def login(identifier: str, password: str, region: str) -> str:
    body = build_login_body(identifier, password)
    last_error = None
    for base_url in BASE_URLS_BY_REGION[region]:
        try:
            return extract_user_id(post_login(base_url, body))
        except (urllib.error.URLError, ValueError, json.JSONDecodeError) as error:
            last_error = error
            continue
    raise SystemExit(f"Login failed against all hosts for region {region}: {last_error}")


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Fetch EcoFlow User ID (printed to stdout, never stored)."
    )
    parser.add_argument("--region", choices=sorted(BASE_URLS_BY_REGION), default="AUTO")
    parser.add_argument("--email", help="Account email or phone. Omitted -> prompted.")
    arguments = parser.parse_args()

    identifier = arguments.email or input("EcoFlow email or phone: ").strip()
    password = getpass.getpass("EcoFlow password (not echoed, not stored): ")
    print(login(identifier, password, arguments.region))


if __name__ == "__main__":
    main()
```

- [ ] **Step 4: Run the tests to verify they pass**

```bash
cd /home/tim/wattson/tools/phase0
python3 -m unittest discover -s tests -v
```

Expected: `Ran 4 tests` / `OK`.

- [ ] **Step 5: Commit (script + tests only; never the User ID)**

```bash
cd /home/tim/wattson
git add tools/phase0/fetch_user_id.py tools/phase0/tests/test_fetch_user_id.py
git commit -m "Phase 0: local EcoFlow login script to fetch User ID (stdlib only)"
```

- [ ] **Step 6: [WSL · Tim] Run it once to obtain the User ID**

```bash
cd /home/tim/wattson/tools/phase0
python3 fetch_user_id.py
```

Enter the EcoFlow account email and password at the prompts. Expected: a single long numeric string (the User ID) printed.

If it errors against all hosts, re-run with an explicit region, e.g. `python3 fetch_user_id.py --region EU`.

**Hand-off:** Tim keeps the printed User ID for Task 4 (it is passed to `connect.py` on Windows). Do NOT paste it into any committed file, commit message, or this plan. It also must not be echoed back into the chat transcript more than necessary.

---

## Task 3: Windows BLE environment + upstream tooling (go/no-go scan)

**Host/actor:** [Windows · Tim]. The agent cannot run these; it provides this runbook and waits for the result.

This sets up `ef-ble-reverse` on Windows and confirms bleak can see the EcoFlow devices. The scan listing the `EF-*` devices is the first go/no-go: it proves bleak's WinRT backend drives the laptop's Bluetooth.

**Files:** none in the repo (upstream tooling lives outside `~/wattson`, on the Windows filesystem).

- [ ] **Step 1: Install Python for Windows**

Install Python 3.11 or newer from python.org (tick "Add python.exe to PATH"). Verify in PowerShell:

```powershell
python --version
```

Expected: `Python 3.11.x` or newer.

- [ ] **Step 2: Clone ef-ble-reverse to a Windows path**

```powershell
mkdir C:\dev
cd C:\dev
git clone https://github.com/rabits/ef-ble-reverse.git
cd ef-ble-reverse
```

- [ ] **Step 3: Create a venv and install upstream deps**

```powershell
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
```

Expected: installs `bleak` and the protobuf deps without error. `bleak` on Windows uses the WinRT backend automatically; no bluez needed.

- [ ] **Step 4: Generate the device-auth login key**

```powershell
python .\util\login_key_gen.py
```

Expected: creates `login_key.bin` in the repo dir. (This file is a secret; it stays on Windows and is never copied into `~/wattson`.)

- [ ] **Step 5: Confirm the laptop's Bluetooth is on, then scan (GO/NO-GO)**

Turn on Bluetooth in Windows. Make sure the official EcoFlow app is fully closed on every device (one BLE connection per device; the app will block ours). Then:

```powershell
python .\connect.py
```

Expected: with no arguments, `connect.py` scans (~4s) and lists discovered EcoFlow devices (it filters on manufacturer data key `0xb5b5`). The Delta 3 Plus and the Alternator Charger should appear with their Bluetooth addresses.

**Go/no-go:** If both devices are listed, bleak-on-Windows works; proceed to Task 4. If nothing lists, STOP and report to the agent: check Bluetooth is on, the EcoFlow app is closed, and the devices are powered and in range. Do not proceed to fixtures until the scan works.

- [ ] **Step 6: [Windows · Tim] Record the two Bluetooth addresses**

Note the Delta 3 Plus address and the Alternator address from the scan output. They are needed in Task 4. (Addresses/MACs are treated as identifiers: they may be mentioned to the agent for the capture run but are scrubbed out of any committed fixture.)

---

## Task 4: Handshake proof + raw capture on real hardware

**Host/actor:** [Windows · Tim]. This is the core de-risking step: does the V2 handshake authenticate on Tim's actual firmware, and what do the decrypted readings look like.

**Files:**
- Output (Windows, then copied into the gitignored WSL dir): `tools/phase0/captures-raw/delta3plus.log`, `tools/phase0/captures-raw/alternator.log`

- [ ] **Step 1: Run the handshake + capture for the Delta 3 Plus**

In the activated venv on Windows, run `connect.py` with the User ID (Task 2) and the Delta 3 address (Task 3), teeing stdout to a log file. `connect.py` reads `USER_ID` from `sys.argv[1]` and `ADDRESS` from `sys.argv[2]`; auth is `MD5(USER_ID + device_serial)` performed internally after the ECDH key exchange.

```powershell
python .\connect.py <USER_ID> <DELTA3_ADDRESS> 2>&1 | Tee-Object -FilePath C:\dev\ef-ble-reverse\delta3plus.log
```

Let it run ~30-60s so several heartbeats are captured, then stop with Ctrl+C.

**Success criteria (the handshake works on this firmware):**
- Lines showing the auth sequence complete (no auth-failure/disconnect loop).
- `ParseEncPackets: decrypted payload: b'...'` lines appearing repeatedly (decrypted heartbeats).
- A visible battery percentage in the decoded output.

If auth fails (immediate disconnect, no decrypted payloads), STOP and report the exact log to the agent. This is the risk Phase 0 exists to surface; a failure here changes the whole project plan and must not be papered over.

- [ ] **Step 2: Note the firmware version and the time-to-full / runtime field**

From the decoded output, record: the Delta 3 Plus firmware version, the battery %, throughput watts, and whether a time-to-full / runtime value is reported directly (this resolves a spec open question). If it is not reported directly, note which raw fields are present so Phase 2 can decide whether to derive it.

- [ ] **Step 3: Repeat for the Alternator Charger**

```powershell
python .\connect.py <USER_ID> <ALTERNATOR_ADDRESS> 2>&1 | Tee-Object -FilePath C:\dev\ef-ble-reverse\alternator.log
```

Same success criteria. Record whether the charging on/off state and throughput watts are visible.

- [ ] **Step 4: Copy the raw logs into the gitignored WSL drop dir**

The Windows `C:\dev` path is visible from WSL at `/mnt/c/dev`. Copy (do not move; keep the Windows originals until fixtures are verified):

```bash
cp /mnt/c/dev/ef-ble-reverse/delta3plus.log /home/tim/wattson/tools/phase0/captures-raw/delta3plus.log
cp /mnt/c/dev/ef-ble-reverse/alternator.log /home/tim/wattson/tools/phase0/captures-raw/alternator.log
```

Expected: both files present under `captures-raw/` (gitignored; never committed).

- [ ] **Step 5: [WSL · agent] Confirm the capture format matches the scrubber's expectations**

Before building the scrubber, check the real log against the assumed pattern (`decrypted payload: b'...'`):

```bash
grep -c "decrypted payload" /home/tim/wattson/tools/phase0/captures-raw/delta3plus.log
```

Expected: a non-zero count. If zero, inspect the log to find the actual decrypted-payload line format and adjust the `PAYLOAD_LINE` regex in Task 5 Step 5 accordingly (the upstream `print` format is the source of truth; the regex must match it).

---

## Task 5: Fixture scrubber (TDD)

**Host/actor:** [WSL · agent]. Pure data; the one substantial code artifact of the phase.

Turns a raw `connect.py` stdout log into committable golden fixtures: extracts each decrypted payload (a Python `bytes` repr) as hex and redacts any User ID, serial number, or MAC address.

**Files:**
- Create: `/home/tim/wattson/tools/phase0/scrub_capture.py`
- Test: `/home/tim/wattson/tools/phase0/tests/test_scrub_capture.py`

- [ ] **Step 1: Write the failing tests**

Create `tools/phase0/tests/test_scrub_capture.py`:

```python
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from scrub_capture import parse_payloads, redact_bytes


class ParsePayloadsTests(unittest.TestCase):
    def test_extracts_bytes_from_repr_lines(self):
        log = (
            "some noise\n"
            "ParseEncPackets: decrypted payload: b'\\x01\\x02ABC'\n"
            "more noise\n"
            'ParseEncPackets: decrypted payload: b"\\x03zzz"\n'
        )
        self.assertEqual(parse_payloads(log), [b"\x01\x02ABC", b"\x03zzz"])

    def test_returns_empty_when_no_payload_lines(self):
        self.assertEqual(parse_payloads("just\nlogging\nnoise\n"), [])


class RedactBytesTests(unittest.TestCase):
    def test_removes_user_id_serial_and_mac(self):
        payload = b"head USERID123 mid SERIAL999 tail aa:bb:cc:dd:ee:ff end"
        out = redact_bytes(payload, [b"USERID123", b"SERIAL999"])
        self.assertNotIn(b"USERID123", out)
        self.assertNotIn(b"SERIAL999", out)
        self.assertNotIn(b"aa:bb:cc:dd:ee:ff", out)
        self.assertIn(b"<REDACTED>", out)
        self.assertIn(b"<MAC>", out)

    def test_ignores_empty_secrets(self):
        payload = b"clean payload"
        self.assertEqual(redact_bytes(payload, [b"", b"absent"]), b"clean payload")


if __name__ == "__main__":
    unittest.main()
```

- [ ] **Step 2: Run the tests to verify they fail**

```bash
cd /home/tim/wattson/tools/phase0
python3 -m unittest tests.test_scrub_capture -v
```

Expected: FAIL with `ModuleNotFoundError: No module named 'scrub_capture'`.

- [ ] **Step 3: Write the implementation**

Create `tools/phase0/scrub_capture.py`:

```python
#!/usr/bin/env python3
"""Scrub a raw connect.py capture into committable golden fixtures.

connect.py (ef-ble-reverse) logs decrypted payloads to stdout as Python bytes
reprs, e.g.:  ParseEncPackets: decrypted payload: b'\\x01\\x02...'

This extracts those payloads, redacts account identifiers (User ID, device
serial numbers, BLE MAC addresses) that may appear in the bytes, and writes
one hex fixture per payload plus a manifest.

Standard library only (no third-party deps). Raw captures live under
tools/phase0/captures-raw/ (gitignored). Only the scrubbed output under
tests/fixtures/protocol/ is committed.
"""
import argparse
import ast
import json
import re
from pathlib import Path

# Matches the upstream print: ...decrypted payload: b'...'  (single or double
# quoted). Confirm against the real log in Task 4 Step 5 before relying on it.
PAYLOAD_LINE = re.compile(r"decrypted payload:\s*(b(['\"]).*?\2)\s*$")
MAC_ADDRESS = re.compile(rb"(?i)(?:[0-9a-f]{2}:){5}[0-9a-f]{2}")


def parse_payloads(log_text: str) -> list:
    """Return the list of decrypted payloads (bytes) found in a capture log."""
    payloads = []
    for line in log_text.splitlines():
        match = PAYLOAD_LINE.search(line)
        if match:
            payloads.append(ast.literal_eval(match.group(1)))
    return payloads


def redact_bytes(payload: bytes, secrets: list) -> bytes:
    """Replace each secret and any MAC address in payload with placeholders."""
    redacted = payload
    for secret in secrets:
        if secret:
            redacted = redacted.replace(secret, b"<REDACTED>")
    redacted = MAC_ADDRESS.sub(b"<MAC>", redacted)
    return redacted


def scrub(log_text: str, secrets: list) -> list:
    """Parse and redact every payload in a log. Returns list of redacted bytes."""
    return [redact_bytes(payload, secrets) for payload in parse_payloads(log_text)]


def main() -> None:
    parser = argparse.ArgumentParser(description="Scrub a connect.py log into golden fixtures.")
    parser.add_argument("--raw", required=True, help="Path to the raw connect.py log.")
    parser.add_argument("--device", required=True, help="Device key, e.g. delta3plus.")
    parser.add_argument("--firmware", required=True, help="Firmware version string.")
    parser.add_argument("--user-id", required=True, help="User ID to redact.")
    parser.add_argument("--serial", action="append", default=[], help="Serial to redact (repeatable).")
    parser.add_argument(
        "--out",
        default="tests/fixtures/protocol",
        help="Fixture output root (relative to repo root).",
    )
    arguments = parser.parse_args()

    secrets = [arguments.user_id.encode()] + [serial.encode() for serial in arguments.serial]
    log_text = Path(arguments.raw).read_text(errors="replace")
    redacted_payloads = scrub(log_text, secrets)

    out_dir = Path(arguments.out) / arguments.device
    out_dir.mkdir(parents=True, exist_ok=True)
    for index, payload in enumerate(redacted_payloads, start=1):
        (out_dir / f"payload-{index:04d}.hex").write_text(payload.hex())

    manifest = {
        "device": arguments.device,
        "firmware": arguments.firmware,
        "source": Path(arguments.raw).name,
        "payload_count": len(redacted_payloads),
        "scrubbed": True,
        "notes": "Real decrypted payloads; User ID, serials, and MACs redacted.",
    }
    (out_dir / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
    print(f"Wrote {len(redacted_payloads)} fixtures to {out_dir}")


if __name__ == "__main__":
    main()
```

- [ ] **Step 4: Run the tests to verify they pass**

```bash
cd /home/tim/wattson/tools/phase0
python3 -m unittest discover -s tests -v
```

Expected: `Ran 8 tests` / `OK` (both the login and scrubber suites).

- [ ] **Step 5: Commit (scrubber + tests; no fixtures yet)**

```bash
cd /home/tim/wattson
git add tools/phase0/scrub_capture.py tools/phase0/tests/test_scrub_capture.py
git commit -m "Phase 0: capture scrubber for golden protocol fixtures"
```

---

## Task 6: Produce, verify, and commit golden fixtures

**Host/actor:** [WSL · agent], using Tim's real captures from Task 4 and the User ID / serials he provides for redaction.

**Files:**
- Create (committed): `tests/fixtures/protocol/delta3plus/payload-*.hex`, `tests/fixtures/protocol/delta3plus/manifest.json`
- Create (committed): `tests/fixtures/protocol/alternator/payload-*.hex`, `tests/fixtures/protocol/alternator/manifest.json`

- [ ] **Step 1: Scrub the Delta 3 Plus capture**

Tim provides the User ID and the device serial(s) for redaction (kept out of the repo). Run:

```bash
cd /home/tim/wattson
python3 tools/phase0/scrub_capture.py \
  --raw tools/phase0/captures-raw/delta3plus.log \
  --device delta3plus \
  --firmware "<DELTA3_FW_FROM_TASK_4>" \
  --user-id "<USER_ID>" \
  --serial "<DELTA3_SERIAL>"
```

Expected: `Wrote N fixtures to tests/fixtures/protocol/delta3plus`.

- [ ] **Step 2: Scrub the Alternator capture**

```bash
cd /home/tim/wattson
python3 tools/phase0/scrub_capture.py \
  --raw tools/phase0/captures-raw/alternator.log \
  --device alternator \
  --firmware "<ALTERNATOR_FW_FROM_TASK_4>" \
  --user-id "<USER_ID>" \
  --serial "<ALTERNATOR_SERIAL>"
```

Expected: `Wrote N fixtures to tests/fixtures/protocol/alternator`.

- [ ] **Step 3: Verify zero secret leakage in the committed output**

Grep the fixtures for the User ID, each serial, and any MAC pattern. The User ID and serials are ASCII; check both the literal text and its hex form (the scrubber redacts the bytes, but the hex files must be re-checked directly):

```bash
cd /home/tim/wattson
USER_ID="<USER_ID>"; SERIAL="<DELTA3_SERIAL>"
grep -r -i -e "$USER_ID" -e "$(printf '%s' "$USER_ID" | xxd -p | tr -d '\n')" \
  -e "$SERIAL" -e "$(printf '%s' "$SERIAL" | xxd -p | tr -d '\n')" \
  tests/fixtures/protocol/ && echo "LEAK FOUND - DO NOT COMMIT" || echo "clean: no secrets in fixtures"
```

Expected: `clean: no secrets in fixtures`. If a leak is found, fix the redaction (add the missing identifier to `--serial`, or extend the scrubber) and re-run Steps 1-3. Do not commit until clean. Repeat the grep with the Alternator serial.

- [ ] **Step 4: Commit the scrubbed fixtures**

```bash
cd /home/tim/wattson
git add tests/fixtures/protocol/delta3plus tests/fixtures/protocol/alternator
git commit -m "Phase 0: real captured golden fixtures for Delta 3 Plus and Alternator"
```

---

## Task 7: Android toolchain verification + Phase 0 findings doc

**Host/actor:** [WSL · agent] verifies the SDK and writes the findings; [WSL · Tim] only if Android Studio itself needs installing.

**Files:**
- Create: `docs/design/phase-0-findings.md`

- [ ] **Step 1: Verify the existing Android SDK**

```bash
~/Android/Sdk/platform-tools/adb version
~/Android/Sdk/cmdline-tools/latest/bin/sdkmanager --list_installed
```

Expected: `adb` prints a version; `sdkmanager` lists installed packages (at minimum `platform-tools`). Record what is present.

- [ ] **Step 2: Ensure a build-ready platform + build-tools are installed**

VERIFIED 2026-06-03: already complete, no install needed. `sdkmanager --list_installed` reports platform-tools 37, build-tools 34.0.0 / 35.0.0 / 36.0.0, platforms android-30 / 33 / 34 / 35 / 36, NDK 28.2.13676358, CMake 3.22.1, and JDK 17 is on PATH. Phase 1 has everything it needs. (Android Studio GUI status is not required for Phase 0; note it for Tim only if he wants the IDE for Phase 1.)

- [ ] **Step 3: Write the Phase 0 findings doc**

Create `docs/design/phase-0-findings.md`, filling every bracket from the real results of Tasks 3-6. This doc is the output of record that shapes Phases 1-5:

```markdown
# Phase 0 findings

Date: <DATE>

## Handshake on real firmware

- Delta 3 Plus: handshake <CONFIRMED | FAILED> on firmware <VERSION>. <one line of detail>
- Alternator Charger: handshake <CONFIRMED | FAILED> on firmware <VERSION>. <one line of detail>

Conclusion: the ef-ble V2 port <is | is not> viable on our hardware. <implication for Phase 1>

## Readings observed

- Delta 3 Plus: battery % <yes/no>, throughput W <yes/no>, time-to-full/runtime <reported directly | must be derived from: FIELDS>.
- Alternator Charger: charging on/off <yes/no>, throughput W <yes/no>.

Resolves the spec open question on time-to-full: <answer>.

## Golden fixtures

- tests/fixtures/protocol/delta3plus/ — <N> payloads, firmware <VERSION>.
- tests/fixtures/protocol/alternator/ — <N> payloads, firmware <VERSION>.
- Verified secret-free (User ID, serials, MACs redacted; grep-clean).

## Toolchain

- Android SDK at ~/Android/Sdk: platform-tools <version>, platforms <list>, build-tools <list>.
- Android Studio GUI: <installed | to install by Tim>.

## TODO carried into Phase 1

- Check ef-ble-reverse's license for compatibility before porting any of its code into this MIT repo.
- <any surprises from the capture, e.g. unexpected framing, reconnect behaviour>.
```

- [ ] **Step 4: Commit the findings doc**

```bash
cd /home/tim/wattson
git add docs/design/phase-0-findings.md
git commit -m "Phase 0: findings - handshake result, fixtures, toolchain"
```

---

## Self-Review

**Spec coverage (Phase 0 scope from the design doc + HANDOFF):**
- "Install Android Studio + Android SDK" -> Task 7 (SDK already present; verifies and fills platform/build-tools; flags Studio GUI). Covered.
- "Run Python ef-ble against real Delta 3 + Alternator, confirm handshake on our firmware" -> Tasks 3-4. Covered.
- "Capture real packet traces as golden fixtures, scrubbed" -> Tasks 5-6, with a dedicated leak-verification step. Covered.
- "Obtain the User ID" -> Task 2 (local login script). Covered.
- "Explicit about what Tim runs vs what the agent writes" -> every task and step carries a [host · actor] tag; the runbook README repeats the split. Covered.
- Spec open question on time-to-full -> Task 4 Step 2 records it; findings doc resolves it. Covered.

**Placeholder scan:** Bracketed values (`<USER_ID>`, `<DELTA3_FW_FROM_TASK_4>`, `<DATE>`, etc.) are real data that only exists after the live capture; they are inputs to fill at execution, not vague TODOs, and each has a named source (the task that produces it). The one assumption that could drift is the `decrypted payload: b'...'` log format; Task 4 Step 5 verifies it against the real log and Task 5's regex comment points at the upstream `print` as the source of truth. No banned "add error handling" / "TBD" placeholders remain.

**Type consistency:** Login script exposes `build_login_body`, `extract_user_id`, `login`, `main`; tests import exactly those. Scrubber exposes `parse_payloads`, `redact_bytes`, `scrub`, `main`; tests import `parse_payloads` and `redact_bytes`. The scrubber CLI flags (`--raw`, `--device`, `--firmware`, `--user-id`, `--serial`, `--out`) match the invocations in Task 6. Consistent.

**Known judgement calls (flagged honestly):**
- The fixtures are captured *decrypted* payloads, which validate the L3 protobuf decode. They do not golden-vector the L2 crypto handshake (its session key is ephemeral per connection, so it is validated live on-device in Phase 1, not by a stored vector). This matches the spec's split of "golden vectors for decode" vs "manual on-device for transport."
- The exact EcoFlow per-region host list is modelled on EU + global with an AUTO fallback; if Tim's account is in another region the script comment points at the upstream Region enum to extend it.
