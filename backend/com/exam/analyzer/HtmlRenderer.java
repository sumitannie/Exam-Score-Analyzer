package com.exam.analyzer;

import com.exam.analyzer.ScoreModels.AnalysisReport;
import com.exam.analyzer.ScoreModels.AnalysisSummary;
import com.exam.analyzer.ScoreModels.FormRow;
import com.exam.analyzer.ScoreModels.ScoreRow;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;

/**
 * Renders the HTML page on the server using frontend/index.html as a template.
 *
 * Why server-side HTML rendering is used:
 *   With zero JavaScript in the browser, Java builds the updated score rows,
 *   validation messages, and C++ result table directly into HTML and returns
 *   a complete page on every GET or POST request.
 */
public final class HtmlRenderer {

    private static final Path TEMPLATE_PATH = Paths.get("frontend", "index.html");

    private HtmlRenderer() {
    }

    public static String renderPage(String cutoffValue, List<FormRow> formRows,
                                    String errorMessage, AnalysisReport report) throws IOException {
        String template = new String(Files.readAllBytes(TEMPLATE_PATH), StandardCharsets.UTF_8);

        String safeCutoff = escapeHtml(cutoffValue == null ? "" : cutoffValue);
        String rowsHtml = buildFormRowsHtml(formRows);
        String errorHtml = buildErrorHtml(errorMessage);
        String resultsHtml = buildResultsHtml(report);

        return template
                .replace("{{CUTOFF_VALUE}}", safeCutoff)
                .replace("{{SCORE_ROWS}}", rowsHtml)
                .replace("{{ERROR_BLOCK}}", errorHtml)
                .replace("{{RESULTS_SECTION}}", resultsHtml);
    }

    public static void sendHtml(HttpExchange exchange, int statusCode, String html) throws IOException {
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static String buildFormRowsHtml(List<FormRow> formRows) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < formRows.size(); i++) {
            FormRow row = formRows.get(i);
            sb.append("          <div class=\"score-row\">\n");
            sb.append("            <input type=\"text\" name=\"subject\" placeholder=\"e.g., Mathematics\" maxlength=\"100\" aria-label=\"Exam or Subject\" value=\"")
                    .append(escapeHtml(row.subject))
                    .append("\" required>\n");
            sb.append("            <input type=\"number\" name=\"obtained\" placeholder=\"e.g., 85\" min=\"0\" step=\"any\" aria-label=\"Marks Obtained\" value=\"")
                    .append(escapeHtml(row.obtained))
                    .append("\" required>\n");
            sb.append("            <input type=\"number\" name=\"maxMarks\" placeholder=\"e.g., 100\" min=\"0.01\" step=\"any\" aria-label=\"Max Marks\" value=\"")
                    .append(escapeHtml(row.maxMarks))
                    .append("\" required>\n");
            sb.append("            <button type=\"submit\" name=\"action\" value=\"remove:")
                    .append(i)
                    .append("\" class=\"btn btn-remove\" formnovalidate>Remove</button>\n");
            sb.append("          </div>\n");
        }
        return sb.toString();
    }

    private static String buildErrorHtml(String errorMessage) {
        if (errorMessage == null || errorMessage.trim().isEmpty()) {
            return "";
        }
        return "<div class=\"error-box\" role=\"alert\">" + escapeHtml(errorMessage) + "</div>";
    }

    private static String buildResultsHtml(AnalysisReport report) {
        if (report == null) {
            return "";
        }

        AnalysisSummary s = report.summary;
        StringBuilder sb = new StringBuilder();
        sb.append("<section class=\"card\" aria-labelledby=\"results-heading\">\n");
        sb.append("  <h2 id=\"results-heading\">Analysis Results</h2>\n");
        sb.append("  <div class=\"summary-grid\">\n");

        appendStatCard(sb, "Total Exams", String.valueOf(s.count), null);
        appendStatCard(sb, "Average Score", formatTwoDecimals(s.averagePercentage) + "%", null);
        appendStatCard(sb, "Highest Score", formatTwoDecimals(s.highestPercentage) + "%", s.highestSubject);
        appendStatCard(sb, "Lowest Score", formatTwoDecimals(s.lowestPercentage) + "%", s.lowestSubject);

        if (s.hasCutoff) {
            appendStatCard(
                    sb,
                    "Cutoff (" + formatTwoDecimals(s.cutoffPercentage) + "%)",
                    s.passedCount + " Passed",
                    s.failedCount + " Failed"
            );
        } else {
            appendStatCard(sb, "Cutoff Status", "Not Set", "Pass/Fail skipped");
        }

        sb.append("  </div>\n");
        sb.append("  <div class=\"table-wrapper\">\n");
        sb.append("    <table>\n");
        sb.append("      <thead>\n");
        sb.append("        <tr>\n");
        sb.append("          <th>Rank</th>\n");
        sb.append("          <th>Exam / Subject</th>\n");
        sb.append("          <th>Marks</th>\n");
        sb.append("          <th>Percentage</th>\n");
        sb.append("          <th>Percentile</th>\n");
        sb.append("          <th>Status</th>\n");
        sb.append("        </tr>\n");
        sb.append("      </thead>\n");
        sb.append("      <tbody>\n");

        for (ScoreRow row : report.rows) {
            String badgeClass;
            if ("PASS".equals(row.status)) {
                badgeClass = "badge badge-pass";
            } else if ("FAIL".equals(row.status)) {
                badgeClass = "badge badge-fail";
            } else {
                badgeClass = "badge badge-na";
            }

            sb.append("        <tr>\n");
            sb.append("          <td>#").append(row.rank).append("</td>\n");
            sb.append("          <td>").append(escapeHtml(row.subject)).append("</td>\n");
            sb.append("          <td>").append(formatTwoDecimals(row.obtained))
                    .append(" / ").append(formatTwoDecimals(row.maxMarks)).append("</td>\n");
            sb.append("          <td>").append(formatTwoDecimals(row.percentage)).append("%</td>\n");
            sb.append("          <td>").append(formatTwoDecimals(row.percentile)).append("%</td>\n");
            sb.append("          <td><span class=\"").append(badgeClass).append("\">")
                    .append(escapeHtml(row.status)).append("</span></td>\n");
            sb.append("        </tr>\n");
        }

        sb.append("      </tbody>\n");
        sb.append("    </table>\n");
        sb.append("  </div>\n");
        sb.append("</section>");
        return sb.toString();
    }

    private static void appendStatCard(StringBuilder sb, String label, String value, String detail) {
        sb.append("    <div class=\"stat-card\">\n");
        sb.append("      <div class=\"stat-label\">").append(escapeHtml(label)).append("</div>\n");
        sb.append("      <div class=\"stat-value\">").append(escapeHtml(value)).append("</div>\n");
        if (detail != null && !detail.isEmpty()) {
            sb.append("      <div class=\"stat-detail\">").append(escapeHtml(detail)).append("</div>\n");
        }
        sb.append("    </div>\n");
    }

    private static String formatTwoDecimals(double value) {
        return String.format(Locale.US, "%.2f", value);
    }

    public static String escapeHtml(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '&':
                    out.append("&amp;");
                    break;
                case '<':
                    out.append("&lt;");
                    break;
                case '>':
                    out.append("&gt;");
                    break;
                case '"':
                    out.append("&quot;");
                    break;
                case '\'':
                    out.append("&#39;");
                    break;
                default:
                    out.append(c);
            }
        }
        return out.toString();
    }
}
