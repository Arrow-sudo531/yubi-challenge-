# syntax=docker/dockerfile:1
# Base images are pinned by tag AND multi-arch index digest (verified against registry-1.docker.io
# on 2026-12-05). The tag is documentation; the digest is what Docker actually resolves.

# ---------- Stage 1: build + test ----------
FROM maven:3.9.16-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS build
WORKDIR /build

# Resolve dependencies and plugins first so this layer is cached across source edits.
COPY pom.xml ./
RUN mvn -B -q -ntp org.apache.maven.plugins:maven-dependency-plugin:3.11.0:go-offline || true

COPY src ./src
COPY tests ./tests
COPY SUBMISSION.md ./
# `verify` runs the enforcer, compiles with -Werror and runs every test.
# A single failing test fails this RUN step and therefore the whole image build.
RUN mvn -B -ntp verify

# ---------- Stage 2: runtime (JRE only, no build tools, no network needed) ----------
FROM eclipse-temurin:21.0.13.1_2-jre-noble@sha256:d8c4be3c3bfbb003cf84ce7ad32dd73533cee8f21bd8a0a1f9a38eaddcdfd443 AS runtime
WORKDIR /app
RUN useradd --system --uid 10001 engine
COPY --from=build /build/target/bond-engine.jar /app/bond-engine.jar
COPY data /app/data
USER engine

ENTRYPOINT ["java", "-XX:+UseParallelGC", "-jar", "/app/bond-engine.jar"]
CMD ["version"]
