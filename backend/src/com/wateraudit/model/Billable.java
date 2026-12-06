package com.wateraudit.model;

import java.time.YearMonth;

/**
 * Interface representing any entity that can compute a monthly water bill.
 */
public interface Billable {
    double calculateBill(YearMonth month);
}
