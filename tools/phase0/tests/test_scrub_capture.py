import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from scrub_capture import parse_payloads, redact_bytes


class ParsePayloadsTests(unittest.TestCase):
    def test_extracts_bytes_from_hex_string_lines(self):
        # Real connect.py format: a single-quoted hex string.
        log = (
            "some noise\n"
            "AA:BB:CC:11:22:33: ParseEncPackets: decrypted payload: 'aa030200f40e'\n"
            "more noise\n"
            "AA:BB:CC:44:55:66: ParseEncPackets: decrypted payload: 'DEADbeef'\n"
        )
        self.assertEqual(
            parse_payloads(log),
            [bytes.fromhex("aa030200f40e"), bytes.fromhex("deadbeef")],
        )

    def test_ignores_non_payload_hex_lines(self):
        # "Sending:" and "ParseSimple:" lines also carry hex but are not payloads.
        log = (
            "AA:BB:CC:11:22:33: Sending: '5a5a00012c000100c6'\n"
            "AA:BB:CC:11:22:33: ParseSimple: '5a5a00012d000100'\n"
        )
        self.assertEqual(parse_payloads(log), [])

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
