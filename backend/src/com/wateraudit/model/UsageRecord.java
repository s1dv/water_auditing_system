package com.wateraudit.model;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Immutable daily meter reading storing total litres and night-time flow (1 AM - 5 AM).
 */
public final class UsageRecord {
    private final LocalDate date;
    private final double litres;
    private final double nightLitres;

    public UsageRecord(LocalDate date, double litres, double nightLitres) {
        this.date = Objects.requireNonNull(date, "Date cannot be null.");
        this.litres = litres;
        this.nightLitres = nightLitres;
    }

    public LocalDate getDate() {
        return date;
    }

    public double getLitres() {
        return litres;
    }

    public double getNightLitres() {
        return nightLitres;
    }

    @Override
    public String toString() {
        return String.format("%s: %.1f L (night: %.1f L)", date, litres, nightLitres);
    }
}
