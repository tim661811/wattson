"""Staged-diff secret scanner backing the pre-commit hook.

Two layers:
- Committed, high-precision patterns: MAC addresses (excluding the AA:BB:CC:*
  placeholder space reserved for synthetic test data) and 17-19-digit
  user-id-shaped numbers (excluding the canonical synthetic 1234567890123456789
  used in unit tests).
- Exact strings from the gitignored tools/git-hooks/local-secrets.txt (the real
  User ID, serials, MACs, device names), matched case-insensitively. The literal
  secrets never enter the repo; only this scanning logic does.

Paths under ALLOWED_PATH_PREFIXES are skipped: the scanner's own tests must
contain secret-shaped strings to test against.
"""

import re
from collections import namedtuple

Finding = namedtuple("Finding", ["reason", "match_text", "line_text"])

MAC_ADDRESS_PATTERN = re.compile(r"\b[0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5}\b")
PLACEHOLDER_MAC_PREFIX = "aa:bb:cc:"

USER_ID_SHAPED_PATTERN = re.compile(r"(?<!\d)\d{17,19}(?!\d)")
SYNTHETIC_USER_ID = "1234567890123456789"

ALLOWED_PATH_PREFIXES = ("tools/git-hooks/tests/",)


def find_secrets(lines, exact_secrets=()):
    """Scan text lines; returns a Finding per hit."""
    findings = []
    lowered_secrets = [secret.strip().lower() for secret in exact_secrets if secret.strip()]
    for line in lines:
        lowered_line = line.lower()
        for lowered_secret in lowered_secrets:
            if lowered_secret in lowered_line:
                findings.append(Finding("listed secret", lowered_secret, line))
        for mac_match in MAC_ADDRESS_PATTERN.finditer(line):
            if not mac_match.group(0).lower().startswith(PLACEHOLDER_MAC_PREFIX):
                findings.append(Finding("mac address", mac_match.group(0), line))
        for digits_match in USER_ID_SHAPED_PATTERN.finditer(line):
            if digits_match.group(0) != SYNTHETIC_USER_ID:
                findings.append(Finding("user-id-shaped number", digits_match.group(0), line))
    return findings


def added_lines_by_file(diff_text):
    """Map file path -> lines added by a `git diff --cached -U0` style diff."""
    added_by_file = {}
    current_file = None
    for raw_line in diff_text.splitlines():
        if raw_line.startswith("+++ b/"):
            path = raw_line[len("+++ b/"):]
            current_file = None if path.startswith(ALLOWED_PATH_PREFIXES) else path
        elif raw_line.startswith("+++ "):
            current_file = None  # /dev/null or unusual target
        elif raw_line.startswith("+") and not raw_line.startswith("+++") and current_file is not None:
            added_by_file.setdefault(current_file, []).append(raw_line[1:])
    return added_by_file
