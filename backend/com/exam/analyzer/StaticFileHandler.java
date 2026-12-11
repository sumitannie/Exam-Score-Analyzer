package com.exam.analyzer;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Serves static CSS assets using an explicit allow-list so arbitrary
 * filesystem paths cannot be requested (prevents path traversal).
 */
public final class StaticFileHandler implements HttpHandler {

    private static final class Asset {
        final Path path;
        final String contentType;

        Asset(Path path, String contentType) {
            this.path = path;
            this.contentType = contentType;
        }
    }

    private static final Map<String, Asset> ROUTES;

    static {
        Map<String, Asset> map = new HashMap<>();
        map.put("/styles.css", new Asset(Paths.get("frontend", "styles.css"), "text/css; charset=utf-8"));
        ROUTES = Collections.unmodifiableMap(map);
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendText(exchange, 405, "Method Not Allowed");
            return;
        }

        String requestPath = exchange.getRequestURI().getPath();
        Asset asset = ROUTES.get(requestPath);
        if (asset == null || !Files.exists(asset.path)) {
            sendText(exchange, 404, "Not Found");
            return;
        }

        byte[] content = Files.readAllBytes(asset.path);
        exchange.getResponseHeaders().set("Content-Type", asset.contentType);
        exchange.sendResponseHeaders(200, content.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(content);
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
