import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from scrub_capture import parse_payloads, redact_bytes, select_payloads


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


class SelectPayloadsTests(unittest.TestCase):
    def test_dedupes_identical_payloads_preserving_order(self):
        payloads = [b"a", b"b", b"a", b"c", b"b"]
        self.assertEqual(select_payloads(payloads, 0), [b"a", b"b", b"c"])

    def test_keeps_all_unique_when_under_limit(self):
        payloads = [b"a", b"b", b"c"]
        self.assertEqual(select_payloads(payloads, 10), [b"a", b"b", b"c"])

    def test_caps_to_limit_keeping_head_and_sampling_rest(self):
        payloads = [bytes([n]) for n in range(100)]
        result = select_payloads(payloads, 10)
        self.assertEqual(len(result), 10)
        # First 5 (setup frames) are always kept.
        self.assertEqual(result[:5], [bytes([n]) for n in range(5)])
        # No duplicates, order preserved.
        self.assertEqual(len(set(result)), 10)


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
