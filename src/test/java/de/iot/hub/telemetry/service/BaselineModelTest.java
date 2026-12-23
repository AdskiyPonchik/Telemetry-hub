package de.iot.hub.telemetry.service;

import de.iot.hub.telemetry.config.InsightProperties;
import de.iot.hub.telemetry.model.Metric;
import de.iot.hub.telemetry.model.MetricBaseline;
import java.time.Instant;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BaselineModelTest {
    private final BaselineModel model = new BaselineModel(new InsightProperties());

    private Instant now = Instant.parse("2026-12-22T12:00:00Z");

    /** One reading every two seconds. */
    private void learn(MetricBaseline baseline, double value) {
        now = now.plusSeconds(2);
        model.learn(baseline, value, now);
    }

    private MetricBaseline trained(double mean, double spread, int readings) {
        MetricBaseline baseline = model.empty("S", Metric.TEMPERATURE, now);
        Random random = new Random(7);
        for (int i = 0; i < readings; i++) {
            learn(baseline, mean + spread * random.nextGaussian());
        }
        return baseline;
    }

    @Test
    void learnsMeanAndSpreadOfTheSensorsOwnReadings() {
        MetricBaseline baseline = trained(45, 1, 2_000);

        assertEquals(45, baseline.getMean(), 0.5);
        assertEquals(1, model.deviation(baseline), 0.3);
    }

    @Test
    void staysSilentUntilEnoughReadingsWereSeen() {
        MetricBaseline baseline = trained(45, 1, 29);
        assertFalse(model.isReady(baseline));
        assertEquals(0, model.score(baseline, 1_000));

        learn(baseline, 45);
        assertTrue(model.isReady(baseline));
        assertTrue(model.isUnusual(model.score(baseline, 1_000)));
    }

    @Test
    void flagsAValueThatIsAllowedButUnusualForThisSensor() {
        MetricBaseline baseline = trained(45, 1, 500);

        assertTrue(model.isUnusual(model.score(baseline, 58)));
        assertTrue(model.isUnusual(model.score(baseline, 32)));
        assertFalse(model.isUnusual(model.score(baseline, 47)));
    }

    @Test
    void ordinaryNoiseRarelyLooksUnusual() {
        MetricBaseline baseline = trained(45, 1, 500);
        Random random = new Random(11);
        int flagged = 0;
        for (int i = 0; i < 100_000; i++) {
            double value = 45 + random.nextGaussian();
            if (model.isUnusual(model.score(baseline, value))) {
                flagged++;
            }
            learn(baseline, value);
        }
        assertTrue(flagged <= 10, "false alarms in 100,000 normal readings: " + flagged);
    }

    @Test
    void perfectlySteadySignalDoesNotAlarmOnRounding() {
        MetricBaseline baseline = trained(45, 0, 100);

        assertFalse(model.isUnusual(model.score(baseline, 45.1)));
        assertTrue(model.isUnusual(model.score(baseline, 48)));
    }

    @Test
    void oneSpikeBarelyMovesNormalButALastingLevelIsEventuallyAccepted() {
        MetricBaseline baseline = trained(45, 1, 500);
        double before = baseline.getMean();
        learn(baseline, 75);
        assertEquals(before, baseline.getMean(), 0.1);

        for (int i = 0; i < 12 * 1_800; i++) {
            learn(baseline, 60);
        }
        assertFalse(model.isUnusual(model.score(baseline, 60)), "twelve hours at the new level");
    }

    @Test
    void slowDamageIsNoticedInsteadOfBeingLearnedAsNormal() {
        MetricBaseline baseline = trained(45, 0.4, 1_800);
        Random random = new Random(5);
        double rise = 0;
        double value;
        do { // half a degree per minute, far below what a single step would reveal
            rise += 0.5 / 30;
            value = 45 + rise + 0.4 * random.nextGaussian();
            if (model.isUnusual(model.score(baseline, value))) {
                break;
            }
            learn(baseline, value);
        } while (rise < 35);
        assertTrue(rise < 5, "noticed after a rise of " + rise + " °C, 35 °C before the limit");
    }

    @Test
    void firstReadingAfterALongSilenceDoesNotReplaceWhatWasLearned() {
        MetricBaseline baseline = trained(45, 1, 500);
        double before = baseline.getMean();
        now = now.plusSeconds(10 * 24 * 3600);
        learn(baseline, 48);
        assertEquals(before, baseline.getMean(), 0.1);
    }
}
