# syntax=docker/dockerfile:1

FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder
WORKDIR /build

# Copy POM files first for dependency layer caching
COPY pom.xml .
COPY agrimax-common/pom.xml agrimax-common/
COPY agrimax-identity/pom.xml agrimax-identity/
COPY agrimax-catalog/pom.xml agrimax-catalog/
COPY agrimax-marketplace/pom.xml agrimax-marketplace/
COPY agrimax-fintech/pom.xml agrimax-fintech/
COPY agrimax-notification/pom.xml agrimax-notification/
COPY agrimax-ai/pom.xml agrimax-ai/
COPY agrimax-app/pom.xml agrimax-app/

RUN mvn -B -q dependency:go-offline || true

# Copy source code across all modules and build fat JAR
COPY agrimax-common/src agrimax-common/src
COPY agrimax-identity/src agrimax-identity/src
COPY agrimax-catalog/src agrimax-catalog/src
COPY agrimax-marketplace/src agrimax-marketplace/src
COPY agrimax-fintech/src agrimax-fintech/src
COPY agrimax-notification/src agrimax-notification/src
COPY agrimax-ai/src agrimax-ai/src
COPY agrimax-app/src agrimax-app/src

RUN mvn -B -DskipTests clean package \
    && find agrimax-app/target -maxdepth 1 -name 'agrimax-app-*.jar' ! -name '*.original' -exec cp {} /build/app.jar \;

FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

RUN addgroup -S agrimax && adduser -S agrimax -G agrimax

COPY --from=builder --chown=agrimax:agrimax /build/app.jar /app/app.jar

USER agrimax

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD wget -qO- http://127.0.0.1:8080/actuator/health | grep -q '"status":"UP"' || exit 1

ENV JAVA_OPTS="-XX:+UseG1GC -XX:+UseContainerSupport -XX:MaxRAMPercentage=70.0 -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/./urandom"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
