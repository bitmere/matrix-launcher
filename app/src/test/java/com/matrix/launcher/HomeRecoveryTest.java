package com.matrix.launcher;

import org.junit.Test;
import static org.junit.Assert.*;

public class HomeRecoveryTest {
    private static final String FULL = "com.matrix.launcher/com.gathin.tvhome.HomeKeyService";
    private static final String SHORT = "com.matrix.launcher/.HomeKeyService";

    @Test public void statusDistinguishesActivePausedUnboundAndOff() {
        assertEquals(HomeRecovery.Status.ACTIVE, HomeRecovery.status(true, "", FULL, SHORT, 0));
        assertEquals(HomeRecovery.Status.OFF, HomeRecovery.status(false, "other/svc", FULL, SHORT, 1));
        assertEquals(HomeRecovery.Status.MASTER_DISABLED, HomeRecovery.status(false, FULL, FULL, SHORT, 0));
        assertEquals(HomeRecovery.Status.SELECTED_UNBOUND, HomeRecovery.status(false, FULL, FULL, SHORT, 1));
        assertEquals(HomeRecovery.Status.SELECTED_UNBOUND, HomeRecovery.status(false, "other/svc:" + SHORT, FULL, SHORT, 1));
    }

    @Test public void withoutServicePreservesUnrelatedEntriesInOrder() {
        assertEquals("", HomeRecovery.withoutService(null, FULL, SHORT));
        assertEquals("", HomeRecovery.withoutService(FULL, FULL, SHORT));
        assertEquals("a/svc:b/svc", HomeRecovery.withoutService("a/svc:" + FULL + ":b/svc", FULL, SHORT));
        assertEquals("a/svc", HomeRecovery.withoutService("a/svc:" + SHORT, FULL, SHORT));
    }

    @Test public void cyclingRequiresSelectedUnboundInteractiveUnlockedAndCooldown() {
        long t = 20_000L;
        assertTrue(HomeRecovery.shouldCycleUnbound(true, false, true, true, true, t, t - HomeRecovery.REBIND_COOLDOWN_MS));
        assertFalse(HomeRecovery.shouldCycleUnbound(false, false, true, true, true, t, 0));
        assertFalse(HomeRecovery.shouldCycleUnbound(true, true, true, true, true, t, 0));
        assertFalse(HomeRecovery.shouldCycleUnbound(true, false, false, true, true, t, 0));
        assertFalse(HomeRecovery.shouldCycleUnbound(true, false, true, false, true, t, 0));
        assertFalse(HomeRecovery.shouldCycleUnbound(true, false, true, true, false, t, 0));
        assertFalse(HomeRecovery.shouldCycleUnbound(true, false, true, true, true, t, t - HomeRecovery.REBIND_COOLDOWN_MS + 1));
    }

    @Test public void homeControlCopyExplainsPausedAndBlockedStates() {
        HomeControlCopy paused = MatrixHomeControlScreenKt.homeControlStatusCopy(HomeRecovery.Status.MASTER_DISABLED);
        assertTrue(paused.getTitle().contains("Paused"));
        assertTrue(paused.getDetail().contains("Startup recovery"));

        HomeControlCopy blocked = MatrixHomeControlScreenKt.homeControlStatusCopy(HomeRecovery.Status.SELECTED_UNBOUND);
        assertTrue(blocked.getTitle().contains("Selected, not running"));
        assertTrue(blocked.getDetail().contains("Auto-start"));

        HomeControlCopy active = MatrixHomeControlScreenKt.homeControlStatusCopy(HomeRecovery.Status.ACTIVE);
        assertTrue(active.getTitle().contains("Active"));
    }
}
