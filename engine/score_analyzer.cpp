#include <algorithm>
#include <cctype>
#include <cmath>
#include <iomanip>
#include <iostream>
#include <sstream>
#include <string>
#include <vector>

/**
 * Exam & Test Score Analyzer - Core Computation Engine (C++)
 *
 * Why this exists as a separate C++ binary:
 *   Demonstrates delegating CPU-bound sorting and statistical computation
 *   from a Java HTTP backend to a compiled native executable via stdin/stdout.
 *
 * Expected stdin format (tab-separated, UTF-8):
 *   Line 1: <hasCutoff (0|1)> <cutoffPercentage>
 *   Line 2: <N>
 *   Next N lines: <subject>\t<obtainedMarks>\t<maxMarks>
 *
 * Output stdout format (tab-separated):
 *   Line 1: SUMMARY\t<count>\t<avgPct>\t<highPct>\t<highSubject>\t<lowPct>\t<lowSubject>\t<hasCutoff>\t<cutoffPct>\t<passedCount>\t<failedCount>
 *   Next N lines: ROW\t<rank>\t<subject>\t<obtained>\t<maxMarks>\t<percentage>\t<percentile>\t<status>
 */

namespace {

constexpr double kEpsilon = 1e-9;

struct ScoreEntry {
    std::string subject;
    double obtained;
    double maxMarks;
    double percentage;
    int rank;
    double percentile;
    std::string status;
};

bool nearlyEqual(double a, double b) {
    return std::fabs(a - b) <= kEpsilon;
}

// Removes carriage returns or tabs from strings to keep the line/tab protocol intact.
std::string sanitizeField(const std::string& input) {
    std::string out = input;
    for (size_t i = 0; i < out.size(); ++i) {
        if (out[i] == '\t' || out[i] == '\r' || out[i] == '\n') {
            out[i] = ' ';
        }
    }
    return out;
}

bool parseScoreLine(const std::string& line, ScoreEntry& entry) {
    size_t firstTab = line.find('\t');
    if (firstTab == std::string::npos) {
        return false;
    }
    size_t secondTab = line.find('\t', firstTab + 1);
    if (secondTab == std::string::npos) {
        return false;
    }

    entry.subject = sanitizeField(line.substr(0, firstTab));
    std::string obtainedStr = line.substr(firstTab + 1, secondTab - firstTab - 1);
    std::string maxStr = line.substr(secondTab + 1);

    if (entry.subject.empty()) {
        return false;
    }

    try {
        size_t pos1 = 0;
        size_t pos2 = 0;
        entry.obtained = std::stod(obtainedStr, &pos1);
        entry.maxMarks = std::stod(maxStr, &pos2);
        if (pos1 != obtainedStr.size() || pos2 != maxStr.size()) {
            return false;
        }
    } catch (...) {
        return false;
    }

    if (!std::isfinite(entry.obtained) || !std::isfinite(entry.maxMarks)) {
        return false;
    }
    if (entry.maxMarks <= 0.0 || entry.obtained < 0.0 || entry.obtained > entry.maxMarks) {
        return false;
    }

    entry.percentage = (entry.obtained / entry.maxMarks) * 100.0;
    entry.rank = 0;
    entry.percentile = 0.0;
    entry.status = "N/A";
    return true;
}

}  // namespace

