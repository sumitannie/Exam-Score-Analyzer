FROM eclipse-temurin:17-jdk

# Install g++ to compile the C++ score engine for Linux
RUN apt-get update \
    && apt-get install -y --no-install-recommends g++ \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app

# Copy only the source files needed for building and serving
COPY engine/score_analyzer.cpp ./engine/score_analyzer.cpp
COPY backend ./backend
COPY frontend ./frontend

# Compile the C++ binary (Linux) and Java backend classes
RUN g++ -std=c++11 -O2 -Wall -Wextra engine/score_analyzer.cpp -o engine/score_analyzer \
    && javac -d out backend/com/exam/analyzer/*.java

EXPOSE 8080

CMD ["java", "-cp", "out", "com.exam.analyzer.Main"]
