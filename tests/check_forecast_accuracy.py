"""Compare forecasts with what really happened, using a running service and the fleet simulator.

The script only reads. It remembers every forecast, waits until the metric really crosses its
limit, and reports how far off the forecasts were at different lead times.
Outside the dev profile set TELEMETRY_USER and TELEMETRY_PASSWORD.
"""

from __future__ import annotations

import argparse
from collections import defaultdict
from datetime import datetime
import json
from statistics import median
import time

from service_client import ServiceClient


def parse(timestamp: str) -> float:
    return datetime.fromisoformat(timestamp.replace("Z", "+00:00")).timestamp()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base_url", nargs="?", default="http://127.0.0.1:8080")
    parser.add_argument("--seconds", type=float, default=1260, help="how long to observe")
    parser.add_argument("--poll", type=float, default=2, help="seconds between requests")
    args = parser.parse_args()

    service = ServiceClient(args.base_url)
    forecasts = defaultdict(list)  # (sensor, metric) -> [(made at, expected, earliest, latest)]
    crossed = {}
    finish = time.monotonic() + args.seconds
    while time.monotonic() < finish:
        with service.open("/api/v1/fleet", timeout=5) as response:
            fleet = json.load(response)
        now = parse(fleet["generatedAt"])
        for sensor in fleet["sensors"]:
            for metric in sensor["metrics"]:
                key = sensor["sensorId"], metric["metric"]
                if key in crossed:
                    continue
                low, high = metric["min"], metric["max"]
                if (low is not None and metric["value"] < low) or (
                    high is not None and metric["value"] > high
                ):
                    crossed[key] = parse(sensor["lastSeen"])
                elif metric["forecast"]:
                    f = metric["forecast"]
                    latest = parse(f["latest"]) if f["latest"] else float("inf")
                    forecasts[key].append((now, parse(f["expectedAt"]), parse(f["earliest"]), latest))
        time.sleep(args.poll)

    for key in sorted(set(forecasts) | set(crossed)):
        made = forecasts.get(key, [])
        name = " ".join(key)
        if key not in crossed:
            print(f"{name}: {len(made)} forecasts, the limit was not crossed (false alarm)")
            continue
        if not made:
            print(f"{name}: crossed the limit without a forecast (missed)")
            continue
        actual = crossed[key]
        print(f"{name}: first warning {actual - made[0][0]:.0f}s ahead, {len(made)} forecasts")
        thirds = max(1, len(made) // 3)
        for label, part in (("early", made[:thirds]), ("middle", made[thirds:2 * thirds]), ("late", made[2 * thirds:])):
            if part:
                error = median(expected - actual for _, expected, _, _ in part)
                lead = median(actual - at for at, _, _, _ in part)
                print(f"  {label:6} lead {lead:5.0f}s  median error {error:+6.0f}s")
        inside = sum(earliest <= actual <= latest for _, _, earliest, latest in made)
        print(f"  the real moment was inside the stated range in {inside / len(made):.0%} of forecasts")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
