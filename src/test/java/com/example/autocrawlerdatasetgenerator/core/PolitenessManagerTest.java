package com.example.autocrawlerdatasetgenerator.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PolitenessManagerTest {

    @Test
    void onThrottleShouldPersistBackoffStateAcrossRestore() {
        PolitenessManager manager = new PolitenessManager(100, 2_500);
        manager.onResponse("https://example.com/a", 429, 2_000L);

        PolitenessManager.State state = manager.snapshotState();
        assertEquals(1, state.throttledAttemptsByHost().get("example.com"));
        assertTrue(state.nextAllowedAtByHost().get("example.com") >= System.currentTimeMillis() + 900L);

        PolitenessManager restored = new PolitenessManager(100, 2_500);
        restored.restoreState(state);

        PolitenessManager.State restoredState = restored.snapshotState();
        assertEquals(state.throttledAttemptsByHost(), restoredState.throttledAttemptsByHost());
        assertEquals(state.delayOverrideByHost(), restoredState.delayOverrideByHost());
        assertEquals(state.nextAllowedAtByHost(), restoredState.nextAllowedAtByHost());
    }

    @Test
    void hostDelayOverrideShouldAffectNextAllowedAt() {
        PolitenessManager manager = new PolitenessManager(100, 2_500);
        manager.setHostDelayOverride("https://example.com/a", 1_500);

        long before = System.currentTimeMillis();
        manager.onResponse("https://example.com/a", 200, null);
        long nextAllowedAt = manager.snapshotState().nextAllowedAtByHost().get("example.com");

        assertTrue(nextAllowedAt - before >= 1_000L);
    }
}
