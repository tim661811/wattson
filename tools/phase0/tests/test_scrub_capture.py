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
