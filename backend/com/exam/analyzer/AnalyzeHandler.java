package com.exam.analyzer;

import com.exam.analyzer.ScoreModels.AnalysisReport;
import com.exam.analyzer.ScoreModels.FormRow;
import com.exam.analyzer.ScoreModels.ScoreInput;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Handles POST /analyze form submissions from the browser.
 *
 * Data flow inside this handler:
 *   1. Read application/x-www-form-urlencoded body sent by the HTML form.
 *   2. Check which submit button was clicked ("add", "remove:<index>", or "analyze").
 *   3. On "analyze", validate all rows, invoke CppRunner, and render the updated HTML page.
 */
public final class AnalyzeHandler implements HttpHandler {

    private static final int MAX_BODY_BYTES = 1024 * 1024; // 1 MB safety limit

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendText(exchange, 405, "Only POST requests are supported on /analyze.");
            return;
        }

        List<FormRow> formRows = new ArrayList<>();
        String cutoffValue = "";

        try {
            String body = readRequestBody(exchange.getRequestBody());
            Map<String, List<String>> params = parseFormUrlEncoded(body);

            cutoffValue = firstParam(params, "cutoff").trim();
            formRows = extractFormRows(params);
            String action = firstParam(params, "action");

            if ("add".equals(action)) {
                formRows.add(new FormRow("", "", "100"));
                HtmlRenderer.sendHtml(exchange, 200,
                        HtmlRenderer.renderPage(cutoffValue, formRows, null, null));
                return;
            }

            if (action.startsWith("remove:")) {
                String error = removeRowByAction(formRows, action.substring("remove:".length()));
                HtmlRenderer.sendHtml(exchange, 200,
                        HtmlRenderer.renderPage(cutoffValue, formRows, error, null));
                return;
            }

            Double cutoff = parseOptionalCutoff(cutoffValue);
            List<ScoreInput> inputs = validateFormRows(formRows);

            AnalysisReport report = CppRunner.run(inputs, cutoff);
            HtmlRenderer.sendHtml(exchange, 200,
                    HtmlRenderer.renderPage(cutoffValue, formRows, null, report));
        } catch (IllegalArgumentException e) {
            if (formRows.isEmpty()) {
                formRows.add(new FormRow("", "", "100"));
            }
            HtmlRenderer.sendHtml(exchange, 400,
                    HtmlRenderer.renderPage(cutoffValue, formRows, e.getMessage(), null));
        } catch (Exception e) {
            if (formRows.isEmpty()) {
                formRows.add(new FormRow("", "", "100"));
            }
            HtmlRenderer.sendHtml(exchange, 500,
                    HtmlRenderer.renderPage(cutoffValue, formRows, "Server error: " + e.getMessage(), null));
        }
    }

    private static String readRequestBody(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int totalRead = 0;
        int bytesRead;
        while ((bytesRead = in.read(chunk)) != -1) {
            totalRead += bytesRead;
            if (totalRead > MAX_BODY_BYTES) {
                throw new IllegalArgumentException("Request payload is too large.");
            }
            buffer.write(chunk, 0, bytesRead);
        }
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }

    private static Map<String, List<String>> parseFormUrlEncoded(String body) {
        Map<String, List<String>> params = new HashMap<>();
        if (body == null || body.isEmpty()) {
            return params;
        }
        String[] pairs = body.split("&");
        for (String pair : pairs) {
            if (pair.isEmpty()) {
                continue;
            }
            int eqIndex = pair.indexOf('=');
            String rawKey = (eqIndex >= 0) ? pair.substring(0, eqIndex) : pair;
            String rawValue = (eqIndex >= 0) ? pair.substring(eqIndex + 1) : "";

            String key = URLDecoder.decode(rawKey, StandardCharsets.UTF_8);
            String value = URLDecoder.decode(rawValue, StandardCharsets.UTF_8);

            params.computeIfAbsent(key, k -> new ArrayList<>()).add(value);
        }
        return params;
    }

    private static String firstParam(Map<String, List<String>> params, String key) {
        List<String> values = params.get(key);
        if (values == null || values.isEmpty()) {
            return "";
        }
        return values.get(0);
    }

    private static List<FormRow> extractFormRows(Map<String, List<String>> params) {
        List<String> subjects = params.get("subject");
        List<String> obtainedList = params.get("obtained");
        List<String> maxList = params.get("maxMarks");

        if (subjects == null || obtainedList == null || maxList == null || subjects.isEmpty()) {
            List<FormRow> fallback = new ArrayList<>();
            fallback.add(new FormRow("", "", "100"));
            return fallback;
        }
        if (subjects.size() != obtainedList.size() || subjects.size() != maxList.size()) {
            throw new IllegalArgumentException("Mismatched score row fields in request.");
        }

        List<FormRow> rows = new ArrayList<>(subjects.size());
        for (int i = 0; i < subjects.size(); i++) {
            rows.add(new FormRow(
                    subjects.get(i).trim(),
                    obtainedList.get(i).trim(),
                    maxList.get(i).trim()
            ));
        }
        return rows;
    }

    private static String removeRowByAction(List<FormRow> formRows, String indexText) {
        if (formRows.size() <= 1) {
            return "At least one score row is required.";
        }
        try {
            int index = Integer.parseInt(indexText);
            if (index >= 0 && index < formRows.size()) {
                formRows.remove(index);
            }
        } catch (NumberFormatException ignored) {
            // Ignore malformed index and keep existing rows intact.
        }
        return null;
    }

    private static Double parseOptionalCutoff(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        double cutoff = parseFiniteDouble(raw, "Cutoff percentage");
        if (cutoff < 0.0 || cutoff > 100.0) {
            throw new IllegalArgumentException("Cutoff percentage must be between 0 and 100.");
        }
        return cutoff;
    }

    private static List<ScoreInput> validateFormRows(List<FormRow> formRows) {
        if (formRows.isEmpty()) {
            throw new IllegalArgumentException("Please enter at least one test score.");
        }

        List<ScoreInput> inputs = new ArrayList<>(formRows.size());
        for (int i = 0; i < formRows.size(); i++) {
            int rowNum = i + 1;
            FormRow row = formRows.get(i);

            if (row.subject.isEmpty()) {
                throw new IllegalArgumentException("Row " + rowNum + ": Exam/Subject name cannot be empty.");
            }
            if (row.subject.length() > 100) {
                throw new IllegalArgumentException("Row " + rowNum + ": Exam/Subject name must be 100 characters or fewer.");
            }

            double obtained = parseFiniteDouble(row.obtained, "Row " + rowNum + " Marks Obtained");
            double maxMarks = parseFiniteDouble(row.maxMarks, "Row " + rowNum + " Max Marks");

            if (maxMarks <= 0.0) {
                throw new IllegalArgumentException("Row " + rowNum + ": Max Marks must be greater than 0.");
            }
            if (obtained < 0.0) {
                throw new IllegalArgumentException("Row " + rowNum + ": Marks Obtained cannot be negative.");
            }
            if (obtained > maxMarks) {
                throw new IllegalArgumentException("Row " + rowNum + ": Marks Obtained (" + obtained
                        + ") cannot exceed Max Marks (" + maxMarks + ").");
            }

            inputs.add(new ScoreInput(row.subject, obtained, maxMarks));
        }

        return inputs;
    }

    private static double parseFiniteDouble(String value, String fieldLabel) {
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException(fieldLabel + " is required.");
        }
        try {
            double parsed = Double.parseDouble(value);
            if (!Double.isFinite(parsed)) {
                throw new IllegalArgumentException(fieldLabel + " must be a valid finite number.");
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(fieldLabel + " must be a valid number.");
        }
    }

    private static void sendText(HttpExchange exchange, int statusCode, String message) throws IOException {
        byte[] bytes = message.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
