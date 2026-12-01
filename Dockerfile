# syntax=docker/dockerfile:1

# The jar is platform independent: build it once on the build platform, so multi-arch images don't need QEMU.
# Pin the images to their digests with .github/scripts/pin-images.py; Dependabot keeps tags and digests up to date.
FROM --platform=$BUILDPLATFORM maven:3.10.0-eclipse-temurin-27@sha256:a83dca2f65c72ace081f55a63231adbd6d88741caa4fdc68f7d5c9e450d1070c AS builder

# set by the release workflow (semantic-release)
ARG VERSION=0.0.0-SNAPSHOT

WORKDIR /build
COPY pom.xml ./
COPY src ./src
# tests run in CI before the image is built
RUN --mount=type=cache,target=/root/.m2 \
    mvn --batch-mode --no-transfer-progress package -DskipTests -Drevision="${VERSION}" \
    && java -Djarmode=tools -jar target/reloading.jar extract --layers --destination /out

# Runtime image: JRE only, no shell, runs as UID 65532
FROM gcr.io/distroless/java25-debian13:nonroot@sha256:4618e7a1a1f5177222985347e1ffd503076f6be5837b89c8fd02800bd8551bde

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
