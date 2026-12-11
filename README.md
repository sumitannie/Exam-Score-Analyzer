---
title: Exam Score Analyzer
emoji: 📊
colorFrom: blue
colorTo: indigo
sdk: gradio
app_file: app.py
---

# Exam & Test Score Analyzer

A minimal, transparent web application.**HTML/CSS** frontend submits standard `GET` and `POST` requests to a **Java** `HttpServer` backend, which delegates sorting and statistical calculations to a compiled **C++** executable via `ProcessBuilder` and renders the results directly into HTML.

---

## Project Structure

```text
examScoreAnalyzer/
├── Dockerfile                  # Linux container build (JDK 17 + g++ + compiled binaries)
├── README.md
├── engine/
│   ├── score_analyzer.cpp      # Core C++ computation (sorting, rank, percentile, stats)
│   └── score_analyzer.exe      # Windows binary (Linux container builds engine/score_analyzer)
├── backend/
│   └── com/exam/analyzer/
│       ├── Main.java           # Starts Java HttpServer on 0.0.0.0:$PORT (default 8080)
│       ├── PageHandler.java    # Handles GET / and GET /?sample=1
│       ├── StaticFileHandler.java  # Serves /styles.css safely
│       ├── AnalyzeHandler.java # Handles POST /analyze (add/remove rows, validate, invoke C++)
│       ├── HtmlRenderer.java   # Fills frontend/index.html placeholders with escaped HTML
│       ├── CppRunner.java      # Spawns Windows (.exe) or Linux C++ binary via ProcessBuilder
│       └── ScoreModels.java    # Simple immutable data structures
└── frontend/
    ├── index.html              # Plain HTML template with GET links and POST form
    └── styles.css              # Plain CSS using flexbox and grid (no JS, no frameworks)
```

---

## Prerequisites (Windows)

- **Java JDK 17+** (`java` and `javac` on `PATH`)
- **C++ compiler** such as MinGW `g++` (on `PATH`)

Verify both tools in PowerShell or Command Prompt:

```powershell
java -version
javac -version
g++ --version
```

---

## How to Build & Run Locally (Windows)

Open PowerShell or Command Prompt in the project root folder (`examScoreAnalyzer`):

### 1. Compile the C++ Engine

```powershell
g++ -std=c++11 -O2 -Wall -Wextra engine/score_analyzer.cpp -o engine/score_analyzer.exe
```

*(Optional)* You can test the C++ binary standalone without Java:

```powershell
"1 40.0`n2`nMath`t90`t100`nScience`t35`t100`n" | .\engine\score_analyzer.exe
```

### 2. Compile the Java Backend

```powershell
javac -d out backend/com/exam/analyzer/*.java
```

### 3. Start the Server

```powershell
java -cp out com.exam.analyzer.Main
```

You should see:

```text
Exam & Test Score Analyzer listening on http://0.0.0.0:8080 (local: http://localhost:8080)
Press Ctrl+C to stop the server.
```

Open **http://localhost:8080** in your browser. *(To use a different port, set `PORT`, e.g. `$env:PORT=9090; java -cp out com.exam.analyzer.Main`.)*

---

## Deploy with Docker / Koyeb (Linux)

The included [Dockerfile](Dockerfile) builds a Linux image with JDK 17 and `g++`, compiles `engine/score_analyzer.cpp` to `engine/score_analyzer`, compiles the Java backend into `out/`, and runs `java -cp out com.exam.analyzer.Main`.

### Test the Docker Image Locally

```powershell
docker build -t exam-score-analyzer .
docker run --rm -p 8080:8080 exam-score-analyzer
```

Then open **http://localhost:8080**.

### Deploy to Koyeb

1. Push this repository (including `Dockerfile`) to GitHub.
2. In Koyeb, create a new **Web Service** connected to your repository and choose **Dockerfile** as the builder.
3. Keep the exposed port set to **`8080`** (or let Koyeb inject `PORT`—`Main.java` reads `PORT` automatically and binds to `0.0.0.0`).
4. Deploy! `CppRunner.java` checks `os.name` and automatically runs `engine/score_analyzer` on Linux (and `engine/score_analyzer.exe` on Windows).

---

## End-to-End Data Flow (Interview Walkthrough)

1. **Browser (Plain HTML + CSS, Zero JavaScript)**
   - Opening `http://localhost:8080/` sends `GET /` to `PageHandler`, which uses `HtmlRenderer` to render `frontend/index.html` with one blank score row. `StaticFileHandler` serves `/styles.css`.
   - Clicking **Load Sample Data** follows `<a href="/?sample=1">`, a `GET` request that pre-populates five sample subjects and a `40%` cutoff; **Reset** follows `<a href="/">`.
   - The `<form method="POST" action="/analyze">` submits standard `application/x-www-form-urlencoded` form data (`cutoff`, `subject`, `obtained`, `maxMarks`, and `action`).
   - Clicking **+ Add Score Row** (`action=add`) or **Remove** (`action=remove:<index>`) uses HTML5 `formnovalidate` so the browser posts the current rows to Java, which updates the row list and re-renders the HTML page without any client-side JavaScript.

2. **Java Backend (`AnalyzeHandler` + `CppRunner`)**
   - `AnalyzeHandler` reads the `POST /analyze` body (capped at 1 MB) and decodes fields with `java.net.URLDecoder`—no JSON library required.
   - For `action=analyze`, Java validates every row (`maxMarks > 0`, `0 <= obtained <= maxMarks`, optional `0 <= cutoff <= 100`). If validation fails, Java returns HTTP `400` with the user's entered rows preserved and an inline error banner.
   - When valid, `CppRunner` starts `engine/score_analyzer.exe` using `ProcessBuilder`.
   - Java writes a tab-separated payload to the C++ process's **stdin** (line 1: cutoff flag + value; line 2: row count `N`; next `N` lines: `subject\tobtained\tmaxMarks`), flushes, and **closes stdin** so C++ receives EOF.

3. **C++ Computation Engine (`score_analyzer.cpp`)**
   - Reads lines from `std::cin` and normalizes every score to a **percentage** (`obtained / maxMarks * 100`) so exams with different maximum marks (e.g., `/50` vs `/100`) are compared fairly.
   - **Sorting:** `std::sort` orders rows descending by percentage (tie-breaking by raw marks obtained, then subject name).
   - **Rank:** Standard competition ranking (`1, 2, 2, 4`)—equal percentages share the same rank.
   - **Percentile:** Computed as `(count of scores <= current score / total scores) * 100`.
   - **Summary & Status:** Computes average, highest, and lowest percentages, plus `PASS`/`FAIL` counts when a cutoff is provided (or `N/A` if omitted).
   - Writes `SUMMARY\t...` followed by `ROW\t...` lines to **stdout** and exits with code `0`.

4. **Server-Rendered HTML Response (`HtmlRenderer`)**
   - `CppRunner` reads stdout, checks that the C++ process finishes within 5 seconds with exit code `0`, and parses the output into `AnalysisReport`.
   - `HtmlRenderer` builds the summary cards and sorted `<table>` rows (escaping all user-supplied text via `escapeHtml` to prevent XSS) and injects them into `frontend/index.html`, returning HTTP `200 text/html` directly to the browser.
