# syntax=docker/dockerfile:1

# The jar is platform independent: build it once on the build platform, so multi-arch images don't need QEMU.
# Pin the images to their digests with .github/scripts/pin-images.py; Renovate keeps tags and digests up to date.
FROM --platform=$BUILDPLATFORM maven:3.10.2-eclipse-temurin-27@sha256:0e5b1e2c8dabcdf6575c655ce2aff0a9dcc9731ad862c168abbc34bf31b86c21 AS builder

WORKDIR /build
# The dependencies in a layer of their own, which only pom.xml changes: the layer cache keeps it (in CI the
# GitHub Actions cache, cache-from/cache-to type=gha), so a build with new sources downloads next to nothing.
# A cache mount for ~/.m2 would not do that: it stays on the machine that built and is empty on every CI runner.
COPY pom.xml ./
RUN mvn --batch-mode --no-transfer-progress dependency:go-offline

# set by the release workflow (semantic-release); after the dependencies, so a new version keeps their layer
ARG VERSION=0.0.0-SNAPSHOT

COPY src ./src
# tests run in CI before the image is built. Not offline: go-offline misses a little (annotation processors)
RUN mvn --batch-mode --no-transfer-progress package -DskipTests -Drevision="${VERSION}" \
    && java -Djarmode=tools -jar target/reloading.jar extract --layers --destination /out

# Runtime image: JRE only, no shell, runs as UID 65532
FROM gcr.io/distroless/java25-debian13:nonroot@sha256:1824306a43ade0e23658a606e8b6bd4422778a5e5d437cfc7c4035dce32396ca

LABEL org.opencontainers.image.source="https://github.com/thomashoell/reloading" \
      org.opencontainers.image.description="Digital reloading logbook: components, loads, case and cartridge batches, velocity series"

WORKDIR /app
# one layer per Spring Boot jar layer: releases usually only change the application layer
COPY --from=builder /out/dependencies/ ./
COPY --from=builder /out/spring-boot-loader/ ./
COPY --from=builder /out/snapshot-dependencies/ ./
COPY --from=builder /out/application/ ./

USER 65532:65532
# 8080: the application, login required. 8081: health and metrics without login, never to be published
EXPOSE 8080/tcp 8081/tcp

# Configuration comes from environment variables (database, OIDC provider), see the README.
# Nothing is written except to /tmp, so the root filesystem can be read-only.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/reloading.jar"]
