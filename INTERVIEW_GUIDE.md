# Exam & Test Score Analyzer — Simple Interview Guide

A short, beginner-friendly guide to explain this project clearly in interviews.

---

## 1. What It Does & Project Structure

**In one line:**  
A user types test scores into a plain web page, a **Java** server checks the input and passes it to a **C++** program to calculate ranks and stats, and Java sends back the finished HTML page.

### Folders & Files

- **`frontend/`** (What the user sees)
  - `index.html`: The web page template with the score form, buttons, and placeholders where Java inserts results. Uses **no JavaScript**.
  - `styles.css`: Makes the page, buttons, cards, and table look clean using simple CSS Grid and Flexbox.
- **`backend/com/exam/analyzer/`** (Java web server)
  - `Main.java`: Starts Java's built-in web server (`HttpServer`) on port `8080` (or the `PORT` environment variable).
  - `PageHandler.java`: Shows the home page (`/`), or fills in 5 sample scores if the URL has `?sample=1`.
  - `StaticFileHandler.java`: Sends `styles.css` to the browser (and blocks requests for any other files).
  - `AnalyzeHandler.java`: Handles form clicks (`Add Row`, `Remove`, `Analyze Scores`), checks for invalid numbers, and calls C++.
  - `CppRunner.java`: Runs the compiled C++ program, sends it the scores, and reads back the answers.
  - `HtmlRenderer.java`: Inserts rows, errors, and results into `index.html` safely.
  - `ScoreModels.java`: Simple classes that hold input rows and final report data.
- **`engine/`** (Math & sorting)
  - `score_analyzer.cpp`: C++ code that turns marks into percentages, sorts them, and calculates rank, percentile, average, high/low, and Pass/Fail.
- **Deployment files (root folder)**
  - `Dockerfile`: Packages JDK + `g++` on Linux for Docker/Koyeb.
  - `packages.txt` & `app.py`: Lets the app run on Hugging Face Gradio Spaces by compiling C++/Java and forwarding web requests to Java.
  - `README.md`: Setup guide + Hugging Face metadata header.

---

## 2. Step-by-Step Request Flow

1. **Open the app (`GET /`):**  
   The browser asks for `/`. `PageHandler` loads `index.html` with 1 blank row, and the browser fetches `/styles.css`.
2. **Add or remove rows (`POST /analyze`):**  
   Clicking **+ Add Score Row** or **Remove** submits the form to Java without JavaScript. Java updates the row list and sends back the refreshed HTML page with your typed values kept.
3. **Click "Analyze Scores" (`POST /analyze`):**
   - **Java checks input:** `AnalyzeHandler` checks that names aren't empty, `maxMarks > 0`, `0 <= obtained <= maxMarks`, and optional cutoff is `0–100`. Bad input shows an error banner (`HTTP 400`).
   - **Java runs C++:** `CppRunner` starts `score_analyzer` (`score_analyzer.exe` on Windows), sends the cutoff and tab-separated rows into C++'s standard input (`stdin`), and closes the stream so C++ knows input is done.
   - **C++ calculates:** `score_analyzer.cpp` converts scores to percentages, sorts high-to-low, finds rank, percentile, average, highest, lowest, and `PASS`/`FAIL`/`N/A`, then prints the results to standard output (`stdout`).
   - **Java builds HTML:** `HtmlRenderer` reads C++'s output, puts the summary cards and table into `index.html`, and sends the finished page back to the browser.

---

## 3. Why It's Built This Way

- **Three simple layers:** HTML/CSS handles display, Java handles web requests and validation, and C++ handles fast sorting and math.
- **No heavy frameworks & no JavaScript:** Using Java's built-in `HttpServer` and plain HTML forms makes every step easy to trace without hidden framework magic.
- **Subprocess instead of JNI:** Calling C++ via `ProcessBuilder` (`stdin`/`stdout`) avoids complex native library wiring and keeps Java safe even if C++ crashes.
- **Percentage normalization:** Dividing `obtained / maxMarks * 100` lets a `45/50` test (`90%`) fairly beat an `80/100` test (`80%`).
- **Works anywhere:**
  - `CppRunner` checks the OS name (`score_analyzer.exe` on Windows, `score_analyzer` on Linux).
  - `Main.java` binds to `0.0.0.0` and reads `PORT` so cloud hosts can reach it.
  - `app.py` picks unused local ports dynamically so Gradio never clashes with port `7860` or `8080`.

