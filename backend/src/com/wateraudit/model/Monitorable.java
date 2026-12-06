package com.wateraudit.model;

/**
 * Interface representing any entity monitored for leaks or abnormal usage spikes.
 */
public interface Monitorable {
    boolean hasAnomaly();
    String getAnomalyReason();
}
