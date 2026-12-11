package com.exam.analyzer;

import com.exam.analyzer.ScoreModels.AnalysisReport;
import com.exam.analyzer.ScoreModels.AnalysisSummary;
import com.exam.analyzer.ScoreModels.ScoreInput;
import com.exam.analyzer.ScoreModels.ScoreRow;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Bridges the Java HTTP backend and the compiled C++ computation engine.
 *
 * Why ProcessBuilder is used:
 *   It starts the native C++ executable as a child process, streams score data
 *   into its standard input (stdin), and parses the computed results from its
 *   standard output (stdout) without needing JNI or temporary files.
 */
public final class CppRunner {

    private static final int PROCESS_TIMEOUT_SECONDS = 5;

    private CppRunner() {
    }

    // Detect OS so Windows uses score_analyzer.exe and Linux/Docker uses score_analyzer.
    public static Path resolveExecutablePath() {
        String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String binaryName = osName.contains("win") ? "score_analyzer.exe" : "score_analyzer";
        return Paths.get("engine", binaryName);
    }

    public static AnalysisReport run(List<ScoreInput> inputs, Double cutoffPercentage) throws IOException {
        Path exePath = resolveExecutablePath();
        if (!Files.exists(exePath)) {
            throw new IOException("Compiled C++ executable not found at: " + exePath.toAbsolutePath());
        }

        ProcessBuilder builder = new ProcessBuilder(exePath.toAbsolutePath().normalize().toString());
        Process process = builder.start();

        // 1. Write formatted input to C++ stdin, then close the stream so C++ sees EOF.
        try (BufferedWriter writer = new BufferedWriter(
                new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8))) {

            if (cutoffPercentage != null) {
                writer.write(String.format(Locale.US, "1 %.6f%n", cutoffPercentage));
            } else {
                writer.write("0 0.0\n");
            }

            writer.write(inputs.size() + "\n");
            for (ScoreInput item : inputs) {
                String safeSubject = item.subject.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ').trim();
                writer.write(String.format(Locale.US, "%s\t%.6f\t%.6f%n",
                        safeSubject, item.obtained, item.maxMarks));
            }
            writer.flush();
        }

        // 2. Read stdout and stderr from the C++ process.
        List<String> stdoutLines = new ArrayList<>();
        try (BufferedReader stdout = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = stdout.readLine()) != null) {
                if (!line.isEmpty()) {
                    stdoutLines.add(line);
                }
            }
        }

        StringBuilder stderrText = new StringBuilder();
        try (BufferedReader stderr = new BufferedReader(
                new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = stderr.readLine()) != null) {
                stderrText.append(line).append('\n');
            }
        }

        boolean finished;
        try {
            finished = process.waitFor(PROCESS_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException("Interrupted while waiting for C++ analyzer.", e);
        }

        if (!finished) {
            process.destroyForcibly();
            throw new IOException("C++ analyzer timed out after " + PROCESS_TIMEOUT_SECONDS + " seconds.");
        }

        if (process.exitValue() != 0) {
            String detail = stderrText.toString().trim();
            throw new IOException("C++ analyzer failed (exit code " + process.exitValue() + "): "
                    + (detail.isEmpty() ? "Unknown error" : detail));
        }

        return parseOutput(stdoutLines);
    }

    private static AnalysisReport parseOutput(List<String> lines) throws IOException {
        AnalysisSummary summary = null;
        List<ScoreRow> rows = new ArrayList<>();

        for (String line : lines) {
            String[] parts = line.split("\t", -1);
            if (parts.length == 0) {
                continue;
            }
            if ("SUMMARY".equals(parts[0]) && parts.length == 11) {
                summary = new AnalysisSummary(
                        Integer.parseInt(parts[1]),
                        Double.parseDouble(parts[2]),
                        Double.parseDouble(parts[3]),
                        parts[4],
                        Double.parseDouble(parts[5]),
                        parts[6],
                        "1".equals(parts[7]),
                        Double.parseDouble(parts[8]),
                        Integer.parseInt(parts[9]),
                        Integer.parseInt(parts[10])
                );
            } else if ("ROW".equals(parts[0]) && parts.length == 8) {
                rows.add(new ScoreRow(
                        Integer.parseInt(parts[1]),
                        parts[2],
                        Double.parseDouble(parts[3]),
                        Double.parseDouble(parts[4]),
                        Double.parseDouble(parts[5]),
                        Double.parseDouble(parts[6]),
                        parts[7]
                ));
            } else {
                throw new IOException("Unexpected output line from C++ analyzer: " + line);
            }
        }

        if (summary == null) {
            throw new IOException("C++ analyzer did not return a SUMMARY line.");
        }

        return new AnalysisReport(summary, rows);
    }
}
