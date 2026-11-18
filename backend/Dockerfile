# syntax=docker/dockerfile:1.7

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests package

FROM eclipse-temurin:21-jre AS runtime
WORKDIR /app
RUN groupadd --system tidecheck && useradd --system --gid tidecheck --home-dir /app tidecheck \
    && mkdir -p /app/config && chown -R tidecheck:tidecheck /app
COPY --from=build --chown=tidecheck:tidecheck /workspace/target/quarkus-app/lib/ ./lib/
COPY --from=build --chown=tidecheck:tidecheck /workspace/target/quarkus-app/*.jar ./
COPY --from=build --chown=tidecheck:tidecheck /workspace/target/quarkus-app/app/ ./app/
COPY --from=build --chown=tidecheck:tidecheck /workspace/target/quarkus-app/quarkus/ ./quarkus/
USER tidecheck
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/quarkus-run.jar"]
