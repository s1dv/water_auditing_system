package com.wateraudit.model;

/**
 * Independent villa unit: Rs. 14/kL base rate, 150 L/person/day + 3,000 L garden allowance.
 */
public class Villa extends Unit {

    private static final double BASE_RATE_PER_KL = 14.0;
    private static final double LITRES_PER_PERSON_PER_DAY = 150.0;
    private static final double GARDEN_ALLOWANCE_LITRES = 3000.0;

    public Villa(String id, String ownerName, int occupants) {
        super(id, ownerName, occupants);
    }

    @Override
    public String getType() {
        return "Villa";
    }

    @Override
    public double getBaseRatePerKL() {
        return BASE_RATE_PER_KL;
    }

    @Override
    public double getMonthlyQuotaLitres() {
        return getOccupants() * LITRES_PER_PERSON_PER_DAY * 30.0 + GARDEN_ALLOWANCE_LITRES;
    }
}
