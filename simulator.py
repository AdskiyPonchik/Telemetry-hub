"""Generate telemetry readings and submit them to Telemetry Hub."""

from __future__ import annotations

from dataclasses import dataclass, field
import math
import os
import random
import time
from typing import Callable, Mapping
from urllib.parse import urlparse
from uuid import uuid4

import requests


DEFAULT_API_URL = "http://localhost:8080/api/v1/telemetry"
# Matches the dev profile of the service; every real installation sets TELEMETRY_INGEST_KEY.
DEFAULT_INGEST_KEY = "dev-only-ingest-key"
DEFAULT_SENSOR_ID = "MGD-PWR-01"
DEFAULT_LOCATION = "Magdeburg-Nord"
SHOWCASE_CYCLE_SECONDS = 120.0
FLEET_CYCLE_SECONDS = 1200.0

# Keep the original module-level names available to existing local scripts.
API_URL = DEFAULT_API_URL
SENSOR_ID = DEFAULT_SENSOR_ID
LOCATION = DEFAULT_LOCATION


@dataclass(frozen=True)
class SimulatorConfig:
    api_url: str
    sensor_id: str
    location: str
    mode: str
    interval_seconds: float
    request_timeout_seconds: float
    fleet_speed: float = 1.0
    ingest_key: str = field(default=DEFAULT_INGEST_KEY, repr=False)


def _positive_finite(name: str, value: str) -> float:
    try:
        parsed = float(value)
    except ValueError as exc:
        raise ValueError(f"{name} must be a number") from exc
    if not math.isfinite(parsed) or parsed <= 0:
        raise ValueError(f"{name} must be finite and greater than zero")
    return parsed


def _required_text(name: str, value: str) -> str:
    cleaned = value.strip()
    if not cleaned:
        raise ValueError(f"{name} must not be blank")
    if len(cleaned) > 255:
        raise ValueError(f"{name} must not exceed 255 characters")
    return cleaned


def load_config(environ: Mapping[str, str] | None = None) -> SimulatorConfig:
    env = os.environ if environ is None else environ
    raw_mode = env.get("TELEMETRY_SIMULATOR_MODE", "random").strip().lower()
    mode = "showcase" if raw_mode == "demo" else raw_mode
    if mode not in {"random", "showcase", "fleet"}:
        raise ValueError("TELEMETRY_SIMULATOR_MODE must be random, showcase, demo, or fleet")

    api_url = env.get("TELEMETRY_API_URL", DEFAULT_API_URL).strip()
    parsed_url = urlparse(api_url)
    if parsed_url.scheme not in {"http", "https"} or not parsed_url.netloc:
        raise ValueError("TELEMETRY_API_URL must be an absolute HTTP(S) URL")
    if parsed_url.query or parsed_url.fragment:
        raise ValueError("TELEMETRY_API_URL must not contain a query or fragment")

    default_interval = {"showcase": "5", "fleet": "2"}.get(mode, "1")
    return SimulatorConfig(
        api_url=api_url,
        sensor_id=_required_text(
            "TELEMETRY_DEMO_SENSOR_ID",
            env.get("TELEMETRY_DEMO_SENSOR_ID", DEFAULT_SENSOR_ID),
        ),
        location=_required_text(
            "TELEMETRY_DEMO_LOCATION",
            env.get("TELEMETRY_DEMO_LOCATION", DEFAULT_LOCATION),
        ),
        mode=mode,
        interval_seconds=_positive_finite(
            "TELEMETRY_SIMULATOR_INTERVAL_SECONDS",
            env.get("TELEMETRY_SIMULATOR_INTERVAL_SECONDS", default_interval),
        ),
        request_timeout_seconds=_positive_finite(
            "TELEMETRY_REQUEST_TIMEOUT_SECONDS",
            env.get("TELEMETRY_REQUEST_TIMEOUT_SECONDS", "3"),
        ),
        fleet_speed=_positive_finite(
            "TELEMETRY_FLEET_SPEED", env.get("TELEMETRY_FLEET_SPEED", "1")
        ),
        ingest_key=_required_text(
            "TELEMETRY_INGEST_KEY", env.get("TELEMETRY_INGEST_KEY", DEFAULT_INGEST_KEY)
        ),
    )


