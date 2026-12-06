package com.wateraudit;

import com.wateraudit.exception.DuplicateUnitException;
import com.wateraudit.exception.InvalidReadingException;
import com.wateraudit.exception.UnitNotFoundException;
import com.wateraudit.model.CommonArea;
import com.wateraudit.model.Flat;
import com.wateraudit.model.Unit;
import com.wateraudit.model.UsageRecord;
import com.wateraudit.model.Villa;
import com.wateraudit.service.WaterAuditManager;
import com.wateraudit.util.DemoData;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Headless smoke test verifying all OOP domain rules, billing, scoring,
 * anomaly detection, CSV persistence, demo data, and generic reporting.
 */
public class SmokeTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        testQuotas();
        testTieredBilling();
        testConservationScore();
        testAddRecordValidationAndReplacement();
        testAnomalyDetection();
        testManagerExceptions();
        testCsvRoundTrip();
        testDemoData();
        testBuildReport();

        System.out.println("--------------------------------------------------");
        System.out.printf("SmokeTest Summary: %d PASSED, %d FAILED%n", passed, failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void check(String name, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("PASS: " + name);
        } else {
            failed++;
            System.out.println("FAIL: " + name);
        }
    }

    private static void testQuotas() {
        Flat flat = new Flat("A-101", "Test Flat", 4);
        Villa villa = new Villa("V-01", "Test Villa", 4);
        check("Flat(4) quota is 16200 L", Math.abs(flat.getMonthlyQuotaLitres() - 16200.0) < 0.001);
        check("Villa(4) quota is 21000 L", Math.abs(villa.getMonthlyQuotaLitres() - 21000.0) < 0.001);
    }

    private static void testTieredBilling() {
        YearMonth ym = YearMonth.now();
        LocalDate d1 = ym.atDay(1);

        try {
            Flat f1 = new Flat("F-1", "Owner", 4);
            f1.addRecord(new UsageRecord(d1, 16200.0, 0.0));
            check("Billing Tier 1 (16200 L -> Rs. 162.00)", Math.abs(f1.calculateBill(ym) - 162.00) < 0.001);

            Flat f2 = new Flat("F-2", "Owner", 4);
            f2.addRecord(new UsageRecord(d1, 24300.0, 0.0));
            check("Billing Tier 2 (24300 L -> Rs. 283.50)", Math.abs(f2.calculateBill(ym) - 283.50) < 0.001);

            Flat f3 = new Flat("F-3", "Owner", 4);
            f3.addRecord(new UsageRecord(d1, 30000.0, 0.0));
            check("Billing Tier 3 (30000 L -> Rs. 426.00)", Math.abs(f3.calculateBill(ym) - 426.00) < 0.001);
        } catch (InvalidReadingException ex) {
            check("Tiered billing setup threw unexpected exception", false);
        }
    }

    private static void testConservationScore() {
        YearMonth ym = YearMonth.now();
        LocalDate d1 = ym.atDay(1);

        try {
            Flat fLow = new Flat("S-1", "Owner", 4);
            fLow.addRecord(new UsageRecord(d1, 8100.0, 0.0));
            check("Conservation score ratio 0.5 -> 100", fLow.getConservationScore(ym) == 100);

            Flat fExact = new Flat("S-2", "Owner", 4);
            fExact.addRecord(new UsageRecord(d1, 16200.0, 0.0));
            check("Conservation score ratio 1.0 -> 60", fExact.getConservationScore(ym) == 60);

            Flat fHigh = new Flat("S-3", "Owner", 4);
            fHigh.addRecord(new UsageRecord(d1, 32400.0, 0.0));
            check("Conservation score ratio 2.0 -> 0", fHigh.getConservationScore(ym) == 0);
        } catch (InvalidReadingException ex) {
            check("Conservation score setup threw unexpected exception", false);
        }
    }

    private static void testAddRecordValidationAndReplacement() {
        Flat flat = new Flat("V-1", "Owner", 2);
        LocalDate today = LocalDate.now();

        boolean negativeRejected = false;
        try {
            flat.addRecord(new UsageRecord(today, -10.0, 0.0));
        } catch (InvalidReadingException ex) {
            negativeRejected = true;
        }
        check("addRecord rejects negative reading", negativeRejected);

        boolean futureRejected = false;
        try {
            flat.addRecord(new UsageRecord(today.plusDays(1), 100.0, 0.0));
        } catch (InvalidReadingException ex) {
            futureRejected = true;
        }
        check("addRecord rejects future date", futureRejected);

        boolean nightGtTotalRejected = false;
        try {
            flat.addRecord(new UsageRecord(today, 100.0, 120.0));
        } catch (InvalidReadingException ex) {
            nightGtTotalRejected = true;
        }
        check("addRecord rejects night > total", nightGtTotalRejected);

        boolean replaced = false;
        try {
            flat.addRecord(new UsageRecord(today, 200.0, 10.0));
            flat.addRecord(new UsageRecord(today, 350.0, 15.0));
            List<UsageRecord> records = flat.getRecords();
            replaced = records.size() == 1 && Math.abs(records.get(0).getLitres() - 350.0) < 0.001;
        } catch (InvalidReadingException ex) {
            replaced = false;
        }
        check("addRecord replaces second reading on same date", replaced);
    }

    private static void testAnomalyDetection() {
        LocalDate today = LocalDate.now();
        try {
            Flat spikeFlat = new Flat("SP-1", "Owner", 3);
            for (int i = 5; i >= 1; i--) {
                spikeFlat.addRecord(new UsageRecord(today.minusDays(i), 300.0, 5.0));
            }
            spikeFlat.addRecord(new UsageRecord(today, 900.0, 10.0));
            check("Spike detection flags 3x daily average",
                    spikeFlat.hasAnomaly() && spikeFlat.getAnomalyReason().contains("Usage spike"));

            Flat nightFlat = new Flat("NF-1", "Owner", 3);
            nightFlat.addRecord(new UsageRecord(today, 300.0, 120.0));
            check("Night-flow anomaly flagged for Flat (40% night)",
                    nightFlat.hasAnomaly() && nightFlat.getAnomalyReason().contains("night-time flow"));

            CommonArea nightCommon = new CommonArea("CA-1", "Garden", 50000.0);
            nightCommon.addRecord(new UsageRecord(today, 300.0, 120.0));
            check("Night-flow anomaly ignored for CommonArea", !nightCommon.hasAnomaly());
        } catch (InvalidReadingException ex) {
            check("Anomaly detection setup threw unexpected exception", false);
        }
    }

    private static void testManagerExceptions() {
        WaterAuditManager mgr = new WaterAuditManager();
        boolean duplicateThrown = false;
        try {
            mgr.addUnit(new Flat("A-101", "Alice", 3));
            mgr.addUnit(new Flat("a-101", "Bob", 2));
        } catch (DuplicateUnitException ex) {
            duplicateThrown = true;
        }
        check("addUnit throws DuplicateUnitException on case-insensitive duplicate", duplicateThrown);

        boolean notFoundThrown = false;
        try {
            mgr.getUnit("nope");
        } catch (UnitNotFoundException ex) {
            notFoundThrown = true;
        }
        check("getUnit(\"nope\") throws UnitNotFoundException", notFoundThrown);
    }

    private static void testCsvRoundTrip() {
        WaterAuditManager original = new WaterAuditManager();
        DemoData.populate(original);
        YearMonth current = YearMonth.now();

        Path tempFile = null;
        try {
            tempFile = Files.createTempFile("water-audit-test-", ".csv");
            original.saveTo(tempFile);

            WaterAuditManager reloaded = new WaterAuditManager();
            reloaded.loadFrom(tempFile);

            int origRecords = original.getAllUnits().stream().mapToInt(u -> u.getRecords().size()).sum();
            int reloadedRecords = reloaded.getAllUnits().stream().mapToInt(u -> u.getRecords().size()).sum();

            boolean matches = original.getAllUnits().size() == reloaded.getAllUnits().size()
                    && origRecords == reloadedRecords
                    && Math.abs(original.totalUsage(current) - reloaded.totalUsage(current)) < 1.0;
            check("CSV save/load round trip preserves unit count, record count, and monthly usage", matches);
        } catch (IOException ex) {
            check("CSV save/load round trip failed with IOException: " + ex.getMessage(), false);
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static void testDemoData() {
        WaterAuditManager mgr = new WaterAuditManager();
        DemoData.populate(mgr);
        List<Unit> all = mgr.getAllUnits();
        Set<String> flaggedIds = mgr.withAnomalies().stream()
                .map(Unit::getId)
                .collect(Collectors.toSet());

        check("DemoData creates 8 units", all.size() == 8);
        check("DemoData flags exactly A-102 and B-202", flaggedIds.equals(Set.of("A-102", "B-202")));
    }

    private static void testBuildReport() {
        WaterAuditManager mgr = new WaterAuditManager();
        DemoData.populate(mgr);
        String report = mgr.buildReport(YearMonth.now());
        check("buildReport returns non-empty report containing \"Top 5 consumers\"",
                report != null && !report.isEmpty() && report.contains("Top 5 consumers"));
    }
}
