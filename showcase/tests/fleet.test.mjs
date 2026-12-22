import test from 'node:test';
import assert from 'node:assert/strict';
import {applyReading, chartRange, forecastValue, minutesUntil, mostUrgentMetric, segments, upcoming} from '../../src/main/resources/static/fleet/model.mjs';
import {texts, translate} from '../../src/main/resources/static/fleet/i18n.mjs';

const at = minute => new Date(Date.UTC(2026, 11, 22, 12, minute)).toISOString();
const metric = (name, value, extra = {}) => ({metric: name, value, min: null, max: 80, normal: null, deviation: null, forecast: null, ...extra});
const forecast = (minute, latest = at(minute + 2)) => ({limit: 80, slopePerMinute: 1, fit: 0.9, expectedAt: at(minute), earliest: at(minute - 1), latest});

test('forecasts of all sensors are listed nearest first', () => {
    const fleet = {sensors: [
        {sensorId: 'A', location: 'x', metrics: [metric('TEMPERATURE', 60, {forecast: forecast(30)}), metric('VIBRATION', 2)]},
        {sensorId: 'B', location: 'y', metrics: [metric('TEMPERATURE', 75, {forecast: forecast(5)})]},
    ]};
    assert.deepEqual(upcoming(fleet).map(item => item.sensorId), ['B', 'A']);
    assert.equal(minutesUntil(at(5), Date.parse(at(0))), 5);
    assert.equal(minutesUntil(at(0), Date.parse(at(5))), 0);
});

test('a live reading updates only its own sensor', () => {
    const fleet = {sensors: [{sensorId: 'A', metrics: [metric('TEMPERATURE', 60)]}, {sensorId: 'B', metrics: [metric('TEMPERATURE', 50)]}]};
    assert.equal(applyReading(fleet, {sensorId: 'A', receivedAt: at(1), status: 'OK', temperature: 61}), true);
    assert.equal(fleet.sensors[0].metrics[0].value, 61);
    assert.equal(fleet.sensors[1].metrics[0].value, 50);
    assert.equal(applyReading(fleet, {sensorId: 'NEW'}), false);
});

test('missing data splits the chart line', () => {
    const bucket = minute => ({start: at(minute)});
    assert.deepEqual(segments([bucket(0), bucket(1), bucket(10), bucket(11)], 60).map(part => part.length), [2, 2]);
    assert.deepEqual(segments([], 60), []);
});

test('the chart shows the forecast and hides a limit that is far away', () => {
    const series = {from: at(0), to: at(30), bucketSeconds: 60, buckets: [{start: at(1), min: 44, max: 46}]};
    const calm = chartRange(series, metric('TEMPERATURE', 45));
    assert.deepEqual(calm.limits, []);
    assert.equal(calm.to, calm.now);
    assert.equal(calm.from, Date.parse(at(1)));

    const rising = chartRange(series, metric('TEMPERATURE', 45, {forecast: forecast(40)}));
    assert.deepEqual(rising.limits, [80]);
    assert.ok(rising.high > 80 && rising.to > Date.parse(at(42)));

    const distant = chartRange(series, metric('TEMPERATURE', 45, {forecast: forecast(55, at(59))}));
    assert.ok(distant.to <= Date.parse(at(59)));
});

test('the drawn forecast meets the limit at the expected moment', () => {
    const linear = {limit: 80, currentValue: 70, slopePerMinute: 1, accelerating: false, expectedAt: at(10)};
    assert.equal(forecastValue(linear, Date.parse(at(10))), 80);
    assert.equal(forecastValue(linear, Date.parse(at(0))), 70);
    const doubling = {limit: 10, currentValue: 5, slopePerMinute: 5 * Math.LN2 / 10, accelerating: true, expectedAt: at(10)};
    assert.equal(forecastValue(doubling, Date.parse(at(10))), 10);
    assert.ok(Math.abs(forecastValue(doubling, Date.parse(at(0))) - 5) < 1e-9);
});

test('the most serious finding decides which metric opens', () => {
    assert.equal(mostUrgentMetric({reasons: [{metric: 'VOLTAGE'}, {metric: 'CURRENT'}]}), 'VOLTAGE');
    assert.equal(mostUrgentMetric({reasons: []}), 'TEMPERATURE');
});

test('both languages define the same texts', () => {
    assert.deepEqual(Object.keys(texts.de).sort(), Object.keys(texts.en).sort());
    assert.equal(translate('en', 'within', {min: 7}), 'in 7 min');
});
