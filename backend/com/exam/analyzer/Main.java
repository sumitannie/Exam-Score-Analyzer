package com.exam.analyzer;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.Executors;

/**
 * Application entry point.
 *
 * Uses Java's built-in com.sun.net.httpserver.HttpServer so every step of
 * HTTP request routing is explicit without framework magic.
 */
public final class Main {

    private static final int DEFAULT_PORT = 8080;

    private Main() {
    }

    public static void main(String[] args) throws IOException {
        int port = resolvePort();
        verifyRequiredFiles();

        // Bind to 0.0.0.0 so cloud platforms (e.g., Koyeb) and localhost can reach the server.
        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        server.createContext("/", new PageHandler());
        server.createContext("/styles.css", new StaticFileHandler());
        server.createContext("/analyze", new AnalyzeHandler());

        // Small bounded thread pool to handle concurrent browser requests cleanly.
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();

        System.out.println("Exam & Test Score Analyzer listening on http://0.0.0.0:" + port
                + " (local: http://localhost:" + port + ")");
        System.out.println("Press Ctrl+C to stop the server.");
    }

    private static int resolvePort() {
        String envPort = System.getenv("PORT");
        if (envPort == null || envPort.trim().isEmpty()) {
            return DEFAULT_PORT;
        }
        try {
            int parsed = Integer.parseInt(envPort.trim());
            return (parsed > 0 && parsed <= 65535) ? parsed : DEFAULT_PORT;
        } catch (NumberFormatException e) {
            return DEFAULT_PORT;
        }
    }

    private static void verifyRequiredFiles() {
        Path exePath = CppRunner.resolveExecutablePath();
        Path htmlPath = Paths.get("frontend", "index.html");

        if (!Files.exists(htmlPath)) {
            System.err.println("Warning: " + htmlPath.toAbsolutePath() + " was not found.");
            System.err.println("Make sure you run the server from the project root directory.");
        }
        if (!Files.exists(exePath)) {
            System.err.println("Warning: " + exePath.toAbsolutePath() + " was not found.");
            System.err.println("Compile the C++ engine first (see README.md).");
        }
    }
}
