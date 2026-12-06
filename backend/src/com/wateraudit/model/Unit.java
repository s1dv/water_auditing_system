package com.wateraudit.model;

import com.wateraudit.exception.InvalidReadingException;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Abstract base class for every metered water unit.
 * Demonstrates abstraction, encapsulation, inheritance, and polymorphism:
 * subclasses supply their own type, tariff, monthly quota, and night-flow behavior.
 */
public abstract class Unit implements Billable, Monitorable {

    private final String id;
    private String ownerName;
    private int occupants;
    private final List<UsageRecord> records = new ArrayList<>();

    protected Unit(String id, String ownerName, int occupants) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("Unit ID cannot be empty.");
        }
        this.id = id.trim().toUpperCase(Locale.ROOT);
        setOwnerName(ownerName);
        setOccupants(occupants);
    }

    public String getId() {
        return id;
    }

    public synchronized String getOwnerName() {
        return ownerName;
    }

    // Final setter prevents subclass overrides from bypassing constructor validation.
    public final synchronized void setOwnerName(String ownerName) {
        if (ownerName == null || ownerName.trim().isEmpty()) {
            throw new IllegalArgumentException("Owner or area name cannot be empty.");
        }
        this.ownerName = ownerName.trim();
    }

    public synchronized int getOccupants() {
        return occupants;
    }

    // Final setter prevents subclass overrides from bypassing constructor validation.
    public final synchronized void setOccupants(int occupants) {
        if (occupants < 0) {
            throw new IllegalArgumentException("Occupants cannot be negative.");
        }
        this.occupants = occupants;
    }

    public abstract String getType();

    public abstract double getBaseRatePerKL();

    public abstract double getMonthlyQuotaLitres();

    /**
     * Overridable hook: residential units flag heavy 1-5 AM flow as a leak;
     * common areas override this to false because overnight irrigation is normal.
     */
    protected boolean checksNightFlow() {
        return true;
    }

    public synchronized void addRecord(UsageRecord record) throws InvalidReadingException {
        if (record == null) {
            throw new InvalidReadingException("Usage record cannot be null.");
        }
        if (record.getLitres() < 0 || record.getNightLitres() < 0) {
            throw new InvalidReadingException("Usage values cannot be negative.");
        }
        if (record.getNightLitres() > record.getLitres()) {
            throw new InvalidReadingException("Night usage (1-5 AM) cannot exceed total usage.");
        }
        if (record.getDate().isAfter(LocalDate.now())) {
            throw new InvalidReadingException("Reading date cannot be in the future: " + record.getDate());
        }

        // Replace an existing reading on the same date, then keep records sorted chronologically.
        records.removeIf(existing -> existing.getDate().equals(record.getDate()));
        records.add(record);
        records.sort(Comparator.comparing(UsageRecord::getDate));
    }

    /** Returns a defensive copy so callers cannot modify internal list state. */
    public synchronized List<UsageRecord> getRecords() {
        return new ArrayList<>(records);
    }

    public synchronized double getMonthlyUsage(YearMonth month) {
        if (month == null) {
            return 0.0;
        }
        return records.stream()
                .filter(r -> YearMonth.from(r.getDate()).equals(month))
                .mapToDouble(UsageRecord::getLitres)
                .sum();
    }

    public synchronized int getRecordCount(YearMonth month) {
        if (month == null) {
            return 0;
        }
        return (int) records.stream()
                .filter(r -> YearMonth.from(r.getDate()).equals(month))
                .count();
    }

    public boolean hasData(YearMonth month) {
        return getRecordCount(month) > 0;
    }

    public synchronized double getDailyAverage(YearMonth month) {
        int count = getRecordCount(month);
        return count == 0 ? 0.0 : getMonthlyUsage(month) / count;
    }

    /**
     * Progressive 3-tier billing using polymorphic quota and base rate:
     * Tier 1 (<= quota) at 1x rate, Tier 2 (<= 1.5x quota) at 1.5x rate, Tier 3 (> 1.5x) at 2.5x rate.
     */
    @Override
    public double calculateBill(YearMonth month) {
        double usage = getMonthlyUsage(month);
        if (usage <= 0.0) {
            return 0.0;
        }
        double quota = Math.max(0.0, getMonthlyQuotaLitres());
        double rate = getBaseRatePerKL();

        double tier1 = Math.min(usage, quota);
        double tier2 = Math.min(Math.max(0.0, usage - quota), quota * 0.5);
        double tier3 = Math.max(0.0, usage - quota * 1.5);

        return (tier1 * rate + tier2 * rate * 1.5 + tier3 * rate * 2.5) / 1000.0;
    }

    public double getUsageRatio(YearMonth month) {
        double quota = getMonthlyQuotaLitres();
        return quota <= 0.0 ? 0.0 : getMonthlyUsage(month) / quota;
    }

    public int getConservationScore(YearMonth month) {
        double ratio = getUsageRatio(month);
        if (ratio <= 0.6) {
            return 100;
        }
        long score = Math.round(100.0 - (ratio - 0.6) * 100.0);
        return (int) Math.max(0L, score);
    }

    public static String scoreLabel(int score) {
        if (score >= 80) return "Excellent";
        if (score >= 60) return "Good";
        if (score >= 40) return "Needs improvement";
        return "Poor";
    }

    @Override
    public synchronized String getAnomalyReason() {
        if (records.isEmpty()) {
            return null;
        }
        UsageRecord latest = records.get(records.size() - 1);

        if (checksNightFlow()
                && latest.getNightLitres() > 50.0
                && latest.getNightLitres() > 0.20 * latest.getLitres()) {
            return String.format(
                    Locale.ENGLISH,
                    "Heavy night-time flow on %s (%.1f L between 1-5 AM out of %.1f L) - possible leak",
                    latest.getDate(), latest.getNightLitres(), latest.getLitres());
        }

        if (records.size() >= 4) {
            double earlierSum = 0.0;
            for (int i = 0; i < records.size() - 1; i++) {
                earlierSum += records.get(i).getLitres();
            }
            double earlierAvg = earlierSum / (records.size() - 1);
            if (earlierAvg > 0.0 && latest.getLitres() > 2.0 * earlierAvg) {
                return String.format(
                        Locale.ENGLISH,
                        "Usage spike on %s: %.1f L vs usual %.1f L/day",
                        latest.getDate(), latest.getLitres(), earlierAvg);
            }
        }

        return null;
    }

    @Override
    public boolean hasAnomaly() {
        return getAnomalyReason() != null;
    }

    @Override
    public String toString() {
        return id + " (" + getType() + ")";
    }
}
