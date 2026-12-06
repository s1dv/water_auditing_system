package com.wateraudit.service;

import com.wateraudit.exception.DuplicateUnitException;
import com.wateraudit.exception.InvalidReadingException;
import com.wateraudit.exception.UnitNotFoundException;
import com.wateraudit.model.Monitorable;
import com.wateraudit.model.Unit;
import com.wateraudit.model.UsageRecord;
import com.wateraudit.util.Report;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Thread-safe central service managing units, usage records, stream analytics,
 * generic reporting, and CSV persistence.
 */
public class WaterAuditManager {

    private static final DateTimeFormatter MONTH_FORMAT =
            DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);

    private final Map<String, Unit> units = new LinkedHashMap<>();

    public synchronized void addUnit(Unit unit) throws DuplicateUnitException {
        if (unit == null) {
            throw new IllegalArgumentException("Unit cannot be null.");
        }
        String key = unit.getId();
        if (units.containsKey(key)) {
            throw new DuplicateUnitException("Unit ID '" + key + "' is already registered.");
        }
        units.put(key, unit);
    }

    public synchronized void removeUnit(String id) throws UnitNotFoundException {
        String key = normalizeId(id);
        if (!units.containsKey(key)) {
            throw new UnitNotFoundException("Unit not found: " + key);
        }
        units.remove(key);
    }

    public synchronized Unit getUnit(String id) throws UnitNotFoundException {
        String key = normalizeId(id);
        Unit unit = units.get(key);
        if (unit == null) {
            throw new UnitNotFoundException("Unit not found: " + key);
        }
        return unit;
    }

    public synchronized List<Unit> getAllUnits() {
        return new ArrayList<>(units.values());
    }

    public synchronized void clear() {
        units.clear();
    }

    public synchronized void logUsage(String id, LocalDate date, double litres, double nightLitres)
            throws UnitNotFoundException, InvalidReadingException {
        if (date == null) {
            throw new InvalidReadingException("Reading date cannot be null.");
        }
        Unit unit = getUnit(id);
        unit.addRecord(new UsageRecord(date, litres, nightLitres));
    }

    public synchronized double totalUsage(YearMonth month) {
        return units.values().stream()
                .mapToDouble(u -> u.getMonthlyUsage(month))
                .sum();
    }

    public synchronized double totalBill(YearMonth month) {
        return units.values().stream()
                .mapToDouble(u -> u.calculateBill(month))
                .sum();
    }

    public synchronized List<Unit> topConsumers(YearMonth month, int n) {
        if (n <= 0) {
            return List.of();
        }
        return units.values().stream()
                .filter(u -> u.hasData(month))
                .sorted(Comparator.comparingDouble((Unit u) -> u.getMonthlyUsage(month)).reversed())
                .limit(n)
                .collect(Collectors.toList());
    }

    public synchronized List<Unit> overQuota(YearMonth month) {
        return units.values().stream()
                .filter(u -> u.getUsageRatio(month) > 1.0)
                .sorted(Comparator.comparingDouble((Unit u) -> u.getUsageRatio(month)).reversed())
                .collect(Collectors.toList());
    }

    public synchronized List<Unit> withAnomalies() {
        return units.values().stream()
                .filter(Monitorable::hasAnomaly)
                .collect(Collectors.toList());
    }

    /**
     * Compares daily averages between {@code month} and {@code month - 1}
     * so partial months are fairly compared against full previous months.
     */
    public synchronized double litresSavedVsPreviousMonth(YearMonth month) {
        if (month == null) {
            return 0.0;
        }
        YearMonth previous = month.minusMonths(1);
        return units.values().stream()
                .filter(u -> u.hasData(month) && u.hasData(previous))
                .mapToDouble(u -> Math.max(0.0, u.getDailyAverage(previous) - u.getDailyAverage(month))
                        * u.getRecordCount(month))
                .sum();
    }

    public synchronized String buildReport(YearMonth month) {
        String monthLabel = month.format(MONTH_FORMAT);
        StringBuilder sb = new StringBuilder();
        sb.append("============================================================\n");
        sb.append("  APARTMENT WATER AUDIT REPORT - ").append(monthLabel.toUpperCase(Locale.ENGLISH)).append('\n');
        sb.append("  SDG 6 (Clean Water) & SDG 11 (Sustainable Communities)\n");
        sb.append("============================================================\n");
        sb.append(String.format(Locale.ENGLISH, "Units monitored           : %d%n", units.size()));
        sb.append(String.format(Locale.ENGLISH, "Total consumption         : %.1f L%n", totalUsage(month)));
        sb.append(String.format(Locale.ENGLISH, "Total billed              : Rs. %.2f%n", totalBill(month)));
        sb.append(String.format(Locale.ENGLISH, "Est. saved vs last month  : %.1f L%n%n",
                litresSavedVsPreviousMonth(month)));

        sb.append(new Report<>(
                "Top 5 consumers",
                topConsumers(month, 5),
                u -> String.format(Locale.ENGLISH, "%s (%s) - %.1f L | Bill: Rs. %.2f",
                        u.getId(), u.getOwnerName(), u.getMonthlyUsage(month), u.calculateBill(month)))
                .render()).append('\n');

        sb.append(new Report<>(
                "Units over their quota",
                overQuota(month),
                u -> String.format(Locale.ENGLISH, "%s (%s) - %.1f%% of quota | Bill: Rs. %.2f",
                        u.getId(), u.getOwnerName(), u.getUsageRatio(month) * 100.0, u.calculateBill(month)))
                .render()).append('\n');

        List<Unit> bestSavers = units.values().stream()
                .filter(u -> u.hasData(month))
                .sorted(Comparator.comparingInt((Unit u) -> u.getConservationScore(month)).reversed()
                        .thenComparingDouble(u -> u.getUsageRatio(month)))
                .limit(3)
                .collect(Collectors.toList());
        sb.append(new Report<>(
                "Best water savers",
                bestSavers,
                u -> {
                    int score = u.getConservationScore(month);
                    return String.format(Locale.ENGLISH, "%s (%s) - Score: %d (%s)",
                            u.getId(), u.getOwnerName(), score, Unit.scoreLabel(score));
                }).render()).append('\n');

        sb.append(new Report<>(
                "Active leak / spike alerts",
                withAnomalies(),
                u -> String.format(Locale.ENGLISH, "%s (%s) - %s",
                        u.getId(), u.getOwnerName(), u.getAnomalyReason()))
                .render());

        return sb.toString();
    }

    public synchronized void saveTo(Path path) throws IOException {
        FileStore.save(getAllUnits(), path);
    }

    public synchronized void loadFrom(Path path) throws IOException {
        replaceAll(FileStore.load(path));
    }

    public synchronized String exportCsvString() throws IOException {
        return FileStore.toCsvString(getAllUnits());
    }

    public synchronized void importCsvString(String csvContent) throws IOException {
        replaceAll(FileStore.fromCsvString(csvContent));
    }

    private void replaceAll(List<Unit> loaded) {
        units.clear();
        for (Unit unit : loaded) {
            units.put(unit.getId(), unit);
        }
    }

    private static String normalizeId(String id) throws UnitNotFoundException {
        if (id == null || id.trim().isEmpty()) {
            throw new UnitNotFoundException("Unit ID cannot be empty.");
        }
        return id.trim().toUpperCase(Locale.ROOT);
    }
}
