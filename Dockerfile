# ---- Build stage ----
FROM maven:3-eclipse-temurin-25@sha256:76d19431f9ac48f100fc7b0ba10590c643816dfbe302edc8edeca954c4772cbd AS build
WORKDIR /app
COPY pom.xml .
RUN set -eu; \
    for attempt in 1 2 3 4 5; do \
      if mvn -B -ntp -U dependency:go-offline; then exit 0; else status=$?; fi; \
      if [ "$attempt" -eq 5 ]; then exit "$status"; fi; \
      delay=$((attempt * 15)); \
      echo "Maven dependency resolution failed (attempt $attempt/5); retrying in ${delay}s." >&2; \
      sleep "$delay"; \
    done; \
    exit 1
COPY src ./src
RUN set -eu; \
    for attempt in 1 2 3 4 5; do \
      if mvn -B -ntp -U clean package -DskipTests; then exit 0; else status=$?; fi; \
      if [ "$attempt" -eq 5 ]; then exit "$status"; fi; \
      delay=$((attempt * 15)); \
      echo "Maven package failed (attempt $attempt/5); retrying in ${delay}s." >&2; \
      sleep "$delay"; \
    done; \
    exit 1

# ---- Run stage ----
FROM eclipse-temurin:25-jre@sha256:daac5882d913911e9e6a8636545b89fa774963a97a2f18f57825d288246ff15a
ARG IMAGE_APT_CACHEBUST
RUN printf 'Refreshing runtime OS packages: %s\n' "$IMAGE_APT_CACHEBUST" \
 && apt-get update \
 && apt-get install -y --no-install-recommends --only-upgrade libc-bin libc6 passwd \
 && apt-get install -y --no-install-recommends curl \
 && rm -f /usr/bin/pebble \
 && rm -rf /var/lib/apt/lists/*
WORKDIR /app
RUN useradd -r appuser
COPY --from=build /app/target/*.jar app.jar
USER appuser
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD curl --fail --silent "http://127.0.0.1:${PORT:-8080}/actuator/health/readiness" || exit 1
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:+ExitOnOutOfMemoryError", "-XX:MaxRAMPercentage=70.0", "-jar", "app.jar"]