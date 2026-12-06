package com.wateraudit.service;

import com.wateraudit.model.Unit;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Background Runnable daemon that scans for leaks/spikes on an interval
 * and updates the latest scan timestamp safely.
 */
public class LeakMonitor implements Runnable {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final WaterAuditManager manager;
    private final long intervalMillis;
    private final Consumer<List<Unit>> listener;
    private volatile boolean running = true;
    private volatile String lastScanTime = "--:--:--";

    public LeakMonitor(WaterAuditManager manager, long intervalMillis, Consumer<List<Unit>> listener) {
        this.manager = Objects.requireNonNull(manager, "Manager cannot be null.");
        this.intervalMillis = Math.max(200L, intervalMillis);
        this.listener = Objects.requireNonNull(listener, "Listener cannot be null.");
    }

    @Override
    public void run() {
        while (running) {
            lastScanTime = LocalTime.now().format(TIME_FORMAT);
            listener.accept(manager.withAnomalies());
            try {
                Thread.sleep(intervalMillis);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    public String getLastScanTime() {
        return lastScanTime;
    }

    public void stop() {
        running = false;
    }
}