def _reading(
    sensor_id: str,
    location: str,
    voltage: float,
    temperature: float,
    vibration: float,
    rng=random,
) -> dict[str, float | str]:
    return {
        "eventId": str(uuid4()),
        "sensorId": sensor_id,
        "location": location,
        "voltage": round(voltage, 2),
        "current": round(rng.uniform(4.8, 5.2), 2),
        "frequency": round(50.0 + rng.uniform(-0.03, 0.03), 2),
        "temperature": round(temperature, 2),
        "vibration": round(vibration, 2),
    }


def generate_random_telemetry(
    step: int,
    sensor_id: str = DEFAULT_SENSOR_ID,
    location: str = DEFAULT_LOCATION,
    rng=random,
) -> dict[str, float | str]:
    """Preserve the original random, one-reading-per-step simulator behavior."""
    voltage = 230.0 + 5 * math.sin(step / 10) + rng.uniform(-0.5, 0.5)
    if rng.random() < 0.02:
        voltage = rng.choice([190.0, 260.0])
    return _reading(
        sensor_id,
        location,
        voltage,
        rng.uniform(-20.0, 50.0),
        rng.uniform(0.0, 15.0),
        rng,
    )


def showcase_phase(elapsed_seconds: float) -> str:
    position = elapsed_seconds % SHOWCASE_CYCLE_SECONDS
    if position < 40:
        return "normal"
    if position < 60:
        return "electrical"
    if position < 80:
        return "mechanical"
    if position < 100:
        return "combined"
    return "normal"


def generate_showcase_telemetry(
    elapsed_seconds: float,
    sensor_id: str = DEFAULT_SENSOR_ID,
    location: str = DEFAULT_LOCATION,
    rng=random,
) -> dict[str, float | str]:
    """Generate a deterministic-status 120-second showcase cycle with safe jitter."""
    phase = showcase_phase(elapsed_seconds)
    voltage = 230.0 + rng.uniform(-1.0, 1.0)
    temperature = 45.0 + rng.uniform(-1.0, 1.0)
    vibration = 2.0 + rng.uniform(-0.15, 0.15)

    if phase in {"electrical", "combined"}:
        voltage = 260.0 + rng.uniform(-0.5, 0.5)
    if phase in {"mechanical", "combined"}:
        temperature = 90.0 + rng.uniform(-0.5, 0.5)
        vibration = 12.0 + rng.uniform(-0.15, 0.15)

    return _reading(sensor_id, location, voltage, temperature, vibration, rng)


@dataclass(frozen=True)
class FleetSensor:
    """One simulated machine; ``fault`` names how it degrades during a cycle."""

    sensor_id: str
    location: str
    voltage: float
    temperature: float
    vibration: float
    fault: str = "none"


FLEET = (
    FleetSensor("MGD-PWR-01", "Magdeburg-Nord", 230.0, 45.0, 2.0),
    FleetSensor("MGD-PWR-02", "Magdeburg-Nord", 231.0, 52.0, 2.2, "overheating"),
    FleetSensor("MGD-PMP-03", "Magdeburg-Hafen", 229.0, 48.0, 3.0, "bearing-wear"),
    FleetSensor("MGD-PMP-04", "Magdeburg-Hafen", 229.5, 47.0, 2.8),
    FleetSensor("MGD-GRD-05", "Magdeburg-Sued", 230.0, 38.0, 1.1, "voltage-sag"),
    FleetSensor("MGD-FAN-06", "Magdeburg-Sued", 230.5, 41.0, 4.0, "heat-spikes"),
    FleetSensor("MGD-GTW-07", "Magdeburg-Ost", 230.0, 35.0, 0.8, "dropout"),
    # Always close to the limit and perfectly fine: normal is different for every machine.
    FleetSensor("MGD-FRN-08", "Magdeburg-Ost", 232.0, 72.0, 5.0),
)


