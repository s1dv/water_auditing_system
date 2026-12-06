package com.wateraudit;

import com.wateraudit.service.LeakMonitor;
import com.wateraudit.service.WaterAuditManager;
import com.wateraudit.web.WaterAuditServer;

import java.io.IOException;

/**
 * Application entry point: starts the background LeakMonitor daemon thread
 * and the pure-Java HTTP backend server on port 8080.
 */
public class Main {

    public static void main(String[] args) throws IOException {
        int port = 8080;
        WaterAuditManager manager = new WaterAuditManager();

        LeakMonitor monitor = new LeakMonitor(manager, 5000L, flagged -> {
            // LeakMonitor scans in the background; frontend polls /api/dashboard for live updates.
        });
        Thread monitorThread = new Thread(monitor, "LeakMonitor-Daemon");
        monitorThread.setDaemon(true);
        monitorThread.start();

        WaterAuditServer server = new WaterAuditServer(manager, monitor, port);
        server.start();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            monitor.stop();
            server.stop();
        }));

        System.out.println("WaterAudit Java Backend running at http://localhost:" + port);
        System.out.println("Press Ctrl+C to stop.");
    }
}
