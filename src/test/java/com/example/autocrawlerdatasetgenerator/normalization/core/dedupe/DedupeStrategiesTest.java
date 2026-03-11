package com.example.autocrawlerdatasetgenerator.normalization.core.dedupe;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DedupeStrategiesTest {

    @Test
    void hashStrategyShouldDetectExactDuplicate() {
        HashDedupeStrategy strategy = new HashDedupeStrategy();
        Entity first = entity("Part", "sku", "ABC123");
        Entity second = entity("Part", "sku", "ABC123");

        assertFalse(strategy.evaluateAndRemember(first).duplicate());
        assertTrue(strategy.evaluateAndRemember(second).duplicate());
    }

    @Test
    void simHashStrategyShouldDetectNearDuplicate() {
        SimHashDedupeStrategy strategy = new SimHashDedupeStrategy(16);
        Entity first = entity("Part", "title", "Pastilha freio dianteira gol g5");
        Entity second = entity("Part", "title", "Pastilha de freio dianteira gol g5");

        assertFalse(strategy.evaluateAndRemember(first).duplicate());
        assertTrue(strategy.evaluateAndRemember(second).duplicate());
    }

    @Test
    void minHashStrategyShouldDetectNearDuplicate() {
        MinHashDedupeStrategy strategy = new MinHashDedupeStrategy(0.30d, 64, 2);
        Entity first = entity("Part", "desc", "filtro oleo motor fiat uno fire 1.0");
        Entity second = entity("Part", "desc", "filtro oleo motor fiat uno fire 1.0 original");

        assertFalse(strategy.evaluateAndRemember(first).duplicate());
        assertTrue(strategy.evaluateAndRemember(second).duplicate());
    }

    private static Entity entity(String type, String key, String value) {
        Entity entity = Entity.of(type, "https://example.com/p", "test");
        entity.attributes().put(key, value);
        return entity;
    }
}
