# Git hooks — secret scanning

Pre-commit hook that blocks staged changes containing secrets, in two layers:

1. **Domain scanner** (`secret_scan.py`, tested in `tests/`): MAC addresses,
   17-19-digit user-id-shaped numbers, and exact matches from the gitignored
   `local-secrets.txt` (the real User ID, device serials, MACs, device names —
   one per line; the literals never enter the repo).
2. **gitleaks** (generic credentials: tokens, JWTs, private keys), when the
   `gitleaks` binary is installed. Skipped gracefully when absent.

## Activate (once per clone)

```
git config core.hooksPath tools/git-hooks
```

Optionally install gitleaks (https://github.com/gitleaks/gitleaks/releases) on
your PATH for the generic-credential layer, and create
`tools/git-hooks/local-secrets.txt` with your own account identifiers.

## Conventions

- Synthetic MACs in committed test data must use the `AA:BB:CC:*` placeholder
  space; anything else MAC-shaped is blocked.
- The canonical synthetic User ID for tests is `1234567890123456789`; other
  17-19-digit runs are blocked.
- Files under `tools/git-hooks/tests/` are exempt (the scanner's own tests must
  contain secret-shaped strings).
- False positive? `git commit --no-verify`, then improve the scanner so the next
  one isn't.

Run the scanner's tests with:

```
python3 -m unittest discover -s tools/git-hooks/tests
```
