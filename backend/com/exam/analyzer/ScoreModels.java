package com.exam.analyzer;

import java.util.List;

/**
 * Plain data models representing input scores sent to C++ and analyzed results returned to the UI.
 */
public final class ScoreModels {

    private ScoreModels() {
    }

    public static final class FormRow {
        public final String subject;
        public final String obtained;
        public final String maxMarks;

        public FormRow(String subject, String obtained, String maxMarks) {
            this.subject = subject;
            this.obtained = obtained;
            this.maxMarks = maxMarks;
        }
    }

    public static final class ScoreInput {
        public final String subject;
        public final double obtained;
        public final double maxMarks;

        public ScoreInput(String subject, double obtained, double maxMarks) {
            this.subject = subject;
            this.obtained = obtained;
            this.maxMarks = maxMarks;
        }
    }

    public static final class ScoreRow {
        public final int rank;
        public final String subject;
        public final double obtained;
        public final double maxMarks;
        public final double percentage;
        public final double percentile;
        public final String status;

        public ScoreRow(int rank, String subject, double obtained, double maxMarks,
                        double percentage, double percentile, String status) {
            this.rank = rank;
            this.subject = subject;
            this.obtained = obtained;
            this.maxMarks = maxMarks;
            this.percentage = percentage;
            this.percentile = percentile;
            this.status = status;
        }
    }

    public static final class AnalysisSummary {
        public final int count;
        public final double averagePercentage;
        public final double highestPercentage;
        public final String highestSubject;
        public final double lowestPercentage;
        public final String lowestSubject;
        public final boolean hasCutoff;
        public final double cutoffPercentage;
        public final int passedCount;
        public final int failedCount;

        public AnalysisSummary(int count, double averagePercentage, double highestPercentage,
                               String highestSubject, double lowestPercentage, String lowestSubject,
                               boolean hasCutoff, double cutoffPercentage, int passedCount, int failedCount) {
            this.count = count;
            this.averagePercentage = averagePercentage;
            this.highestPercentage = highestPercentage;
            this.highestSubject = highestSubject;
            this.lowestPercentage = lowestPercentage;
            this.lowestSubject = lowestSubject;
            this.hasCutoff = hasCutoff;
            this.cutoffPercentage = cutoffPercentage;
            this.passedCount = passedCount;
            this.failedCount = failedCount;
        }
    }

    public static final class AnalysisReport {
        public final AnalysisSummary summary;
        public final List<ScoreRow> rows;

        public AnalysisReport(AnalysisSummary summary, List<ScoreRow> rows) {
            this.summary = summary;
            this.rows = rows;
        }
    }
}
