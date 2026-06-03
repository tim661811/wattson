import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from secret_scan import added_lines_by_file, find_secrets


def mac(first_half, second_half):
    """Build a MAC-shaped string from halves so this test file never contains one verbatim
    (the hook scans this file's own added lines when the tests are committed)."""
    return first_half + ":" + second_half


class FindSecretsTests(unittest.TestCase):
    def test_detects_a_mac_address(self):
        findings = find_secrets(["device at " + mac("10:20:30", "40:50:60") + " responded"])
        self.assertEqual(1, len(findings))
        self.assertEqual("mac address", findings[0].reason)

    def test_allows_placeholder_macs(self):
        findings = find_secrets(["synthetic " + mac("AA:BB:CC", "11:22:33")])
        self.assertEqual([], findings)

    def test_detects_a_user_id_shaped_number(self):
        findings = find_secrets(["user_id=9876543210987654321"])
        self.assertEqual(1, len(findings))
        self.assertEqual("user-id-shaped number", findings[0].reason)

    def test_allows_the_canonical_synthetic_user_id(self):
        self.assertEqual([], find_secrets(["val userId = \"1234567890123456789\""]))

    def test_ignores_shorter_and_longer_digit_runs(self):
        self.assertEqual([], find_secrets(["timestamp 1717406400000", "uuid 12345678901234567890123"]))

    def test_detects_exact_secrets_case_insensitively(self):
        findings = find_secrets(
            ["val serial = \"p351zebrazebra01\""],
            exact_secrets=["P351ZEBRAZEBRA01"],
        )
        self.assertEqual(1, len(findings))
        self.assertEqual("listed secret", findings[0].reason)

    def test_ignores_blank_exact_secret_entries(self):
        self.assertEqual([], find_secrets(["anything"], exact_secrets=["", "  "]))


class AddedLinesByFileTests(unittest.TestCase):
    def test_extracts_only_added_lines_per_file(self):
        diff = (
            "diff --git a/foo.kt b/foo.kt\n"
            "--- a/foo.kt\n"
            "+++ b/foo.kt\n"
            "@@ -1,2 +1,3 @@\n"
            "+added line one\n"
            "-removed line\n"
            "+added line two\n"
            "diff --git a/bar.md b/bar.md\n"
            "--- a/bar.md\n"
            "+++ b/bar.md\n"
            "@@ -0,0 +1 @@\n"
            "+only line\n"
        )
        self.assertEqual(
            {"foo.kt": ["added line one", "added line two"], "bar.md": ["only line"]},
            added_lines_by_file(diff),
        )

    def test_skips_files_in_allowlisted_paths(self):
        diff = (
            "diff --git a/tools/git-hooks/tests/test_secret_scan.py b/tools/git-hooks/tests/test_secret_scan.py\n"
            "--- a/tools/git-hooks/tests/test_secret_scan.py\n"
            "+++ b/tools/git-hooks/tests/test_secret_scan.py\n"
            "@@ -0,0 +1 @@\n"
            "+contains " + mac("10:20:30", "40:50:60") + "\n"
        )
        self.assertEqual({}, added_lines_by_file(diff))


if __name__ == "__main__":
    unittest.main()
