import {applyReading, chartRange, DIGITS, forecastValue, METRICS, minutesUntil, mostUrgentMetric, segments, STATES, UNITS, upcoming} from './model.mjs';
import {translate} from './i18n.mjs';

const REFRESH_MS = 5_000;
const $ = id => document.getElementById(id);
let language = localStorage.getItem('telemetry-language') === 'de' ? 'de' : 'en';
let fleet = null, anomalies = [], series = null, failed = false, connection = 'connecting';
let selected = null, metric = null, seriesRequest = 0;

const t = (key, values) => translate(language, key, values);
const number = (value, digits = 1) => new Intl.NumberFormat(language, {minimumFractionDigits: digits, maximumFractionDigits: digits}).format(value);
const amount = (name, value, extraDigits = 0) => `${number(value, DIGITS[name] + extraDigits)} ${UNITS[name]}`.trim();
const clock = value => new Date(value).toLocaleTimeString(language, {hour: '2-digit', minute: '2-digit'});

/** Sensor names come from outside, so text is only ever inserted as text, never as HTML. */
function element(tag, attributes = {}, ...children) {
    const node = tag.startsWith('svg:') ? document.createElementNS('http://www.w3.org/2000/svg', tag.slice(4)) : document.createElement(tag);
    for (const [name, value] of Object.entries(attributes)) {
        if (name === 'onclick') node.addEventListener('click', value);
        else node.setAttribute(name, value);
    }
    node.append(...children.filter(child => child != null));
    return node;
}
const state = name => element('span', {class: 'state', style: `--state: var(--${name})`}, t(name));
const current = () => fleet?.sensors.find(sensor => sensor.sensorId === selected);

function select(sensorId, metricName) {
    selected = sensorId;
    metric = metricName ?? mostUrgentMetric(current());
    series = null;
    render();
    loadSeries();
}

/** Replacing children would drop keyboard focus, so it is returned to the same control. */
function fill(container, nodes) {
    const focused = container.contains(document.activeElement) ? document.activeElement.dataset.key : null;
    container.replaceChildren(...nodes);
    if (focused) [...container.querySelectorAll('[data-key]')].find(node => node.dataset.key === focused)?.focus({preventScroll: true});
}

function render() {
    document.documentElement.lang = language;
    document.querySelectorAll('[data-i18n]').forEach(node => { node.textContent = t(node.dataset.i18n); });
    document.querySelectorAll('[data-lang]').forEach(button => button.setAttribute('aria-pressed', button.dataset.lang === language));
    $('connection').className = `connection ${connection}`;
    $('connection').textContent = t(connection);
    $('notice').hidden = !failed;
    $('notice').textContent = failed ? t('stale', {time: fleet ? clock(fleet.generatedAt) : '—'}) : '';
    if (!fleet) return;

    fill($('summary'), STATES.map(name => element('div', {class: fleet.summary[name] ? '' : 'none'},
        element('strong', {}, String(fleet.summary[name])), state(name))));

    const now = Date.now();
    const next = upcoming(fleet).map(item => {
        const minutes = minutesUntil(item.expectedAt, now);
        const from = clock(item.earliest), to = clock(item.latest);
        const range = from === to ? t('around', {time: from}) : t('range', {from, to});
        return element('li', {}, element('button', {type: 'button', 'data-key': `${item.sensorId}/${item.metric}`, onclick: () => select(item.sensorId, item.metric)},
            element('span', {class: 'when'}, minutes < 1 ? t('now') : t('within', {min: minutes})),
            element('span', {}, element('strong', {}, item.sensorId), ` · ${t('reaches', {metric: t(item.metric), limit: amount(item.metric, item.limit)})}`),
            element('span', {class: 'muted'}, range)));
    });
    fill($('forecasts'), next.length ? next : [element('li', {class: 'empty'}, t('noForecasts'))]);

    const rows = fleet.sensors.map(sensor => element('button', {type: 'button', 'data-key': sensor.sensorId, 'aria-pressed': sensor.sensorId === selected, onclick: () => select(sensor.sensorId)},
        element('span', {class: 'name'}, sensor.sensorId), state(sensor.state),
        element('span', {class: 'points'}, sensor.score == null ? '—' : String(sensor.score)),
        element('span', {class: 'muted'}, sensor.location ?? '')));
    fill($('sensors'), rows.length ? rows : [element('p', {class: 'empty'}, t('noSensors'))]);

    fill($('anomalies'), anomalies.length ? anomalies.map(item => element('tr', {},
        element('td', {}, item.sensorId), element('td', {}, t(item.metric)), element('td', {}, clock(item.startedAt)),
        element('td', {}, `${amount(item.metric, item.expectedValue)} ± ${number(item.expectedDeviation, 2)}`),
        element('td', {}, amount(item.metric, item.peakValue)),
        element('td', {}, item.endedAt ? t('ended', {time: clock(item.endedAt)}) : t('open'))))
        : [element('tr', {}, element('td', {colspan: 6, class: 'empty'}, t('noAnomalies')))]);
    renderDetail();
}

