package com.winlator.core;

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RuntimeSessionGuardTest {
    @After
    public void tearDown() {
        RuntimeSessionGuard.endSession();
        RuntimeSessionGuard.endMaintenance();
    }

    @Test
    public void maintenanceAndSessionCannotOverlap() {
        assertTrue(RuntimeSessionGuard.tryBeginMaintenance());
        assertFalse(RuntimeSessionGuard.tryStartSession());

        RuntimeSessionGuard.endMaintenance();

        assertTrue(RuntimeSessionGuard.tryStartSession());
        assertFalse(RuntimeSessionGuard.tryBeginMaintenance());
    }

    @Test
    public void onlyOneRuntimeSessionCanOwnTheRootFs() {
        assertTrue(RuntimeSessionGuard.tryStartSession());
        assertFalse(RuntimeSessionGuard.tryStartSession());
    }

    @Test
    public void maintenanceCannotBeStartedTwice() {
        assertTrue(RuntimeSessionGuard.tryBeginMaintenance());
        assertFalse(RuntimeSessionGuard.tryBeginMaintenance());
    }
}
