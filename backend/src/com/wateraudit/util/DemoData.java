package com.wateraudit.util;

import com.wateraudit.exception.DuplicateUnitException;
import com.wateraudit.exception.InvalidReadingException;
import com.wateraudit.exception.UnitNotFoundException;
import com.wateraudit.model.CommonArea;
import com.wateraudit.model.Flat;
import com.wateraudit.model.Unit;
import com.wateraudit.model.Villa;
import com.wateraudit.service.WaterAuditManager;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Random;

/**
 * Utility class with a private constructor that seeds 8 sample units and 45 days of readings.
 * Built-in demo anomalies on today's date: A-102 (usage spike) and B-202 (night-time leak).
 */
public final class DemoData {

    private DemoData() {
    }

    private static final class UnitSeed {
        final Unit unit;
        final double usageFactor;
        final double currentMonthTrend;

        UnitSeed(Unit unit, double usageFactor, double currentMonthTrend) {
            this.unit = unit;
            this.usageFactor = usageFactor;
            this.currentMonthTrend = currentMonthTrend;
        }
    }

    public static void populate(WaterAuditManager manager) {
        manager.clear();

        List<UnitSeed> seeds = List.of(
                new UnitSeed(new Flat("A-101", "Ravi Kumar", 4), 0.95, 0.80),
                new UnitSeed(new Flat("A-102", "Priya Nair", 3), 1.00, 1.00),
                new UnitSeed(new Flat("A-201", "Sneha Rao", 2), 0.70, 1.00),
                new UnitSeed(new Flat("B-101", "Arjun Mehta", 5), 1.25, 1.10),
                new UnitSeed(new Flat("B-202", "Fatima Khan", 3), 0.90, 1.00),
                new UnitSeed(new Villa("V-01", "Suresh Iyer", 4), 1.05, 0.95),
                new UnitSeed(new CommonArea("GARDEN", "Garden & Landscaping", 60000.0), 1.00, 1.00),
                new UnitSeed(new CommonArea("CLUB", "Clubhouse & Pool", 90000.0), 0.95, 1.05)
        );

        Random rnd = new Random(42L);
        LocalDate today = LocalDate.now();
        YearMonth currentMonth = YearMonth.from(today);

        try {
            for (UnitSeed seed : seeds) {
                manager.addUnit(seed.unit);
                double dailyQuota = seed.unit.getMonthlyQuotaLitres() / 30.0;

                for (int offset = 44; offset >= 0; offset--) {
                    LocalDate date = today.minusDays(offset);
                    boolean isCurrentMonth = YearMonth.from(date).equals(currentMonth);
                    double factor = seed.usageFactor * (isCurrentMonth ? seed.currentMonthTrend : 1.0);
                    double litres = dailyQuota * factor * (0.85 + rnd.nextDouble() * 0.30);
                    double night = litres * (0.02 + rnd.nextDouble() * 0.03);

                    if (offset == 0) {
                        if ("A-102".equals(seed.unit.getId())) {
                            litres *= 3.2; // Usage spike demo story
                        } else if ("B-202".equals(seed.unit.getId())) {
                            night = litres * 0.35; // Night-time leak demo story
                        }
                    }

                    manager.logUsage(seed.unit.getId(), date, litres, night);
                }
            }
        } catch (DuplicateUnitException | UnitNotFoundException | InvalidReadingException ex) {
            throw new IllegalStateException("Failed to populate demo data.", ex);
        }
    }
}
