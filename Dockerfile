FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY pom.xml .
COPY .mvn .mvn
COPY mvnw .
RUN chmod +x mvnw && ./mvnw -B dependency:go-offline

COPY src src
COPY config config
RUN ./mvnw -B package -DskipTests

FROM eclipse-temurin:21.0.5_11-jre
WORKDIR /app

RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/* \
    && groupadd --system app && useradd --system --gid app --home /app app

COPY --from=build /workspace/target/voice-audit-1.0.0.jar /app/app.jar
COPY config/policy.yaml /app/config/policy.yaml
RUN mkdir -p /app/data && chown -R app:app /app

USER app
EXPOSE 8080
ENTRYPOINT ["java", "-XX:+UseZGC", "-XX:+ZGenerational", "-Xmx1536m", "-jar", "/app/app.jar"]
