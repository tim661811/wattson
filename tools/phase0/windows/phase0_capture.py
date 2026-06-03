#!/usr/bin/env python3
"""Phase 0 capture orchestrator (runs on Windows, inside the ef-ble-reverse venv).

Scans for EcoFlow BLE devices (manufacturer id 0xB5B5), then drives the upstream
ef-ble-reverse connect.py against each one to prove the V2 handshake and capture
its decrypted-payload log. Writes the raw logs, a summary, and a gitignored
secrets file into the output dir (the WSL repo's tools/phase0/captures-raw/), so
the agent in WSL can scrub them into committable golden fixtures.

The raw logs and secrets.txt contain the User ID / serials; they land only in the
gitignored captures-raw/ and are scrubbed in WSL before anything is committed.
"""
import argparse
import asyncio
import re
import subprocess
import sys
import time
from pathlib import Path

from bleak import BleakScanner

ECOFLOW_MANUFACTURER_ID = 0xB5B5
PAYLOAD_MARKER = "decrypted payload"
PATCH_MARKER = "Wattson Phase 0 patch"

# connect.py only whitelists known SN prefixes; for unrecognized models (Delta 3
# 'P351', Alternator 'DC01') it leaves the serial None and then crashes right
# after auth (self._dev_sn.startswith / USER_ID + self._dev_sn). The handshake is
# model-agnostic, so accepting the advertised SN lets auth complete and data
# heartbeats flow. This is the exact upstream block we replace.
PATCH_ORIGINAL = (
    "        else:\n"
    '            print("%s: Unknown SN: %s" % (self._address, sn))'
)
PATCH_REPLACEMENT = (
    "        else:\n"
    "            # Wattson Phase 0 patch: handshake/auth is model-agnostic, but\n"
    "            # connect.py only whitelists known SN prefixes. Accept the\n"
    "            # advertised SN for unknown models so auth proceeds instead of\n"
    "            # crashing on a None serial.\n"
    '            self._sn = sn.decode("ASCII")\n'
    '            print("%s: Unknown SN (accepted by Wattson patch): %s" % (self._address, self._sn))'
)


def patch_connect_py(repo_dir: Path) -> None:
    """Idempotently patch upstream connect.py to accept unknown SN prefixes."""
    connect_path = repo_dir / "connect.py"
    source = connect_path.read_text(encoding="utf-8")
    if PATCH_MARKER in source:
        print("connect.py already patched.")
        return
    if PATCH_ORIGINAL not in source:
        print("WARNING: connect.py SN block not found; skipping patch (upstream format changed?)")
        return
    connect_path.write_text(source.replace(PATCH_ORIGINAL, PATCH_REPLACEMENT), encoding="utf-8")
    print("Patched connect.py to accept unknown SN prefixes (Delta 3 / Alternator).")


def sanitize(name: str) -> str:
    return re.sub(r"[^A-Za-z0-9._-]", "_", name) or "device"


async def scan_ecoflow_devices(scan_seconds: float) -> list:
    found = {}

    def callback(device, advertisement_data):
        if ECOFLOW_MANUFACTURER_ID in advertisement_data.manufacturer_data:
            found[device.address] = device.name or "EF-unknown"

    async with BleakScanner(detection_callback=callback):
        await asyncio.sleep(scan_seconds)
    return list(found.items())


def capture_device(repo_dir: Path, user_id: str, address: str, log_path: Path, duration: float) -> int:
    """Run connect.py against one device for `duration` seconds, logging to log_path.

    connect.py reads USER_ID from argv[1] and ADDRESS from argv[2]. Returns the
    number of decrypted-payload lines captured (0 means the handshake likely failed).
    """
    with open(log_path, "w", encoding="utf-8", errors="replace") as log_file:
        process = subprocess.Popen(
            [sys.executable, "connect.py", user_id, address],
            cwd=str(repo_dir),
            stdout=log_file,
            stderr=subprocess.STDOUT,
        )
        deadline = time.monotonic() + duration
        try:
            while time.monotonic() < deadline and process.poll() is None:
                time.sleep(0.5)
        finally:
            if process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    process.kill()
    return log_path.read_text(encoding="utf-8", errors="replace").count(PAYLOAD_MARKER)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo-dir", required=True, help="Path to the ef-ble-reverse clone.")
    parser.add_argument("--out", required=True, help="Output dir (the WSL captures-raw path).")
    parser.add_argument("--user-id", required=True)
    parser.add_argument("--scan-seconds", type=float, default=10.0)
    parser.add_argument("--capture-seconds", type=float, default=90.0)
    arguments = parser.parse_args()

    repo_dir = Path(arguments.repo_dir)
    out_dir = Path(arguments.out)
    out_dir.mkdir(parents=True, exist_ok=True)

    patch_connect_py(repo_dir)

    print(f"Scanning {arguments.scan_seconds:.0f}s for EcoFlow devices...")
    devices = asyncio.run(scan_ecoflow_devices(arguments.scan_seconds))
    if not devices:
        message = "No EcoFlow devices found. Is Bluetooth on and the official app closed?"
        print(message)
        (out_dir / "summary.txt").write_text(message + "\n")
        sys.exit(1)

    print(f"Found {len(devices)} device(s): " + ", ".join(f"{name} [{addr}]" for addr, name in devices))
    summary_lines = []
    secrets_lines = [f"user_id={arguments.user_id}"]
    for address, name in devices:
        log_path = out_dir / f"{sanitize(name)}.log"
        print(f"Capturing {name} [{address}] for {arguments.capture_seconds:.0f}s -> {log_path.name}")
        payload_count = capture_device(repo_dir, arguments.user_id, address, log_path, arguments.capture_seconds)
        verdict = "HANDSHAKE OK" if payload_count > 0 else "NO PAYLOADS (handshake may have failed)"
        print(f"  -> {payload_count} decrypted payloads. {verdict}")
        summary_lines.append(
            f"{name} [{address}]: {payload_count} decrypted payloads -> {verdict} (log: {log_path.name})"
        )
        secrets_lines.append(f"device: name={name} address={address}")

    (out_dir / "summary.txt").write_text("\n".join(summary_lines) + "\n")
    (out_dir / "secrets.txt").write_text("\n".join(secrets_lines) + "\n")
    print("\nDone. Wrote logs, summary.txt, and secrets.txt to:")
    print(f"  {out_dir}")
    print("Tell the agent the capture is done; it will scrub these in WSL.")


if __name__ == "__main__":
    main()