def generate_fleet_telemetry(
    sensor: FleetSensor, elapsed_seconds: float, rng=random
) -> dict[str, float | str] | None:
    """Return the machine's reading, or None while it is silent.

    A cycle lasts 20 minutes: healthy at first, then degrading until a limit is
    exceeded, then repaired when the next cycle begins.
    """
    position = elapsed_seconds % FLEET_CYCLE_SECONDS
    voltage = sensor.voltage + rng.gauss(0, 0.6)
    temperature = sensor.temperature + rng.gauss(0, 0.4)
    vibration = sensor.vibration * (1 + rng.gauss(0, 0.03))

    if sensor.fault == "overheating":
        temperature += 2.0 * max(0.0, position - 180) / 60
    elif sensor.fault == "bearing-wear":
        # Wear accelerates: exponential growth from 3 to 10 within twelve minutes.
        vibration *= math.exp(math.log(10 / 3) * max(0.0, position - 300) / 720)
    elif sensor.fault == "voltage-sag":
        voltage -= 3.0 * max(0.0, position - 480) / 60
    elif sensor.fault == "heat-spikes" and position > 180 and position % 240 < 8:
        temperature += 15.0
    elif sensor.fault == "dropout" and 400 <= position < 600:
        return None

    return _reading(
        sensor.sensor_id, sensor.location, voltage, temperature, max(0.0, vibration), rng
    )


# Backward-compatible import for scripts that used the old function name.
generate_telemetry = generate_random_telemetry


def submit_reading(
    config: SimulatorConfig,
    data: Mapping[str, float | str],
    post: Callable[..., requests.Response] = requests.post,
    sleep: Callable[[float], None] = time.sleep,
) -> bool:
    """Retry transient failures with the same event identity, at most three times.

    There is no persistent queue: a final failure loses this observation locally.
    A timeout can still mean that the service stored it before the response was lost.
    """
    payload = dict(data)
    for attempt in range(1, 4):
        try:
            response = post(
                config.api_url,
                json=payload,
                headers={"X-API-Key": config.ingest_key},
                timeout=config.request_timeout_seconds,
            )
        except requests.RequestException as exc:
            reason = f"send failed: {exc}"
        else:
            if response.status_code in {200, 201}:
                receipt = "created" if response.status_code == 201 else "duplicate receipt"
                print(
                    f"accepted: {receipt} eventId={payload['eventId']} "
                    f"voltage={payload['voltage']}V temperature={payload['temperature']}C "
                    f"vibration={payload['vibration']}"
                )
                return True

            message = response.text.strip().replace("\n", " ")[:160]
            suffix = f" - {message}" if message else ""
            reason = f"rejected: HTTP {response.status_code}{suffix}"
            if not 500 <= response.status_code <= 599:
                print(f"{reason}; observation not queued for retry")
                return False

        if attempt < 3:
            delay = 0.5 * attempt
            print(f"{reason}; retry {attempt + 1}/3 in {delay:g}s")
            sleep(delay)
        else:
            print(
                f"{reason}; attempts exhausted, observation discarded locally "
                "(delivery unconfirmed; no persistent queue)"
            )
    return False


def run(config: SimulatorConfig) -> None:
    sensors = f"{len(FLEET)} machines" if config.mode == "fleet" else config.sensor_id
    print(
        f"simulator started: sensor={sensors} mode={config.mode} "
        f"interval={config.interval_seconds:g}s"
    )
    started_at = time.monotonic()
    next_send_at = started_at
    step = 0

    while True:
        elapsed = time.monotonic() - started_at
        if config.mode == "fleet":
            batch = [
                generate_fleet_telemetry(sensor, elapsed * config.fleet_speed)
                for sensor in FLEET
            ]
        elif config.mode == "showcase":
            batch = [
                generate_showcase_telemetry(elapsed, config.sensor_id, config.location)
            ]
        else:
            batch = [generate_random_telemetry(step, config.sensor_id, config.location)]
        for data in batch:
            if data is not None:
                submit_reading(config, data)
        step += 1

        next_send_at += config.interval_seconds
        now = time.monotonic()
        if next_send_at < now:
            next_send_at = now
        time.sleep(max(0.0, next_send_at - now))


def main() -> int:
    try:
        config = load_config()
    except ValueError as exc:
        print(f"configuration error: {exc}")
        return 2

    try:
        run(config)
    except KeyboardInterrupt:
        print("simulator stopped")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
