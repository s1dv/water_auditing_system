# Apartment Water Audit System (React + Tailwind CSS + Java Backend)

A simple, clean full-stack web application built to demonstrate core **Java OOP fundamentals** with a **React + Tailwind CSS** frontend and a **strictly pure-Java HTTP backend** (`com.sun.net.httpserver.HttpServer`, zero external JARs).

**UN SDGs addressed:**
- **SDG 6 (Clean Water and Sanitation):** Per-unit metering, progressive 3-tier billing, conservation scoring, and automated night-time leak / spike detection.
- **SDG 11 (Sustainable Cities and Communities):** Transparent community-level dashboards, month-over-month savings tracking, and exportable monthly audit reports.

---

## Folder Structure

```text
WaterAudit/
  README.md
  backend/
    src/com/wateraudit/
      Main.java                 # Starts LeakMonitor daemon + Java HTTP server (port 8080)
      SmokeTest.java            # 21 headless OOP checks (no server/UI required)
      exception/
        DuplicateUnitException.java
        InvalidReadingException.java
        UnitNotFoundException.java
      model/
        Billable.java
        Monitorable.java
        UsageRecord.java
        Unit.java               # Abstract base class
        Flat.java
        Villa.java
        CommonArea.java
      service/
        WaterAuditManager.java  # Synchronized registry + Java Streams analytics
        LeakMonitor.java        # Background Runnable daemon thread
        FileStore.java          # CSV persistence (utility class, private constructor)
      util/
        Report.java             # Generic Report<T> formatter
        DemoData.java           # 8 units, 45 days of deterministic sample data
      web/
        JsonUtil.java           # Pure-Java JSON helper
        WaterAuditServer.java   # REST API + static file server
  frontend/
    package.json
    vite.config.js              # Proxies /api -> http://localhost:8080
    index.html
    src/
      main.jsx
      index.css
      App.jsx                   # 4 simple tabs: Dashboard, Units, Log Usage, Alerts & Report
```

---

## Class Diagram

```mermaid
classDiagram
    class Billable {
        <<interface>>
        +calculateBill(YearMonth) double
    }
    class Monitorable {
        <<interface>>
        +hasAnomaly() boolean
        +getAnomalyReason() String
    }
    class UsageRecord {
        -LocalDate date
        -double litres
        -double nightLitres
    }
    class Unit {
        <<abstract>>
        -String id
        -String ownerName
        -int occupants
        -List~UsageRecord~ records
        +getType()* String
        +getBaseRatePerKL()* double
        +getMonthlyQuotaLitres()* double
        #checksNightFlow() boolean
        +addRecord(UsageRecord) void
        +calculateBill(YearMonth) double
        +getAnomalyReason() String
    }
    class Flat
    class Villa
    class CommonArea {
        #checksNightFlow() boolean
    }
    class WaterAuditManager {
        -Map~String, Unit~ units
        +addUnit(Unit) void
        +removeUnit(String) void
        +logUsage(String, LocalDate, double, double) void
        +buildReport(YearMonth) String
    }
    class LeakMonitor {
        -volatile boolean running
        +run() void
        +stop() void
    }
    class Report~T~ {
        +render() String
    }
    class FileStore {
        <<utility>>
        +save(Collection~Unit~, Path) void
        +load(Path) List~Unit~
    }
    class WaterAuditServer {
        +start() void
    }

    Billable <|.. Unit
    Monitorable <|.. Unit
    Unit <|-- Flat
    Unit <|-- Villa
    Unit <|-- CommonArea
    Unit "1" *-- "*" UsageRecord
    WaterAuditManager "1" o-- "*" Unit
    WaterAuditManager ..> FileStore : uses
    WaterAuditManager ..> Report : uses
    LeakMonitor ..> WaterAuditManager : polls
    WaterAuditServer ..> WaterAuditManager : exposes REST API
```

---

## OOP Concepts Mapping

| OOP / Java Concept | Where It Lives in Java Backend |
|---|---|
| Abstraction & Inheritance | `Unit` (abstract) extended by `Flat`, `Villa`, `CommonArea` |
| Interfaces | `Billable` and `Monitorable` implemented by `Unit` |
| Polymorphism & Method Overriding | `getType()`, `getBaseRatePerKL()`, `getMonthlyQuotaLitres()`, and `checksNightFlow()` overridden per subclass |
| Encapsulation & `final` Setters | Private fields in `Unit`, `final setOwnerName` & `final setOccupants`, immutable `UsageRecord`, defensive copy in `getRecords()` |
| Custom Checked Exceptions | `DuplicateUnitException` (HTTP 409), `UnitNotFoundException` (HTTP 404), `InvalidReadingException` (HTTP 400) |
| Collections & Streams | `LinkedHashMap<String, Unit>`, `ArrayList<UsageRecord>`, `stream().filter().sorted().limit().collect()` |
| Multithreading | `LeakMonitor` daemon `Runnable` (`volatile boolean running`) + `synchronized` methods in `Unit` and `WaterAuditManager` |
| Generics & Functional Interfaces | `Report<T>` using `Function<T, String>`; `LeakMonitor` using `Consumer<List<Unit>>` |
| File I/O & Utility Pattern | `FileStore` (`final` class, `private` constructor, `BufferedWriter`/`BufferedReader` with try-with-resources and multi-catch) |

---

## How to Run (Windows PowerShell)

### 1. Compile & Start the Java Backend (Terminal 1)
```powershell
cd WaterAudit\backend
mkdir out -Force
javac -encoding UTF-8 -d out (Get-ChildItem -Recurse -Filter *.java src).FullName
java -cp out com.wateraudit.Main
```
The Java backend starts at `http://localhost:8080`.

### 2. Start the React + Tailwind Frontend (Terminal 2)
```powershell
cd WaterAudit\frontend
npm install
npm run dev
```
Open **`http://localhost:5173`** in your browser.

*(Optional: After running `npm run build` inside `WaterAudit/frontend`, the Java server also serves the built app directly at `http://localhost:8080`.)*

### 3. Run Headless OOP Smoke Tests
```powershell
cd WaterAudit\backend
java -cp out com.wateraudit.SmokeTest
```

---

## Quick Demo Script
1. Click **Load Demo Data** in the header — 8 units and 45 days of readings appear in the Dashboard chart and summary cards.
2. Open **Units** — point out `B-101` (`OVER QUOTA`, Tier 2/3 billing), `A-102` & `B-202` (`LEAK ALERT`), and try adding a duplicate ID like `a-101` to trigger `DuplicateUnitException` (HTTP 409).
3. Open **Log Usage** — test invalid input (e.g., future date or night > total) to trigger `InvalidReadingException` (HTTP 400), then log `5000` L on `A-201` today.
4. Open **Alerts & Report** — watch `A-201` appear under Leak & Spike Alerts, click **Generate Monthly Report** (`Report<Unit>`), and test **Save CSV** / **Load CSV**.