int main() {
    std::ios::sync_with_stdio(false);
    std::cin.tie(nullptr);

    std::string headerLine;
    if (!std::getline(std::cin, headerLine)) {
        std::cerr << "Error: Missing cutoff header line.\n";
        return 1;
    }

    int hasCutoffInt = 0;
    double cutoffPercentage = 0.0;
    {
        std::istringstream headerStream(headerLine);
        if (!(headerStream >> hasCutoffInt >> cutoffPercentage)) {
            std::cerr << "Error: Invalid cutoff header format.\n";
            return 1;
        }
    }

    bool hasCutoff = (hasCutoffInt != 0);
    if (hasCutoff && (!std::isfinite(cutoffPercentage) || cutoffPercentage < 0.0 || cutoffPercentage > 100.0)) {
        std::cerr << "Error: Cutoff percentage must be between 0 and 100.\n";
        return 1;
    }

    std::string countLine;
    if (!std::getline(std::cin, countLine)) {
        std::cerr << "Error: Missing score count.\n";
        return 1;
    }

    int count = 0;
    try {
        size_t pos = 0;
        count = std::stoi(countLine, &pos);
        // Allow trailing whitespace like '\r' on Windows pipes
        while (pos < countLine.size() && std::isspace(static_cast<unsigned char>(countLine[pos]))) {
            ++pos;
        }
        if (pos != countLine.size()) {
            std::cerr << "Error: Invalid score count.\n";
            return 1;
        }
    } catch (...) {
        std::cerr << "Error: Could not parse score count.\n";
        return 1;
    }

    if (count <= 0) {
        std::cerr << "Error: At least one score entry is required.\n";
        return 1;
    }

    std::vector<ScoreEntry> scores;
    scores.reserve(static_cast<size_t>(count));

    for (int i = 0; i < count; ++i) {
        std::string line;
        if (!std::getline(std::cin, line)) {
            std::cerr << "Error: Unexpected end of input while reading score row " << (i + 1) << ".\n";
            return 1;
        }
        if (!line.empty() && line.back() == '\r') {
            line.pop_back();
        }
        ScoreEntry entry;
        if (!parseScoreLine(line, entry)) {
            std::cerr << "Error: Invalid score data on row " << (i + 1) << ".\n";
            return 1;
        }
        scores.push_back(entry);
    }

    // Sort descending by percentage so scores with different maxMarks are compared fairly.
    // Tie-breakers: higher raw marks, then alphabetical subject name for deterministic output.
    std::sort(scores.begin(), scores.end(), [](const ScoreEntry& a, const ScoreEntry& b) {
        if (!nearlyEqual(a.percentage, b.percentage)) {
            return a.percentage > b.percentage;
        }
        if (!nearlyEqual(a.obtained, b.obtained)) {
            return a.obtained > b.obtained;
        }
        return a.subject < b.subject;
    });

    const size_t n = scores.size();
    double sumPercentages = 0.0;
    int passedCount = 0;
    int failedCount = 0;

    // Pass 1: Standard competition ranking ("1-2-2-4" ranking) and pass/fail status.
    for (size_t i = 0; i < n; ++i) {
        if (i == 0 || !nearlyEqual(scores[i].percentage, scores[i - 1].percentage)) {
            scores[i].rank = static_cast<int>(i + 1);
        } else {
            scores[i].rank = scores[i - 1].rank;
        }

        sumPercentages += scores[i].percentage;

        if (hasCutoff) {
            if (scores[i].percentage + kEpsilon >= cutoffPercentage) {
                scores[i].status = "PASS";
                ++passedCount;
            } else {
                scores[i].status = "FAIL";
                ++failedCount;
            }
        } else {
            scores[i].status = "N/A";
        }
    }

    // Pass 2: Percentile = (number of scores <= current score / total scores) * 100.
    // Because scores are sorted descending, the last item in a tied group tells us
    // how many scores are at or below this percentage.
    size_t i = 0;
    while (i < n) {
        size_t groupEnd = i;
        while (groupEnd + 1 < n && nearlyEqual(scores[groupEnd + 1].percentage, scores[i].percentage)) {
            ++groupEnd;
        }
        // Items from index i..n-1 are <= scores[i].percentage.
        size_t countAtOrBelow = n - i;
        double percentile = (static_cast<double>(countAtOrBelow) / static_cast<double>(n)) * 100.0;
        for (size_t j = i; j <= groupEnd; ++j) {
            scores[j].percentile = percentile;
        }
        i = groupEnd + 1;
    }

    const double averagePercentage = sumPercentages / static_cast<double>(n);
    const ScoreEntry& highest = scores.front();
    const ScoreEntry& lowest = scores.back();

    std::cout << std::fixed << std::setprecision(2);
    std::cout << "SUMMARY\t"
              << n << "\t"
              << averagePercentage << "\t"
              << highest.percentage << "\t" << highest.subject << "\t"
              << lowest.percentage << "\t" << lowest.subject << "\t"
              << (hasCutoff ? 1 : 0) << "\t"
              << cutoffPercentage << "\t"
              << passedCount << "\t"
              << failedCount << "\n";

    for (const ScoreEntry& entry : scores) {
        std::cout << "ROW\t"
                  << entry.rank << "\t"
                  << entry.subject << "\t"
                  << entry.obtained << "\t"
                  << entry.maxMarks << "\t"
                  << entry.percentage << "\t"
                  << entry.percentile << "\t"
                  << entry.status << "\n";
    }

    return 0;
}
