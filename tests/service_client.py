"""Signs the check scripts in to a running service (stdlib only)."""
from http.cookiejar import CookieJar
import os
from urllib.parse import urlencode
from urllib.request import HTTPCookieProcessor, Request, build_opener

INGEST_KEY = os.environ.get("TELEMETRY_INGEST_KEY", "dev-only-ingest-key")


class ServiceClient:
    """A signed-in session. The defaults are the operator account of the dev profile."""

    def __init__(self, base):
        self.base = base.rstrip("/")
        self.cookies = CookieJar()
        self.opener = build_opener(HTTPCookieProcessor(self.cookies))
        user = os.environ.get("TELEMETRY_USER", "operator")
        password = os.environ.get("TELEMETRY_PASSWORD", "operator")
        self.open("/login").close()
        form = urlencode({"username": user, "password": password}).encode()
        with self.open("/login", "POST", form) as response:
            if "/login" in response.url:
                raise SystemExit(f"Could not sign in as {user}: set TELEMETRY_USER and TELEMETRY_PASSWORD")

    def open(self, path, method="GET", data=None, headers=None, timeout=10):
        headers = dict(headers or {})
        token = next((c.value for c in self.cookies if c.name == "XSRF-TOKEN"), None)
        if method != "GET" and token:
            headers["X-XSRF-TOKEN"] = token
        return self.opener.open(Request(self.base + path, data=data, method=method, headers=headers), timeout=timeout)