---

## 4. Interview Q&A (Easy to Deep)

**1. Can you summarize this project in 30 seconds?**  
> "It's a simple web app where users enter exam scores in a plain HTML form with zero JavaScript. Java's built-in HTTP server validates the scores, runs a compiled C++ program to sort them and compute rank, percentile, average, and pass/fail status, and sends back a clean HTML results table."

**2. Why use zero JavaScript?**  
> "To keep the frontend simple and transparent. Standard HTML forms (`GET` and `POST`) handle everything—loading sample data, adding/removing rows, and submitting scores—so the entire flow is easy to follow."

**3. How do "+ Add Score Row" and "Remove" work without JavaScript?**  
> "They are normal submit buttons in the HTML form with different `action` values (`add` or `remove:0`) and `formnovalidate` so empty fields don't block them. Java reads which button was clicked, updates the row list, and re-renders the page."

**4. Why compare percentages instead of raw marks?**  
> "Exams can have different total marks, like `45/50` vs. `80/100`. Converting everything to a percentage (`90%` vs. `80%`) makes sorting, ranking, and averages fair."

**5. How does Java talk to C++?**  
> "Java uses `ProcessBuilder` to start the C++ executable, writes tab-separated text into its standard input (`stdin`), and reads the `SUMMARY` and `ROW` lines back from its standard output (`stdout`)."

**6. Why `ProcessBuilder` instead of JNI (Java Native Interface)?**  
> "`ProcessBuilder` is much simpler and safer. There's no platform-specific glue code, and because C++ runs in its own separate process, a C++ crash can't take down the Java server."

**7. What happens if Java doesn't close `stdin`, or if C++ gets stuck?**  
> "C++ reads until End-of-File (`EOF`), so Java must close `stdin` right after writing—otherwise C++ would wait forever. Java also sets a 5-second timeout and kills the C++ process if it takes too long."

**8. How do you handle tied scores for Rank and Percentile?**  
> "Tied scores share the same competition rank—for example, `1, 2, 2, 4`—using a tiny `1e-9` tolerance for decimals. Percentile is `(scores <= current score) / total * 100`, so ties get the same percentile and a single score (`N=1`) gives `100%`."

**9. Why send form data instead of JSON from the browser?**  
> "Java has `URLDecoder` built in to read standard HTML form data (`application/x-www-form-urlencoded`), so we didn't need external JSON libraries like Jackson or Gson."

**10. How do you protect against bad input or security issues?**  
> "Java checks every field (`maxMarks > 0`, `0 <= obtained <= maxMarks`, request body under 1 MB). `HtmlRenderer` escapes `<`, `>`, `&`, `"`, and `'` to block **XSS** (script injection), and `StaticFileHandler` only allows `/styles.css` so nobody can read other files on disk."

**11. What happens when you press `Enter` inside a form box?**  
> "Browsers submit the *first* submit button in a form when you press `Enter`. I put a hidden `Analyze` button at the top of the form so `Enter` always analyzes scores instead of clicking `Remove` on row 1."

**12. How do you handle multiple users at the same time?**  
> "Java uses a 4-thread pool (`Executors.newFixedThreadPool(4)`), and the handlers don't store user data in shared class variables. Each request spawns its own C++ process, so users don't interfere with each other."

---

## 5. Honest Limitations & What I'd Improve Next

- **New C++ process per click:** Starting a fresh C++ process on every submission is simple and isolated, but slower under heavy traffic than keeping one worker running.
- **No saved history:** Scores disappear on refresh; adding a small database (like SQLite) or CSV export would let users save reports.
- **Full-page reloads for row edits:** Adding/removing a row reloads the whole page; a few lines of optional JavaScript could make row buttons instant.
- **One global cutoff:** Cutoff applies as one percentage for all subjects rather than per-subject cutoffs.
- **No automated tests yet:** Testing was done manually with `curl`/PowerShell; adding JUnit (Java) and C++ unit tests would make future changes safer.
