package com.wateraudit.model;

/**
 * Shared community area (e.g., garden, clubhouse) with a fixed monthly quota.
 * Overrides checksNightFlow() to false because overnight irrigation is normal.
 */
public class CommonArea extends Unit {

    private static final double BASE_RATE_PER_KL = 12.0;
    private final double monthlyQuotaLitres;

    public CommonArea(String id, String areaName, double monthlyQuotaLitres) {
        super(id, areaName, 0);
        if (monthlyQuotaLitres <= 0.0) {
            throw new IllegalArgumentException("Common area monthly quota must be greater than 0.");
        }
        this.monthlyQuotaLitres = monthlyQuotaLitres;
    }

    @Override
    public String getType() {
        return "Common Area";
    }

    @Override
    public double getBaseRatePerKL() {
        return BASE_RATE_PER_KL;
    }

    @Override
    public double getMonthlyQuotaLitres() {
        return monthlyQuotaLitres;
    }

    @Override
    protected boolean checksNightFlow() {
        return false;
    }
}
