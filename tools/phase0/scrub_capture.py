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
import json
import re
from pathlib import Path

# connect.py logs each decrypted payload as a single-quoted hex string, e.g.:
#   7C:2C:...: ParseEncPackets: decrypted payload: 'aa030200f4...'
# Verified against real Delta 3 / Alternator captures (2026-06-03).
PAYLOAD_LINE = re.compile(r"decrypted payload:\s*'([0-9a-fA-F]+)'")
MAC_ADDRESS = re.compile(rb"(?i)(?:[0-9a-f]{2}:){5}[0-9a-f]{2}")


def parse_payloads(log_text: str) -> list:
    """Return the list of decrypted payloads (bytes) found in a capture log."""
    payloads = []
    for line in log_text.splitlines():
        match = PAYLOAD_LINE.search(line)
        if match:
            payloads.append(bytes.fromhex(match.group(1)))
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
