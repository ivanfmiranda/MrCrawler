package tools.dataset;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatasetQualityGateTest {

    @Test
    void shouldFailMarketplaceMlWhenCompleteDimensionsAreBelowThreshold() {
        DatasetQualityGate gate = new DatasetQualityGate(
                new DatasetQualityGate.Config(
                        0.20d,
                        0.35d,
                        0.05d,
                        1L,
                        false,
                        null,
                        null,
                        null,
                        null,
                        1.0d,
                        0.0d,
                        true
                )
        );

        DatasetQualityGate.Result result = gate.evaluate(new DatasetQualityGate.Metrics(
                100L,
                0L,
                0L,
                0.50d,
                20L,
                50L,
                40L,
                45L,
                0L,
                Set.of(DatasetTarget.MARKETPLACE_ML)
        ));

        assertFalse(result.passed());
        assertTrue(result.failures().contains("ml_dimensions_complete_rate"));
    }

    @Test
    void shouldWarnMarketplaceMlWhenEstimatedDimensionsExist() {
        DatasetQualityGate gate = new DatasetQualityGate(DatasetQualityGate.Config.defaults());

        DatasetQualityGate.Result result = gate.evaluate(new DatasetQualityGate.Metrics(
                100L,
                0L,
                0L,
                0.70d,
                30L,
                20L,
                20L,
                20L,
                3L,
                Set.of(DatasetTarget.MARKETPLACE_ML)
        ));

        assertTrue(result.passed());
        assertTrue(result.warnings().contains("ml_dimensions_estimated"));
    }
}
