package com.webapp.crazyshit;

import org.junit.Test;
import static org.junit.Assert.*;

public class ShitTokFrameDiagnosticsTest {
    @Test public void frameBudgetUsesEachDeadlineAndSeparatesMissingSamples() {
        ShitTokFrameDiagnostics.Stats stats = new ShitTokFrameDiagnostics.Stats();
        assertTrue(stats.summary().contains("p95Ms=NA"));
        stats.add(9_000_000, 8_333_333, 16_666_667, 0);
        stats.add(9_000_000, 16_666_667, 8_333_333, 0);
        stats.add(9_000_000, 0, 8_333_333, 0);
        stats.add(9_000_000, 8_333_333, 16_666_667, 0);
        stats.add(9_000_000, 8_333_333, 16_666_667, 2);
        stats.add(-1, 8_333_333, 16_666_667, 0);
        String report = stats.summary();
        assertTrue(report, report.contains("frames=5 overBudget=4"));
        assertTrue(report, report.contains("droppedMetricReports=2 fallbackBudgets=1 invalid=1 longestLateRun=2"));
    }

    @Test public void nearestRanksAreBoundedAndOutliersStayVisible() {
        ShitTokFrameDiagnostics.Stats stats = new ShitTokFrameDiagnostics.Stats();
        for (int i = 1; i <= 100; i++) stats.add(i * 100_000L + 1, 8_333_333, 0, 0);
        assertTrue(stats.summary().contains("p50Ms=5.1 p95Ms=9.6 p99Ms=10.0"));
        for (int i = 0; i < 2; i++) stats.add(500_000_000L, 8_333_333, 0, 0);
        assertTrue(stats.summary().contains("p99Ms=500"));
        assertTrue(stats.summary().contains("worstMs=500.0"));
        for (int i = 0; i < 2; i++) stats.add(2_001_000_000L, 8_333_333, 0, 0);
        assertTrue(stats.summary().contains("p99Ms=>2000"));
    }
}
