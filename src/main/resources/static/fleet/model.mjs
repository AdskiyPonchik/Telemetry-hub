/** Pure view logic of the fleet page: no DOM and no network, so Node can test it. */

export const METRICS = ['TEMPERATURE', 'VIBRATION', 'VOLTAGE', 'FREQUENCY', 'CURRENT'];
export const STATES = ['CRITICAL', 'WARNING', 'OFFLINE', 'LEARNING', 'HEALTHY'];
/** The API does not define a unit for vibration, so none is shown. */
export const UNITS = {TEMPERATURE: '°C', VIBRATION: '', VOLTAGE: 'V', FREQUENCY: 'Hz', CURRENT: 'A'};
export const DIGITS = {TEMPERATURE: 1, VIBRATION: 1, VOLTAGE: 1, FREQUENCY: 2, CURRENT: 2};

const MIN_SPAN_MS = 120_000;

/** Every forecast in the fleet, the nearest one first. */
export function upcoming(fleet) {
    return fleet.sensors
        .flatMap(sensor => sensor.metrics.filter(metric => metric.forecast)
            .map(metric => ({sensorId: sensor.sensorId, location: sensor.location, metric: metric.metric, ...metric.forecast})))
        .sort((a, b) => Date.parse(a.expectedAt) - Date.parse(b.expectedAt));
}

export function minutesUntil(instant, now) {
    return Math.max(0, Math.round((Date.parse(instant) - now) / 60_000));
}

/** Expected value at a moment, measured back from the instant at which the limit is reached. */
export function forecastValue(forecast, time) {
    const minutesLeft = (Date.parse(forecast.expectedAt) - time) / 60_000;
    return forecast.accelerating
        ? forecast.limit * Math.exp(-minutesLeft * forecast.slopePerMinute / forecast.currentValue)
        : forecast.limit - minutesLeft * forecast.slopePerMinute;
}

/** The metric worth opening first: a broken limit, then a forecast, then an unusual value. */
export function mostUrgentMetric(sensor) {
    return sensor.reasons[0]?.metric ?? 'TEMPERATURE';
}

/** Applies one live reading without waiting for the next full refresh. */
export function applyReading(fleet, event) {
    const sensor = fleet.sensors.find(candidate => candidate.sensorId === event.sensorId);
    if (!sensor) return false;
    sensor.lastSeen = event.receivedAt;
    sensor.lastStatus = event.status;
    for (const metric of sensor.metrics) metric.value = event[metric.metric.toLowerCase()];
    return true;
}

/** Splits buckets wherever the sensor was silent, so the chart never draws a line across missing data. */
export function segments(buckets, bucketSeconds) {
    const result = [];
    for (const bucket of buckets) {
        const time = Date.parse(bucket.start);
        const current = result.at(-1);
        if (current && time - Date.parse(current.at(-1).start) <= bucketSeconds * 3000) current.push(bucket);
        else result.push([bucket]);
    }
    return result;
}

/**
 * Axis ranges that contain the data, the forecast and any limit close enough to matter.
 * A distant limit is left out: it would flatten the signal into a line.
 */
export function chartRange(series, metric) {
    const {forecast} = metric;
    const values = series.buckets.flatMap(bucket => [bucket.min, bucket.max]);
    if (!values.length) values.push(metric.value);
    if (metric.normal != null) values.push(metric.normal);
    if (forecast) values.push(forecast.limit);
    let low = Math.min(...values), high = Math.max(...values);
    const reach = Math.max(high - low, (metric.deviation ?? 0) * 6, Math.abs(high) * 0.02);
    const limits = [metric.min, metric.max].filter(limit => limit != null && limit >= low - reach && limit <= high + reach);
    low = Math.min(low, ...limits);
    high = Math.max(high, ...limits);
    const margin = (high - low || 1) * 0.12;
    const now = Date.parse(series.to);
    // A sensor with a short history starts at its first reading instead of after an empty chart.
    const first = series.buckets.length ? Date.parse(series.buckets[0].start) : now;
    const from = Math.max(Date.parse(series.from), Math.min(first, now - MIN_SPAN_MS));
    let to = now;
    if (forecast) {
        // The future may take at most half of the chart.
        const end = Date.parse(forecast.latest) + (now - from) * 0.05;
        to = Math.max(now, Math.min(end, now + (now - from)));
    }
    return {low: low - margin, high: high + margin, from, now, to, limits};
}
