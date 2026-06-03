#!/usr/bin/env python3
"""Fetch the EcoFlow account User ID for Phase 0 protocol proving.

Credentials are entered at an interactive prompt, used once for a single HTTPS
login call to EcoFlow, and never stored or written to disk. The only output is
the User ID printed to stdout. Do NOT commit the User ID.

Ported from ha-ef-ble custom_components/ef_ble/eflib/login.py. Standard library
only (no third-party deps), so it runs on the system Python in WSL with no
virtualenv. HTTPS only; no Bluetooth needed.
"""
import argparse
import base64
import getpass
import json
import urllib.error
import urllib.request

# Region-specific API hosts. AUTO tries them in order until one returns a
# userId. EU (api-e) first since this account is in the Netherlands. If a
# different region is ever needed, confirm the full host list against the
# Region enum in ha-ef-ble custom_components/ef_ble/eflib/login.py.
BASE_URLS_BY_REGION = {
    "EU": ["api-e.ecoflow.com"],
    "GLOBAL": ["api.ecoflow.com"],
    "AUTO": ["api-e.ecoflow.com", "api.ecoflow.com"],
}


def build_login_body(identifier: str, password: str) -> dict:
    encoded_password = base64.b64encode(password.encode()).decode()
    body = {
        "scene": "IOT_APP",
        "appVersion": "1.0.0",
        "password": encoded_password,
        "oauth": {"bundleId": "com.ef.EcoFlow"},
        "userType": "ECOFLOW",
    }
    if "@" in identifier:
        body["email"] = identifier
    else:
        body["phone"] = identifier
    return body


def extract_user_id(response_json: dict) -> str:
    """Pull data.user.userId out of an EcoFlow login response, or raise."""
    try:
        return response_json["data"]["user"]["userId"]
    except (KeyError, TypeError) as error:
        message = response_json.get("message") if isinstance(response_json, dict) else None
        raise ValueError(f"No userId in response (message: {message!r})") from error


def post_login(base_url: str, body: dict) -> dict:
    """POST the login body to one host and return the parsed JSON response."""
    request = urllib.request.Request(
        url=f"https://{base_url}/auth/login",
        data=json.dumps(body).encode(),
        headers={"Accept": "application/json", "Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(request, timeout=15) as response:
        return json.loads(response.read().decode())


def login(identifier: str, password: str, region: str) -> str:
    body = build_login_body(identifier, password)
    last_error = None
    for base_url in BASE_URLS_BY_REGION[region]:
        try:
            return extract_user_id(post_login(base_url, body))
        except (urllib.error.URLError, ValueError, json.JSONDecodeError) as error:
            last_error = error
            continue
    raise SystemExit(f"Login failed against all hosts for region {region}: {last_error}")


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Fetch EcoFlow User ID (printed to stdout, never stored)."
    )
    parser.add_argument("--region", choices=sorted(BASE_URLS_BY_REGION), default="AUTO")
    parser.add_argument("--email", help="Account email or phone. Omitted -> prompted.")
    arguments = parser.parse_args()

    identifier = arguments.email or input("EcoFlow email or phone: ").strip()
    password = getpass.getpass("EcoFlow password (not echoed, not stored): ")
    print(login(identifier, password, arguments.region))


if __name__ == "__main__":
    main()
