package com.exam.analyzer;

import com.exam.analyzer.ScoreModels.FormRow;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Handles GET requests for the main HTML page (/, /index.html, and /?sample=1).
 */
public final class PageHandler implements HttpHandler {

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendText(exchange, 405, "Method Not Allowed");
            return;
        }

        String path = exchange.getRequestURI().getPath();
        if (!"/".equals(path) && !"/index.html".equals(path)) {
            sendText(exchange, 404, "Not Found");
            return;
        }

        String query = exchange.getRequestURI().getQuery();
        boolean loadSample = "sample=1".equals(query);

        String cutoffValue = loadSample ? "40" : "";
        List<FormRow> rows = loadSample ? buildSampleRows() : buildDefaultRows();

        String html = HtmlRenderer.renderPage(cutoffValue, rows, null, null);
        HtmlRenderer.sendHtml(exchange, 200, html);
    }

    private static List<FormRow> buildDefaultRows() {
        List<FormRow> rows = new ArrayList<>();
        rows.add(new FormRow("", "", "100"));
        return rows;
    }

    private static List<FormRow> buildSampleRows() {
        List<FormRow> rows = new ArrayList<>();
        rows.add(new FormRow("Mathematics", "92", "100"));
        rows.add(new FormRow("Physics Lab", "45", "50"));
        rows.add(new FormRow("Computer Science", "90", "100"));
        rows.add(new FormRow("Chemistry", "36", "100"));
        rows.add(new FormRow("English Essay", "38", "50"));
        return rows;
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
