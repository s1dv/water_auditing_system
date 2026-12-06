package com.wateraudit.model;

/**
 * Residential flat unit: Rs. 10/kL base rate and 135 L/person/day quota.
 */
public class Flat extends Unit {

    private static final double BASE_RATE_PER_KL = 10.0;
    private static final double LITRES_PER_PERSON_PER_DAY = 135.0;

    public Flat(String id, String ownerName, int occupants) {
        super(id, ownerName, occupants);
    }

    @Override
    public String getType() {
        return "Flat";
    }

    @Override
    public double getBaseRatePerKL() {
        return BASE_RATE_PER_KL;
    }

    @Override
    public double getMonthlyQuotaLitres() {
        return getOccupants() * LITRES_PER_PERSON_PER_DAY * 30.0;
    }
}
