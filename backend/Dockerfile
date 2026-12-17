# syntax=docker/dockerfile:1

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml ./
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline
COPY src src
# Tests and format checks run in CI (`./mvnw verify`); the image build only packages.
RUN --mount=type=cache,target=/root/.m2 mvn -B -q package -DskipTests

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 --no-create-home obo
# Product photos uploaded through the admin screens. Mount a volume here to keep them.
RUN mkdir -p /var/lib/obo/media && chown obo /var/lib/obo/media && chmod 700 /var/lib/obo/media
WORKDIR /app
COPY --from=build /src/target/obo-platform-*.jar app.jar
USER obo
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
