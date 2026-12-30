FROM maven:3.9.9-eclipse-temurin-21 AS builder

WORKDIR /app
COPY pom.xml .
COPY src ./src
# The Maven repository is kept between builds, so a code change does not download
# every dependency again. Tests run in the CI, not here.
RUN --mount=type=cache,id=trading-os-m2-news-service,target=/root/.m2/repository \
    mvn clean package -DskipTests

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=builder /app/target/news-service-*-exec.jar app.jar

ENTRYPOINT ["java", "-jar", "app.jar"]
