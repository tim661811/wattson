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
