package com.wateraudit.service;

import com.wateraudit.exception.InvalidReadingException;
import com.wateraudit.model.CommonArea;
import com.wateraudit.model.Flat;
import com.wateraudit.model.Unit;
import com.wateraudit.model.UsageRecord;
import com.wateraudit.model.Villa;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Utility class with a private constructor handling CSV File I/O for units and readings.
 */
public final class FileStore {

    private FileStore() {
    }

    public static void save(Collection<Unit> units, Path path) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            writeCsv(units, writer);
        }
    }

    public static String toCsvString(Collection<Unit> units) throws IOException {
        StringWriter sw = new StringWriter();
        try (BufferedWriter writer = new BufferedWriter(sw)) {
            writeCsv(units, writer);
        }
        return sw.toString();
    }

    public static List<Unit> load(Path path) throws IOException {
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            return readCsv(reader);
        }
    }

    public static List<Unit> fromCsvString(String csvContent) throws IOException {
        try (BufferedReader reader = new BufferedReader(new StringReader(csvContent == null ? "" : csvContent))) {
            return readCsv(reader);
        }
    }

    private static void writeCsv(Collection<Unit> units, BufferedWriter writer) throws IOException {
        for (Unit unit : units) {
            String safeOwner = unit.getOwnerName()
                    .replace(',', ' ')
                    .replace('\r', ' ')
                    .replace('\n', ' ')
                    .trim();
            long quota = Math.round(unit.getMonthlyQuotaLitres());
            writer.write(String.format(
                    Locale.ROOT,
                    "UNIT,%s,%s,%s,%d,%d",
                    unit.getType(), unit.getId(), safeOwner, unit.getOccupants(), quota));
            writer.newLine();

            for (UsageRecord record : unit.getRecords()) {
                writer.write(String.format(
                        Locale.ROOT,
                        "REC,%s,%s,%.2f,%.2f",
                        unit.getId(), record.getDate(), record.getLitres(), record.getNightLitres()));
                writer.newLine();
            }
        }
    }

    private static List<Unit> readCsv(BufferedReader reader) throws IOException {
        Map<String, Unit> loadedUnits = new LinkedHashMap<>();
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.trim().isEmpty()) {
                continue;
            }
            String[] parts = line.split(",", -1);
            String tag = parts[0].trim();

            if ("UNIT".equals(tag)) {
                if (parts.length != 6) {
                    throw badLine(line, null);
                }
                try {
                    String type = parts[1].trim();
                    String id = parts[2].trim();
                    String owner = parts[3].trim();
                    int occupants = Integer.parseInt(parts[4].trim());
                    long quota = Long.parseLong(parts[5].trim());

                    Unit unit;
                    if ("Flat".equals(type)) {
                        unit = new Flat(id, owner, occupants);
                    } else if ("Villa".equals(type)) {
                        unit = new Villa(id, owner, occupants);
                    } else {
                        unit = new CommonArea(id, owner, (double) quota);
                    }

                    if (loadedUnits.containsKey(unit.getId())) {
                        throw badLine(line, null);
                    }
                    loadedUnits.put(unit.getId(), unit);
                } catch (IllegalArgumentException ex) {
                    throw badLine(line, ex);
                }
            } else if ("REC".equals(tag)) {
                if (parts.length != 5) {
                    throw badLine(line, null);
                }
                try {
                    String unitId = parts[1].trim().toUpperCase(Locale.ROOT);
                    Unit unit = loadedUnits.get(unitId);
                    if (unit == null) {
                        throw badLine(line, null);
                    }
                    LocalDate date = LocalDate.parse(parts[2].trim());
                    double litres = Double.parseDouble(parts[3].trim());
                    double nightLitres = Double.parseDouble(parts[4].trim());
                    unit.addRecord(new UsageRecord(date, litres, nightLitres));
                } catch (DateTimeParseException | IllegalArgumentException | InvalidReadingException ex) {
                    throw badLine(line, ex);
                }
            } else {
                throw badLine(line, null);
            }
        }
        return new ArrayList<>(loadedUnits.values());
    }

    private static IOException badLine(String line, Throwable cause) {
        String msg = "File is not a valid data file. Bad line: " + line;
        return cause == null ? new IOException(msg) : new IOException(msg, cause);
    }
}