function renderDetail() {
    const sensor = current();
    if (!sensor) return;
    $('detail-title').textContent = sensor.sensorId;
    $('detail-location').textContent = sensor.location ?? '';
    $('detail-state').replaceChildren(state(sensor.state));
    fill($('metrics'), METRICS.map(name => {
        const item = sensor.metrics.find(candidate => candidate.metric === name);
        return element('button', {type: 'button', 'data-key': name, 'aria-pressed': name === metric, onclick: () => select(sensor.sensorId, name)},
            element('small', {}, t(name)), element('strong', {}, amount(name, item.value)),
            item.anomalous ? element('small', {class: 'flag'}, t('unusual')) : null);
    }));

    const reasons = sensor.reasons.map(reason => element('li', {},
        element('span', {}, t(reason.code, {metric: t(reason.metric)})), element('span', {}, t('points', {points: reason.penalty}))));
    $('reasons').replaceChildren(...(sensor.score == null ? [element('li', {}, t('noScore', {time: clock(sensor.lastSeen)}))]
        : reasons.length ? [...reasons, element('li', {}, element('strong', {}, t('score')), element('strong', {}, `${sensor.score} / 100`))]
            : [element('li', {}, t('full'), element('strong', {}, '100 / 100'))]));

    const item = sensor.metrics.find(candidate => candidate.metric === metric);
    $('chart-note').textContent = (item.normal == null ? t('learning', {count: item.learnedFrom})
        : t('normal', {value: amount(metric, item.normal), deviation: number(item.deviation, 2)}))
        + (item.forecast ? t('trend', {slope: `${item.forecast.slopePerMinute > 0 ? '+' : ''}${amount(metric, item.forecast.slopePerMinute, 1)}`}) : '')
        + (item.forecast?.accelerating ? ` ${t('accelerating')}` : '');
    renderChart(item);
}

