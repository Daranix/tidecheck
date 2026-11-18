# syntax=docker/dockerfile:1.7
# Unified JVM image bundling the Vue SPA inside Quarkus META-INF/resources,
# the backend runtime, and pinned multi-arch scanners on port 8080.
ARG NODE_IMAGE=node@sha256:116b800c3754b440ee0aa3ed2f20f5bf3d99a554bfd9adeea09ea8017f6e85f5
ARG MAVEN_IMAGE=maven@sha256:781f1da87cd3d142e66e47cc149c4582a652fb7f574648206d1e956170c0dc90
ARG ALPINE_IMAGE=alpine@sha256:469c9ea410b9215eaee7976ba6c0639039b444be8e5d638f7abbada189971eb2
ARG JRE_IMAGE=eclipse-temurin@sha256:e1898fd6a11fc965a994d8ace186fd3585aeb636cf8f05f47a723fcfee0b0918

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
LABEL org.opencontainers.image.title="Tidecheck" \
      org.opencontainers.image.description="Unified container CVE analysis platform (Quarkus + Vue SPA + pinned scanners)"
RUN mkdir -p /opt/tidecheck \
    && apk add --no-cache curl skopeo \
    && addgroup -g 10001 tidecheck \
    && adduser -u 10001 -G tidecheck -h /opt/tidecheck -D tidecheck \
    && chown -R 10001:10001 /opt/tidecheck
COPY --link --chown=10001:10001 --from=backend-build /workspace/target/quarkus-app /opt/tidecheck/quarkus-app
COPY --link --chown=10001:10001 --from=scanner-download /opt/tidecheck/scanners /opt/tidecheck/scanners
ENV TIDECHECK_SCANNERS_ROOT=/opt/tidecheck/scanners \
    TIDECHECK_SCANNER_ARCH=${TARGETARCH} \
    TIDECHECK_IMAGE_FETCHER=skopeo
WORKDIR /opt/tidecheck
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/opt/tidecheck/quarkus-app/quarkus-run.jar"]
