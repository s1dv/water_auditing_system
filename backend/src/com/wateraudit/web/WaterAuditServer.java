package com.wateraudit.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wateraudit.exception.DuplicateUnitException;
import com.wateraudit.exception.InvalidReadingException;
import com.wateraudit.exception.UnitNotFoundException;
import com.wateraudit.model.CommonArea;
import com.wateraudit.model.Flat;
import com.wateraudit.model.Unit;
import com.wateraudit.model.UsageRecord;
import com.wateraudit.model.Villa;
import com.wateraudit.service.LeakMonitor;
import com.wateraudit.service.WaterAuditManager;
import com.wateraudit.util.DemoData;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * Lightweight HTTP API server built with JDK's built-in HttpServer.
 * Connects the React + Tailwind frontend to the Java OOP domain model.
 */
public class WaterAuditServer {

    private static final DateTimeFormatter MONTH_LABEL_FORMAT =
            DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);

    private final WaterAuditManager manager;
    private final LeakMonitor leakMonitor;
    private final int port;
    private HttpServer server;

    public WaterAuditServer(WaterAuditManager manager, LeakMonitor leakMonitor, int port) {
        this.manager = manager;
        this.leakMonitor = leakMonitor;
        this.port = port;
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newCachedThreadPool());

        server.createContext("/api/dashboard", this::handleDashboard);
        server.createContext("/api/demo", this::handleDemo);
        server.createContext("/api/units", this::handleUnits);
        server.createContext("/api/readings", this::handleReadings);
        server.createContext("/api/report", this::handleReport);
        server.createContext("/api/csv", this::handleCsv);
        server.createContext("/", this::handleStatic);

        server.start();
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private void handleDashboard(HttpExchange ex) throws IOException {
        if (handleCorsPreflight(ex)) return;
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, JsonUtil.errorJson("Method not allowed."));
            return;
        }

        YearMonth month = parseMonthQuery(ex.getRequestURI().getRawQuery());
        List<Unit> allUnits = manager.getAllUnits();
        List<Unit> anomalies = manager.withAnomalies();

        StringBuilder json = new StringBuilder();
        json.append('{');
        json.append("\"month\":").append(JsonUtil.quote(month.toString())).append(',');
        json.append("\"monthLabel\":").append(JsonUtil.quote(month.format(MONTH_LABEL_FORMAT))).append(',');
        json.append("\"lastScanTime\":").append(JsonUtil.quote(leakMonitor.getLastScanTime())).append(',');

        json.append("\"availableMonths\":[");
        YearMonth now = YearMonth.now();
        for (int i = 0; i < 6; i++) {
            YearMonth ym = now.minusMonths(i);
            if (i > 0) json.append(',');
            json.append('{')
                    .append("\"value\":").append(JsonUtil.quote(ym.toString())).append(',')
                    .append("\"label\":").append(JsonUtil.quote(ym.format(MONTH_LABEL_FORMAT)))
                    .append('}');
        }
        json.append("],");

        json.append("\"summary\":{")
                .append("\"unitsCount\":").append(allUnits.size()).append(',')
                .append("\"totalUsage\":").append(formatNum(manager.totalUsage(month))).append(',')
                .append("\"totalBill\":").append(formatNum(manager.totalBill(month))).append(',')
                .append("\"savedLitres\":").append(formatNum(manager.litresSavedVsPreviousMonth(month))).append(',')
                .append("\"alertCount\":").append(anomalies.size())
                .append("},");

        json.append("\"units\":[");
        for (int i = 0; i < allUnits.size(); i++) {
            if (i > 0) json.append(',');
            json.append(unitToJson(allUnits.get(i), month));
        }
        json.append("],");

        json.append("\"alerts\":[");
        for (int i = 0; i < anomalies.size(); i++) {
            if (i > 0) json.append(',');
            Unit u = anomalies.get(i);
            json.append('{')
                    .append("\"id\":").append(JsonUtil.quote(u.getId())).append(',')
                    .append("\"type\":").append(JsonUtil.quote(u.getType())).append(',')
                    .append("\"ownerName\":").append(JsonUtil.quote(u.getOwnerName())).append(',')
                    .append("\"reason\":").append(JsonUtil.quote(u.getAnomalyReason()))
                    .append('}');
        }
        json.append("]}");

        sendJson(ex, 200, json.toString());
    }

    private void handleDemo(HttpExchange ex) throws IOException {
        if (handleCorsPreflight(ex)) return;
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, JsonUtil.errorJson("Method not allowed."));
            return;
        }
        DemoData.populate(manager);
        sendJson(ex, 200, "{\"message\":\"Loaded 8 demo units and 45 days of readings.\"}");
    }

    private void handleUnits(HttpExchange ex) throws IOException {
        if (handleCorsPreflight(ex)) return;
        String method = ex.getRequestMethod().toUpperCase(Locale.ROOT);
        String path = ex.getRequestURI().getPath();

        if ("POST".equals(method) && "/api/units".equals(path)) {
            try {
                Map<String, String> body = JsonUtil.parseObject(readBody(ex));
                String id = body.getOrDefault("id", "").trim();
                String type = body.getOrDefault("type", "Flat").trim();
                String owner = body.getOrDefault("ownerName", "").trim();

                Unit unit;
                if ("Flat".equalsIgnoreCase(type)) {
                    int occupants = parsePositiveInt(body.get("occupants"), "Occupants");
                    unit = new Flat(id, owner, occupants);
                } else if ("Villa".equalsIgnoreCase(type)) {
                    int occupants = parsePositiveInt(body.get("occupants"), "Occupants");
                    unit = new Villa(id, owner, occupants);
                } else if ("Common Area".equalsIgnoreCase(type)) {
                    double quota = parsePositiveDouble(body.get("quota"), "Monthly quota");
                    unit = new CommonArea(id, owner, quota);
                } else {
                    throw new IllegalArgumentException("Invalid unit type: " + type);
                }

                manager.addUnit(unit);
                sendJson(ex, 201, "{\"message\":\"Added unit " + unit.getId() + ".\"}");
            } catch (DuplicateUnitException dup) {
                sendJson(ex, 409, JsonUtil.errorJson(dup.getMessage()));
            } catch (IllegalArgumentException bad) {
                sendJson(ex, 400, JsonUtil.errorJson(bad.getMessage()));
            }
            return;
        }

        if ("DELETE".equals(method) && path.startsWith("/api/units/")) {
            String rawId = path.substring("/api/units/".length());
            String id = URLDecoder.decode(rawId, StandardCharsets.UTF_8);
            try {
                manager.removeUnit(id);
                sendJson(ex, 200, "{\"message\":\"Removed unit " + id.toUpperCase(Locale.ROOT) + ".\"}");
            } catch (UnitNotFoundException notFound) {
                sendJson(ex, 404, JsonUtil.errorJson(notFound.getMessage()));
            }
            return;
        }

        if ("GET".equals(method) && path.startsWith("/api/units/") && path.endsWith("/records")) {
            String rawId = path.substring("/api/units/".length(), path.length() - "/records".length());
            String id = URLDecoder.decode(rawId, StandardCharsets.UTF_8);
            try {
                Unit unit = manager.getUnit(id);
                List<UsageRecord> records = unit.getRecords();
                StringBuilder json = new StringBuilder("[");
                for (int i = records.size() - 1; i >= 0; i--) {
                    if (i < records.size() - 1) json.append(',');
                    UsageRecord r = records.get(i);
                    json.append('{')
                            .append("\"date\":").append(JsonUtil.quote(r.getDate().toString())).append(',')
                            .append("\"litres\":").append(formatNum(r.getLitres())).append(',')
                            .append("\"nightLitres\":").append(formatNum(r.getNightLitres()))
                            .append('}');
                }
                json.append(']');
                sendJson(ex, 200, json.toString());
            } catch (UnitNotFoundException notFound) {
                sendJson(ex, 404, JsonUtil.errorJson(notFound.getMessage()));
            }
            return;
        }

        sendJson(ex, 404, JsonUtil.errorJson("Endpoint not found."));
    }

    private void handleReadings(HttpExchange ex) throws IOException {
        if (handleCorsPreflight(ex)) return;
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, JsonUtil.errorJson("Method not allowed."));
            return;
        }

        try {
            Map<String, String> body = JsonUtil.parseObject(readBody(ex));
            String unitId = body.getOrDefault("unitId", "").trim();
            String dateText = body.getOrDefault("date", "").trim();
            if (dateText.isEmpty()) {
                throw new InvalidReadingException("Date cannot be empty.");
            }
            LocalDate date = LocalDate.parse(dateText);
            double litres = parseDouble(body.get("litres"), "Total usage");
            String nightRaw = body.getOrDefault("nightLitres", "").trim();
            double nightLitres = nightRaw.isEmpty() ? 0.0 : parseDouble(nightRaw, "Night usage");

            manager.logUsage(unitId, date, litres, nightLitres);
            sendJson(ex, 201, "{\"message\":\"Saved reading for " + unitId.toUpperCase(Locale.ROOT) + ".\"}");
        } catch (UnitNotFoundException notFound) {
            sendJson(ex, 404, JsonUtil.errorJson(notFound.getMessage()));
        } catch (DateTimeParseException badDate) {
            sendJson(ex, 400, JsonUtil.errorJson("Date must be in yyyy-MM-dd format."));
        } catch (InvalidReadingException | IllegalArgumentException badInput) {
            sendJson(ex, 400, JsonUtil.errorJson(badInput.getMessage()));
        }
    }

    private void handleReport(HttpExchange ex) throws IOException {
        if (handleCorsPreflight(ex)) return;
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, JsonUtil.errorJson("Method not allowed."));
            return;
        }
        YearMonth month = parseMonthQuery(ex.getRequestURI().getRawQuery());
        String reportText = manager.buildReport(month);
        String json = "{\"month\":" + JsonUtil.quote(month.toString())
                + ",\"reportText\":" + JsonUtil.quote(reportText) + "}";
        sendJson(ex, 200, json);
    }

    private void handleCsv(HttpExchange ex) throws IOException {
        if (handleCorsPreflight(ex)) return;
        String method = ex.getRequestMethod().toUpperCase(Locale.ROOT);
        if ("GET".equals(method)) {
            String csv = manager.exportCsvString();
            byte[] bytes = csv.getBytes(StandardCharsets.UTF_8);
            addCorsHeaders(ex);
            ex.getResponseHeaders().set("Content-Type", "text/csv; charset=utf-8");
            ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"water-audit-data.csv\"");
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
            return;
        }
        if ("POST".equals(method)) {
            try {
                String csvBody = readBody(ex);
                manager.importCsvString(csvBody);
                sendJson(ex, 200, "{\"message\":\"Imported CSV data (" + manager.getAllUnits().size() + " units).\"}");
            } catch (IOException badCsv) {
                sendJson(ex, 400, JsonUtil.errorJson(badCsv.getMessage()));
            }
            return;
        }
        sendJson(ex, 405, JsonUtil.errorJson("Method not allowed."));
    }

    private void handleStatic(HttpExchange ex) throws IOException {
        if (handleCorsPreflight(ex)) return;
        Path distDir = resolveFrontendDist();
        if (distDir == null) {
            String msg = "WaterAudit Java Backend is running. Start the React frontend dev server (npm run dev) or build frontend/dist.";
            byte[] bytes = msg.getBytes(StandardCharsets.UTF_8);
            addCorsHeaders(ex);
            ex.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
            return;
        }

        String reqPath = ex.getRequestURI().getPath();
        if ("/".equals(reqPath)) {
            reqPath = "/index.html";
        }
        Path candidate = distDir.resolve(reqPath.substring(1)).normalize();
        if (!candidate.startsWith(distDir) || !Files.isRegularFile(candidate)) {
            candidate = distDir.resolve("index.html");
        }
        byte[] bytes = Files.readAllBytes(candidate);
        ex.getResponseHeaders().set("Content-Type", guessMimeType(candidate.getFileName().toString()));
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static Path resolveFrontendDist() {
        List<Path> candidates = List.of(
                Path.of("frontend", "dist"),
                Path.of("..", "frontend", "dist")
        );
        for (Path p : candidates) {
            if (Files.isDirectory(p) && Files.isRegularFile(p.resolve("index.html"))) {
                return p.toAbsolutePath().normalize();
            }
        }
        return null;
    }

    private static String guessMimeType(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".html")) return "text/html; charset=utf-8";
        if (lower.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (lower.endsWith(".css")) return "text/css; charset=utf-8";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".json")) return "application/json; charset=utf-8";
        return "application/octet-stream";
    }

    private static String unitToJson(Unit u, YearMonth month) {
        boolean hasData = u.hasData(month);
        int score = u.getConservationScore(month);
        String reason = u.getAnomalyReason();
        String status;
        if (reason != null) {
            status = "LEAK ALERT";
        } else if (!hasData) {
            status = "No data";
        } else if (u.getUsageRatio(month) > 1.0) {
            status = "OVER QUOTA";
        } else {
            status = "OK";
        }

        return new StringBuilder()
                .append('{')
                .append("\"id\":").append(JsonUtil.quote(u.getId())).append(',')
                .append("\"type\":").append(JsonUtil.quote(u.getType())).append(',')
                .append("\"ownerName\":").append(JsonUtil.quote(u.getOwnerName())).append(',')
                .append("\"occupants\":").append(u.getOccupants()).append(',')
                .append("\"baseRatePerKL\":").append(formatNum(u.getBaseRatePerKL())).append(',')
                .append("\"quota\":").append(formatNum(u.getMonthlyQuotaLitres())).append(',')
                .append("\"usage\":").append(formatNum(u.getMonthlyUsage(month))).append(',')
                .append("\"bill\":").append(formatNum(u.calculateBill(month))).append(',')
                .append("\"hasData\":").append(hasData).append(',')
                .append("\"score\":").append(score).append(',')
                .append("\"scoreLabel\":").append(JsonUtil.quote(Unit.scoreLabel(score))).append(',')
                .append("\"status\":").append(JsonUtil.quote(status)).append(',')
                .append("\"anomalyReason\":").append(JsonUtil.quote(reason))
                .append('}')
                .toString();
    }

    private static YearMonth parseMonthQuery(String query) {
        if (query != null) {
            for (String pair : query.split("&")) {
                String[] kv = pair.split("=", 2);
                if (kv.length == 2 && "month".equals(kv[0])) {
                    try {
                        return YearMonth.parse(URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
                    } catch (DateTimeParseException ignored) {
                    }
                }
            }
        }
        return YearMonth.now();
    }

    private static int parsePositiveInt(String raw, String field) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException(field + " cannot be empty.");
        }
        int val;
        try {
            val = Integer.parseInt(text);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(field + " must be a whole number.");
        }
        if (val <= 0) {
            throw new IllegalArgumentException(field + " must be greater than 0.");
        }
        return val;
    }

    private static double parsePositiveDouble(String raw, String field) {
        double val = parseDouble(raw, field);
        if (val <= 0.0) {
            throw new IllegalArgumentException(field + " must be greater than 0.");
        }
        return val;
    }

    private static double parseDouble(String raw, String field) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException(field + " cannot be empty.");
        }
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(field + " must be a number.");
        }
    }

    private static String formatNum(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String readBody(HttpExchange ex) throws IOException {
        try (InputStream is = ex.getRequestBody()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static boolean handleCorsPreflight(HttpExchange ex) throws IOException {
        if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
            addCorsHeaders(ex);
            ex.sendResponseHeaders(204, -1);
            return true;
        }
        return false;
    }

    private static void addCorsHeaders(HttpExchange ex) {
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
    }

    private static void sendJson(HttpExchange ex, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        addCorsHeaders(ex);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
