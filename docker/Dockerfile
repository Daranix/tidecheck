# syntax=docker/dockerfile:1.7
# JVM image. All base images are pinned to multi-arch manifest digests;
# TARGETARCH selects the matching pinned scanner binaries.
ARG MAVEN_IMAGE=maven@sha256:6fdc855a6ed81d288ca7ca37ac6ff5e9308b612485c0801d70b25a858c83d237
ARG ALPINE_IMAGE=alpine@sha256:49340b346798875b5592e5d420241f2f9cfba5f47e62ebb1446a1b34734e898f
ARG JRE_IMAGE=eclipse-temurin@sha256:ac05c3c42b7c2f1a52c9bd52f01041fa1958231b15ebeae7420429cbc5baf474

FROM --platform=$BUILDPLATFORM ${MAVEN_IMAGE} AS backend-build
WORKDIR /workspace
COPY backend/pom.xml ./
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline
COPY backend/src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -DskipTests package

FROM --platform=$BUILDPLATFORM ${ALPINE_IMAGE} AS scanner-download
ARG TARGETARCH
RUN apk add --no-cache curl tar
COPY scanners /opt/tidecheck/scanner-source
RUN sh /opt/tidecheck/scanner-source/download.sh "$TARGETARCH" /opt/tidecheck/scanners \
    && rm -rf /opt/tidecheck/scanner-source

FROM ${JRE_IMAGE} AS runtime
ARG TARGETARCH
RUN mkdir -p /opt/tidecheck \
    && apk add --no-cache curl skopeo \
    && addgroup -g 10001 tidecheck \
    && adduser -u 10001 -G tidecheck -h /opt/tidecheck -D tidecheck \
    && chown -R 10001:10001 /opt/tidecheck
COPY --from=backend-build /workspace/target/quarkus-app /opt/tidecheck/quarkus-app
COPY --from=scanner-download /opt/tidecheck/scanners /opt/tidecheck/scanners
ENV TIDECHECK_SCANNERS_ROOT=/opt/tidecheck/scanners \
    TIDECHECK_SCANNER_ARCH=${TARGETARCH} \
    TIDECHECK_IMAGE_FETCHER=skopeo
WORKDIR /opt/tidecheck
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/opt/tidecheck/quarkus-app/quarkus-run.jar"]
