package com.winlator.core;

/**
 * Serializes destructive RootFS maintenance against live game sessions.
 * The guard is process-local; all RootFS writers and session starters must use it.
 */
public final class RuntimeSessionGuard {
    private static final Object LOCK = new Object();
    private static boolean sessionActive;
    private static boolean maintenanceActive;

    private RuntimeSessionGuard() {}

    public static boolean tryStartSession() {
        synchronized (LOCK) {
            if (maintenanceActive || sessionActive) return false;
            sessionActive = true;
            return true;
        }
    }

    public static void endSession() {
        synchronized (LOCK) {
            sessionActive = false;
        }
    }

    public static boolean tryBeginMaintenance() {
        synchronized (LOCK) {
            if (sessionActive || maintenanceActive) return false;
            maintenanceActive = true;
            return true;
        }
    }

    public static void endMaintenance() {
        synchronized (LOCK) {
            maintenanceActive = false;
        }
    }

    public static boolean isSessionActive() {
        synchronized (LOCK) {
            return sessionActive;
        }
    }
}