function renderChart(item) {
    if (!series) return;
    if (series.failed || !series.buckets.length) {
        $('chart').replaceChildren(element('p', {class: 'empty'}, t(series.failed ? 'noSeries' : 'noHistory')));
        return;
    }
    const range = chartRange(series, item);
    const width = Math.max(300, $('chart').clientWidth), height = 290;
    const left = 46, right = width - 14, top = 12, bottom = height - 26;
    const x = time => left + (right - left) * (time - range.from) / (range.to - range.from);
    const y = value => bottom - (bottom - top) * (value - range.low) / (range.high - range.low);
    const line = (kind, x1, y1, x2, y2) => element('svg:line', {class: kind, x1, y1, x2, y2});
    const label = (kind, atX, atY, anchor, text) => element('svg:text', {class: kind, x: atX, y: atY, 'text-anchor': anchor}, text);
    const nodes = [];

    if (item.normal != null) {
        const upper = Math.max(top, y(item.normal + 3 * item.deviation)), lower = Math.min(bottom, y(item.normal - 3 * item.deviation));
        nodes.push(element('svg:rect', {class: 'normal', x: left, y: upper, width: right - left, height: Math.max(0, lower - upper)}));
    }
    for (let i = 0; i <= 4; i++) {
        const value = range.low + (range.high - range.low) * i / 4;
        nodes.push(line('grid', left, y(value), right, y(value)), label('', left - 8, y(value) + 4, 'end', number(value, DIGITS[metric])));
    }
    for (let i = 0; i <= 3; i++) {
        const time = range.from + (range.to - range.from) * i / 3;
        nodes.push(label('', x(time), height - 6, i === 0 ? 'start' : i === 3 ? 'end' : 'middle', clock(time)));
    }
    for (const limit of range.limits) {
        nodes.push(line('limit', left, y(limit), right, y(limit)), label('limit-label', left + 6, y(limit) - 6, 'start', amount(metric, limit)));
    }
    const middle = bucket => Math.min(range.now, Date.parse(bucket.start) + series.bucketSeconds * 500);
    for (const part of segments(series.buckets, series.bucketSeconds)) {
        const path = key => part.map(bucket => `${x(middle(bucket)).toFixed(1)},${y(bucket[key]).toFixed(1)}`);
        nodes.push(element('svg:polygon', {class: 'spread', points: [...path('max'), ...path('min').reverse()].join(' ')}));
        nodes.push(element('svg:polyline', {class: 'line', points: path('average').join(' ')}));
    }
    if (item.forecast) {
        const {limit, expectedAt, earliest, latest} = item.forecast;
        const meets = Date.parse(expectedAt), until = Math.min(meets, range.to);
        nodes.push(line('now', x(range.now), top, x(range.now), bottom));
        nodes.push(line('range', x(Math.max(range.now, Date.parse(earliest))), y(limit), x(Math.min(range.to, Date.parse(latest))), y(limit)));
        const points = Array.from({length: 25}, (_, i) => range.now + (until - range.now) * i / 24)
            .map(time => `${x(time).toFixed(1)},${y(forecastValue(item.forecast, time)).toFixed(1)}`);
        nodes.push(element('svg:polyline', {class: 'forecast', points: points.join(' ')}));
        if (meets <= range.to) nodes.push(element('svg:circle', {class: 'meets', cx: x(meets), cy: y(limit), r: 5}));
    }
    $('chart').replaceChildren(element('svg:svg', {viewBox: `0 0 ${width} ${height}`, role: 'img', 'aria-label': t('chart', {metric: t(metric)})}, ...nodes));
}

async function get(path) {
    const response = await fetch(path, {signal: AbortSignal.timeout(8_000)});
    if (response.status === 401) location.assign('/login');
    if (!response.ok) throw new Error(`${path}: HTTP ${response.status}`);
    return response.json();
}

async function loadSeries() {
    if (!selected) return;
    const request = ++seriesRequest;
    let loaded;
    try {
        loaded = await get(`/api/v1/fleet/${encodeURIComponent(selected)}/series?metric=${metric.toLowerCase()}&minutes=30&points=150`);
    } catch {
        loaded = {failed: true};
    }
    // A slower answer for a previously selected sensor must not replace the current one.
    if (request !== seriesRequest) return;
    series = loaded;
    renderDetail();
}

let refreshing = false;
async function refresh() {
    if (refreshing) return;
    refreshing = true;
    try {
        [fleet, anomalies] = await Promise.all([get('/api/v1/fleet'), get('/api/v1/anomalies?limit=12')]);
        failed = false;
        if (!current() && fleet.sensors.length) {
            selected = fleet.sensors[0].sensorId;
            metric = mostUrgentMetric(fleet.sensors[0]);
        }
    } catch {
        failed = true;
    } finally {
        refreshing = false;
    }
    render();
    if (!failed) await loadSeries();
}

const stream = new EventSource('/api/v1/live');
stream.addEventListener('open', () => { connection = 'live'; render(); });
stream.addEventListener('error', () => { connection = 'lost'; render(); });
stream.addEventListener('reading', message => {
    const event = JSON.parse(message.data);
    if (!fleet || !applyReading(fleet, event) || event.anomalies.length) refresh();
    else if (event.sensorId === selected) renderDetail();
});

document.querySelectorAll('[data-lang]').forEach(button => button.addEventListener('click', () => {
    language = button.dataset.lang;
    localStorage.setItem('telemetry-language', language);
    render();
}));
new ResizeObserver(() => renderDetail()).observe($('chart').parentElement);
render();
refresh();
setInterval(refresh, REFRESH_MS);
