# Base images are pinned by digest (not just tag) so every build is byte-for-byte reproducible.
FROM maven:3.9.9-eclipse-temurin-21@sha256:3a4ab3276a087bf276f79cae96b1af04f53731bec53fb2e651aca79e4b10211e AS build
WORKDIR /workspace

COPY pom.xml .
COPY .mvn .mvn
COPY mvnw .
COPY src src
COPY tests tests
COPY config config
COPY samples samples
# The full test suite (unit, invariant, property and adversarial) runs inside this pinned
# JDK on every build: a failing test fails the image, so nothing untested can be deployed.
# No `dependency:go-offline` step: it resolved every plugin serially and took ~3 minutes
# on a cold machine. `package` fetches only what it needs; the cache mount reuses it on rebuilds.
RUN --mount=type=cache,target=/root/.m2 chmod +x mvnw && ./mvnw -B package

FROM eclipse-temurin:21.0.5_11-jre@sha256:e611c3a9637c95ed2dbfd3114402b6e8f62aa5f7cccd22e06015944df7783ef3
WORKDIR /app

RUN groupadd --system app && useradd --system --gid app --home /app app

COPY --from=build /workspace/target/voice-audit-1.0.0.jar /app/app.jar
COPY config/policy.yaml /app/config/policy.yaml
RUN mkdir -p /app/data && chown -R app:app /app

USER app
EXPOSE 8080
# No curl in the image (avoids an unpinned apt install): probe /actuator/health with bash's /dev/tcp.
HEALTHCHECK --interval=5s --timeout=3s --retries=24 \
  CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080 && printf "GET /actuator/health HTTP/1.0\r\n\r\n" >&3 && grep -q "\"UP\"" <&3'
ENTRYPOINT ["java", "-XX:+UseZGC", "-XX:+ZGenerational", "-Xmx1536m", "-jar", "/app/app.jar"]
