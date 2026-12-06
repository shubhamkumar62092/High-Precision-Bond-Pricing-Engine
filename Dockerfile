# JDK-only project: no third-party dependencies, so there is nothing to pin except the toolchain image.
FROM eclipse-temurin:21.0.5_11-jdk-jammy
WORKDIR /app
COPY scripts ./scripts
COPY src ./src
COPY tests ./tests
COPY data ./data
RUN sh scripts/build.sh
# Default: end-to-end demo. Run tests with:  docker run --rm <img> java -cp build/classes:build/test-classes com.yubi.bond.TestRunner
CMD ["java", "-cp", "build/classes", "com.yubi.bond.Main", "demo", "data", "out"]
