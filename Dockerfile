# ==============================================================================
# BOOKNET — Dockerfile (multi-stage)
#   Stage 1 (build):   Maven + JDK 21  -> build fat jar
#   Stage 2 (runtime): JRE 21 only     -> small image, non-root user
# ==============================================================================

# ------------------------------------------------------------------------------
# Stage 1: build
# ------------------------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /build

# Copy pom first so the dependency layer is cached while only sources change.
COPY pom.xml ./
# Best-effort dependency pre-fetch: it only warms the layer cache, so a partial
# resolution must not fail the build (the package step below fetches the rest).
RUN mvn -B -ntp dependency:go-offline || true

# Now copy sources and build. Tests are skipped here on purpose:
# the test suite needs the H2 test profile and is run in CI, not in the image build.
COPY src ./src
RUN mvn -B -ntp clean package -DskipTests

# Normalize the artifact name so the runtime stage does not depend on the version.
RUN cp target/*.jar /build/app.jar

# ------------------------------------------------------------------------------
# Stage 2: runtime
# ------------------------------------------------------------------------------
FROM eclipse-temurin:21-jre

# Non-root user for the application.
RUN groupadd --system --gid 1001 booknet \
 && useradd --system --uid 1001 --gid booknet --create-home booknet

WORKDIR /app

# Upload directories (book covers + user avatars). Mount a volume here to persist them.
RUN mkdir -p /app/uploads/covers /app/uploads/avatars \
 && chown -R booknet:booknet /app

COPY --from=build --chown=booknet:booknet /build/app.jar /app/app.jar

USER booknet

ENV TZ=Asia/Ho_Chi_Minh \
    PORT=8080 \
    JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseContainerSupport"

EXPOSE 8080

# No Spring Boot Actuator in this project, so the health check is a plain TCP probe.
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=5 \
    CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080' || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
