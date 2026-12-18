# ---- Build: compile and package the executable jar ----
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace

# Gradle and dependencies go in their own layer, reused while the build scripts do not change.
# Plain layers instead of cache mounts, so the image also builds without BuildKit.
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle gradle
RUN ./gradlew --no-daemon downloadDependencies

COPY src src
# Tests run in CI (they need Docker for Testcontainers), not while building the image.
RUN ./gradlew --no-daemon bootJar \
    && java -Djarmode=tools -jar build/libs/app.jar extract --layers --launcher --destination extracted

# ---- Runtime: JRE only, unprivileged user ----
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --no-create-home --shell /usr/sbin/nologin app

# One image layer per jar layer, from least to most frequently changed.
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

USER 10001:10001
EXPOSE 8080 8081
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
