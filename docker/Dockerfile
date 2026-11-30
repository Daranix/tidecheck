# syntax=docker/dockerfile:1.7
# Unified JVM image bundling the Vue SPA inside Quarkus META-INF/resources,
# the backend runtime, and pinned multi-arch scanners on port 8080.
ARG NODE_IMAGE=node:24-alpine
ARG MAVEN_IMAGE=maven:3.9-eclipse-temurin-21
ARG ALPINE_IMAGE=alpine:3.21
ARG JRE_IMAGE=eclipse-temurin:21-jre

FROM --platform=$BUILDPLATFORM ${NODE_IMAGE} AS frontend-build
WORKDIR /workspace
COPY frontend/package.json frontend/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --ignore-scripts
COPY frontend/ ./
RUN npm run build

FROM --platform=$BUILDPLATFORM ${MAVEN_IMAGE} AS backend-build
WORKDIR /workspace
COPY backend/pom.xml backend/lombok.config ./
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline
COPY backend/src ./src
COPY --from=frontend-build /workspace/dist ./src/main/resources/META-INF/resources
RUN --mount=type=cache,target=/root/.m2 mvn -B -DskipTests package

FROM --platform=$BUILDPLATFORM ${ALPINE_IMAGE} AS scanner-download
ARG TARGETARCH
RUN apk add --no-cache curl tar
COPY scanners /opt/tidecheck/scanner-source
RUN sh /opt/tidecheck/scanner-source/download.sh "$TARGETARCH" /opt/tidecheck/scanners \
    && rm -rf /opt/tidecheck/scanner-source

FROM ${JRE_IMAGE} AS runtime
ARG TARGETARCH
ARG SEMGREP_VERSION=1.144.0
LABEL org.opencontainers.image.title="Tidecheck" \
      org.opencontainers.image.description="Unified container CVE analysis platform (Quarkus + Vue SPA + pinned scanners)"
RUN mkdir -p /opt/tidecheck \
    && apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates curl git python3 python3-venv skopeo \
    && python3 -m venv /opt/semgrep \
    && /opt/semgrep/bin/pip install --no-cache-dir "semgrep==${SEMGREP_VERSION}" \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 tidecheck \
    && useradd --uid 10001 --gid tidecheck --home-dir /opt/tidecheck --no-create-home --shell /usr/sbin/nologin tidecheck \
    && chown -R 10001:10001 /opt/tidecheck
COPY --link --chown=10001:10001 --from=backend-build /workspace/target/quarkus-app /opt/tidecheck/quarkus-app
COPY --link --chown=10001:10001 --from=scanner-download /opt/tidecheck/scanners /opt/tidecheck/scanners
ENV PATH="/opt/tidecheck/scanners/${TARGETARCH}:/opt/semgrep/bin:${PATH}" \
    TIDECHECK_IMAGE_FETCHER=skopeo
WORKDIR /opt/tidecheck
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/opt/tidecheck/quarkus-app/quarkus-run.jar"]
