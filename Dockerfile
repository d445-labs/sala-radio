# JDK major version used both to build and to run. It must be >= the JVM target of the Gradle modules
# (core currently targets 24). Override with: docker compose build --build-arg JAVA_VERSION=25
ARG JAVA_VERSION=24

# ---- Build stage ----
FROM eclipse-temurin:${JAVA_VERSION}-jdk AS build
WORKDIR /src
COPY . .
# The BuildKit cache mount keeps Gradle dependencies between builds.
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon :cli:shadowJar

# ---- Runtime stage ----
FROM eclipse-temurin:${JAVA_VERSION}-jre
RUN useradd -r -u 10001 -m salaradio \
 && mkdir -p /app/rt-dumps /run/salaradio /app/static-dumps \
 && chown -R salaradio /app /run/salaradio

COPY --from=build /src/cli/build/libs/sala-radio.jar /app/app.jar
COPY migrations /app/migrations

# CLI wrapper: commands are run with "sala-radio <command>".
# Small heap on purpose: each CLI call starts its own JVM next to the daemon.
RUN printf '#!/bin/sh\nexec java -Xmx128m -jar /app/app.jar "$@"\n' > /usr/local/bin/sala-radio \
 && chmod +x /usr/local/bin/sala-radio

USER salaradio
ENV APP_HOME=/app SALARADIO_SOCKET=/run/salaradio/salaradio.sock

# Heap sizing only applies to the daemon. Do not use JAVA_TOOL_OPTIONS: CLI JVMs would inherit it.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
CMD ["daemon"]