# syntax=docker/dockerfile:1.7
# Unified JVM image: nginx serves the Vue SPA and proxies /api and /q to the
# Quarkus backend (loopback only), plus the pinned multi-arch scanners.
ARG NODE_IMAGE=node:24-alpine
ARG MAVEN_IMAGE=maven:3.9-eclipse-temurin-25
ARG ALPINE_IMAGE=alpine:3.21
ARG JRE_IMAGE=eclipse-temurin:25-jre-noble@sha256:22979b66470fe2b26bfe2716793388ddcc131cc6965772f1d0383c8154138fdd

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
# The datasource kind is build-time, so the image ships one build per database.
RUN --mount=type=cache,target=/root/.m2 mvn -B -DskipTests package -Dquarkus.profile=sqlite \
    && mv target/quarkus-app target/quarkus-app-sqlite
RUN --mount=type=cache,target=/root/.m2 mvn -B -DskipTests package -Dquarkus.profile=prod \
    && mv target/quarkus-app target/quarkus-app-postgres

FROM --platform=$BUILDPLATFORM ${ALPINE_IMAGE} AS scanner-download
ARG TARGETARCH
RUN apk add --no-cache curl tar
COPY scanners /opt/tidecheck/scanner-source
RUN sh /opt/tidecheck/scanner-source/download.sh "$TARGETARCH" /opt/tidecheck/scanners \
    && rm -rf /opt/tidecheck/scanner-source

FROM ${JRE_IMAGE} AS semgrep-build
ARG SEMGREP_VERSION=1.144.0
RUN apt-get update \
    && apt-get install -y --no-install-recommends python3 python3-venv gcc python3-dev \
    && python3 -m venv /opt/semgrep \
    # mcp (a semgrep dependency) imports a symbol that pydantic 2.14 removed.
    && /opt/semgrep/bin/pip install --no-cache-dir "semgrep==${SEMGREP_VERSION}" "pydantic==2.11.9" \
    && rm -rf /var/lib/apt/lists/*

FROM ${JRE_IMAGE} AS runtime
ARG TARGETARCH
LABEL org.opencontainers.image.title="Tidecheck" \
      org.opencontainers.image.description="Unified container CVE analysis platform (Quarkus + Vue SPA behind nginx + pinned scanners)"
RUN mkdir -p /opt/tidecheck \
    && apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates curl git nginx python3 skopeo \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 tidecheck \
    && useradd --uid 10001 --gid tidecheck --home-dir /opt/tidecheck --no-create-home --shell /usr/sbin/nologin tidecheck \
    && chown -R 10001:10001 /opt/tidecheck \
    && mkdir -p /data \
    && chown 10001:10001 /data
COPY --link --from=semgrep-build /opt/semgrep /opt/semgrep
COPY --link --chown=10001:10001 --from=backend-build /workspace/target/quarkus-app-sqlite /opt/tidecheck/app-sqlite
COPY --link --chown=10001:10001 --from=backend-build /workspace/target/quarkus-app-postgres /opt/tidecheck/app-postgres
COPY --link --chown=10001:10001 --from=scanner-download /opt/tidecheck/scanners /opt/tidecheck/scanners
COPY --link --from=frontend-build /workspace/dist /usr/share/nginx/html
COPY --link docker/nginx.conf /etc/nginx/nginx.conf
COPY --link --chmod=755 docker/entrypoint.sh /opt/tidecheck/entrypoint.sh
# nginx -t runs as root and creates the *_temp_path dirs in /tmp with mode 0700;
# remove them so the unprivileged runtime user creates them with its own UID.
RUN nginx -t \
    && rm -rf /tmp/nginx.pid /tmp/client_body /tmp/proxy /tmp/fastcgi /tmp/uwsgi /tmp/scgi
ENV PATH="/opt/tidecheck/scanners/${TARGETARCH}:/opt/semgrep/bin:${PATH}" \
    TIDECHECK_IMAGE_FETCHER=skopeo \
    QUARKUS_HTTP_HOST=127.0.0.1 \
    QUARKUS_HTTP_PORT=8081
WORKDIR /opt/tidecheck
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["/opt/tidecheck/entrypoint.sh"]
