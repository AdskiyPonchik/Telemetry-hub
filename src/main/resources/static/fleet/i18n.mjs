export const texts = {
    en: {
        title: 'Fleet condition', logout: 'Sign out', forecasts: 'Expected limit violations', sensors: 'Sensors', score: 'Score', anomalies: 'Unusual readings',
        sensor: 'Sensor', metric: 'Metric', started: 'Started', usual: 'Usual value', peak: 'Furthest value', episode: 'Episode',
        CRITICAL: 'Critical', WARNING: 'Warning', OFFLINE: 'Offline', LEARNING: 'Learning', HEALTHY: 'Healthy',
        TEMPERATURE: 'Temperature', VIBRATION: 'Vibration', VOLTAGE: 'Voltage', FREQUENCY: 'Frequency', CURRENT: 'Current',
        noForecasts: 'No metric is heading towards its limit.', noAnomalies: 'No unusual readings recorded.',
        noSensors: 'No sensor has reported yet.', noHistory: 'No readings in the last 30 minutes.', noSeries: 'The history could not be loaded.',
        connecting: 'Connecting', live: 'Live', lost: 'Connection lost, reconnecting', stale: 'The service is not answering. The data shown is from {time}.',
        within: 'in {min} min', now: 'in under 1 min', reaches: '{metric} reaches {limit}', range: 'between {from} and {to}', around: 'around {time}', accelerating: 'The change is accelerating.',
        full: 'No deductions', noScore: 'Not rated while offline; last reading at {time}.', points: '−{points} points',
        LIMIT_EXCEEDED: '{metric} is outside its limits', TEMPERATURE_INCIDENT: 'Temperature incident is open',
        LIMIT_FORECAST: '{metric} is heading towards its limit', UNUSUAL_VALUE: '{metric} is unusual for this sensor',
        normal: 'Usual for this sensor: {value} ± {deviation}. ', learning: 'Learning the usual value: {count} readings so far. ',
        trend: 'Trend: {slope} per minute.', open: 'Ongoing', ended: 'Ended {time}', chart: '{metric} over the last 30 minutes', unusual: 'unusual',
    },
    de: {
        title: 'Zustand der Anlagen', logout: 'Abmelden', forecasts: 'Erwartete Grenzwertverletzungen', sensors: 'Sensoren', score: 'Bewertung', anomalies: 'Ungewöhnliche Messwerte',
        sensor: 'Sensor', metric: 'Messgröße', started: 'Beginn', usual: 'Üblicher Wert', peak: 'Größte Abweichung', episode: 'Verlauf',
        CRITICAL: 'Kritisch', WARNING: 'Warnung', OFFLINE: 'Offline', LEARNING: 'Lernphase', HEALTHY: 'In Ordnung',
        TEMPERATURE: 'Temperatur', VIBRATION: 'Vibration', VOLTAGE: 'Spannung', FREQUENCY: 'Frequenz', CURRENT: 'Strom',
        noForecasts: 'Keine Messgröße bewegt sich auf ihren Grenzwert zu.', noAnomalies: 'Keine ungewöhnlichen Messwerte erfasst.',
        noSensors: 'Noch kein Sensor hat Daten gesendet.', noHistory: 'Keine Messwerte in den letzten 30 Minuten.', noSeries: 'Der Verlauf konnte nicht geladen werden.',
        connecting: 'Verbindung wird aufgebaut', live: 'Live', lost: 'Verbindung unterbrochen, neuer Versuch', stale: 'Der Dienst antwortet nicht. Angezeigt werden Daten von {time}.',
        within: 'in {min} Min.', now: 'in unter 1 Min.', reaches: '{metric} erreicht {limit}', range: 'zwischen {from} und {to}', around: 'gegen {time}', accelerating: 'Die Änderung beschleunigt sich.',
        full: 'Keine Abzüge', noScore: 'Offline ohne Bewertung; letzter Messwert um {time}.', points: '−{points} Punkte',
        LIMIT_EXCEEDED: '{metric} liegt außerhalb der Grenzwerte', TEMPERATURE_INCIDENT: 'Temperaturvorfall ist offen',
        LIMIT_FORECAST: '{metric} bewegt sich auf den Grenzwert zu', UNUSUAL_VALUE: '{metric} ist für diesen Sensor ungewöhnlich',
        normal: 'Üblich für diesen Sensor: {value} ± {deviation}. ', learning: 'Üblicher Wert wird gelernt: bisher {count} Messwerte. ',
        trend: 'Trend: {slope} pro Minute.', open: 'Dauert an', ended: 'Beendet {time}', chart: '{metric} in den letzten 30 Minuten', unusual: 'ungewöhnlich',
    },
};

export function translate(language, key, values = {}) {
    return texts[language][key].replace(/\{(\w+)}/g, (_, name) => values[name]);
}
