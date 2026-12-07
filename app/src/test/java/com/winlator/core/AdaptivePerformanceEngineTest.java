package com.winlator.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class AdaptivePerformanceEngineTest {
    @Test public void classifiesGpuVendorsWithoutTreatingMaliAsAdreno() {
        assertEquals(AdaptivePerformanceEngine.GpuVendor.MALI,
                AdaptivePerformanceEngine.classifyGpu("ARM","Mali-G57"));
        assertEquals(AdaptivePerformanceEngine.GpuVendor.ADRENO,
                AdaptivePerformanceEngine.classifyGpu("Qualcomm","Adreno 740"));
        assertEquals(AdaptivePerformanceEngine.GpuVendor.UNKNOWN,
                AdaptivePerformanceEngine.classifyGpu("Unknown","Renderer"));
    }

    @Test public void frameMonitorRejectsInvalidCapacity() {
        try { new FramePacingMonitor(2); fail(); }
        catch(IllegalArgumentException expected) { }
    }

    @Test public void frameMonitorStartsWithEmptySnapshot() {
        FramePacingMonitor monitor=new FramePacingMonitor();
        assertEquals(0,monitor.snapshot().samples);
        assertEquals(0.0,monitor.snapshot().averageFps,0.0);
    }
}
