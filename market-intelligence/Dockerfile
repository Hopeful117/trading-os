FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src src
# The Maven repository is kept between builds, so a code change does not download
# every dependency again. Tests run in the CI, not here.
RUN --mount=type=cache,id=trading-os-m2-market-intelligence,target=/root/.m2/repository \
    mvn -q -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/market-intelligence-0.0.1-SNAPSHOT-exec.jar app.jar
EXPOSE 8084

ARG GIT_SHA
LABEL org.opencontainers.image.revision="${GIT_SHA}"

ENTRYPOINT ["java", "-jar", "app.jar"]
