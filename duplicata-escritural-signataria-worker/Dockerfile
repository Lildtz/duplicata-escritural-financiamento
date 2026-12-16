FROM eclipse-temurin:21.0.13.1_2-jdk-noble@sha256:a14f6874e06bff96fbb3eba067a30fdb3581cf6ec59e1666b0e32b8635242138 AS build
WORKDIR /workspace
COPY gradlew build.gradle.kts settings.gradle.kts ./
COPY gradle/wrapper/ gradle/wrapper/
COPY duplicata-escritural-financiamento-api/build.gradle.kts duplicata-escritural-financiamento-api/
COPY duplicata-escritural-signataria-api/build.gradle.kts duplicata-escritural-signataria-api/
COPY duplicata-escritural-signataria-processamento/build.gradle.kts duplicata-escritural-signataria-processamento/
COPY duplicata-escritural-signataria-worker/build.gradle.kts duplicata-escritural-signataria-worker/
COPY duplicata-escritural-signataria-worker/src/main/ duplicata-escritural-signataria-worker/src/main/
COPY duplicata-escritural-signataria-processamento/src/main/ duplicata-escritural-signataria-processamento/src/main/
RUN sed -i 's/\r$//' gradlew \
    && sh ./gradlew :duplicata-escritural-signataria-worker:bootJar --no-daemon --console=plain \
    && cp duplicata-escritural-signataria-worker/build/libs/*.jar /app.jar

FROM eclipse-temurin:21.0.13.1_2-jre-noble@sha256:db4cf61361c5cea7f09b6bbfecfc909f5be488e00f8fb03a17c4426df1e05a25
RUN groupadd --gid 10001 app \
    && useradd --no-log-init --uid 10001 --gid 10001 --no-create-home --home-dir /app --shell /usr/sbin/nologin app
WORKDIR /app
COPY --from=build --chmod=0444 /app.jar app.jar
USER 10001:10001
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
