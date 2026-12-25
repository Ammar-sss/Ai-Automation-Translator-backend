# ---- Build stage ----
FROM maven:3-eclipse-temurin-25@sha256:76d19431f9ac48f100fc7b0ba10590c643816dfbe302edc8edeca954c4772cbd AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q dependency:go-offline
COPY src ./src
RUN mvn -q clean package -DskipTests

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