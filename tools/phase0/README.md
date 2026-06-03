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

## Running (WSL)

Standard library only, no virtualenv or pip needed:

```bash
cd tools/phase0
python3 -m unittest discover -s tests -v   # run all tool tests
python3 fetch_user_id.py                    # interactive: prints the User ID
```

## One-shot capture (Windows)

`windows/Invoke-Phase0Capture.ps1` does Tasks 3-4 in a single command: it
ensures a real Python (the Microsoft Store `python.exe` is only a stub), clones
+ builds `ef-ble-reverse`, generates the login key, then scans and captures
every EcoFlow device, writing logs + `summary.txt` + a gitignored `secrets.txt`
straight into `captures-raw/`. Run from Windows PowerShell:

```powershell
powershell -ExecutionPolicy Bypass -File "\\wsl.localhost\Ubuntu\home\tim\wattson\tools\phase0\windows\Invoke-Phase0Capture.ps1"
```

It prompts for the User ID. The only manual step is closing the official
EcoFlow app before it scans (one BLE connection per device).

## Secrets rule

The User ID, EcoFlow credentials, device serials, BLE MACs, and `login_key.bin`
never get committed. Raw captures go in `captures-raw/` (gitignored). Only
scrubbed output under `tests/fixtures/protocol/` is committed.
