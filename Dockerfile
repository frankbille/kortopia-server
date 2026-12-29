# syntax=docker/dockerfile:1
# Builds on the machine's own platform: the program is the same for all of them.
FROM --platform=$BUILDPLATFORM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /src
COPY gradlew gradle.properties settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon -q dependencies --configuration runtimeClasspath > /dev/null
COPY src src
ARG VERSION=dev
RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon -q bootJar -PappVersion="$VERSION" \
    && java -Djarmode=tools -jar build/libs/kortopia-server-*.jar extract --layers --destination /app --application-filename server.jar

FROM eclipse-temurin:25-jre-alpine
LABEL org.opencontainers.image.source="https://github.com/frankbille/kortopia-server" \
      org.opencontainers.image.description="Cards, prices, images, users and portfolios for the Kortopia app"
RUN addgroup -S -g 10001 kortopia && adduser -S -D -H -u 10001 -G kortopia kortopia && install -d -o kortopia -g kortopia /data /app
WORKDIR /app
COPY --from=build /app/dependencies/ /app/snapshot-dependencies/ /app/application/ ./
# Little room for data and for compiled code, and the collector that needs the least memory: it all fits in 512 MB.
# Set the variable yourself to change it.
ENV JDK_JAVA_OPTIONS="-Xmx224m -XX:ReservedCodeCacheSize=48m -XX:+UseSerialGC -XX:+UseCompactObjectHeaders -XX:+ExitOnOutOfMemoryError --enable-native-access=ALL-UNNAMED" \
    KORTOPIA_DATA_DIR=/data
USER kortopia
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --start-interval=2s CMD ["wget", "-q", "-O", "/dev/null", "http://127.0.0.1:8080/actuator/health"]
ENTRYPOINT ["java", "-jar", "server.jar"]
