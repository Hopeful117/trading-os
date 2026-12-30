FROM maven:3.9-eclipse-temurin-21 AS build

# Copy risk-domain source and POM from build context
COPY risk-domain/pom.xml /risk-domain/pom.xml
COPY risk-domain/src /risk-domain/src

# Copy trading-core source
COPY trading-core/pom.xml /trading-core/pom.xml
COPY trading-core/src /trading-core/src

# The Maven repository is kept between builds, so a code change does not download
# every dependency again. Tests run in the CI, not here.
# The local modules are installed in the same step as the service. The kept
# repository is not part of the image layers, so a separate step could be reused
# while the repository no longer holds the module.
RUN --mount=type=cache,id=trading-os-m2-trading-core,target=/root/.m2/repository \
    mvn -f /risk-domain/pom.xml install -DskipTests \
    && mvn -f /trading-core/pom.xml -am clean package -DskipTests

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

COPY --from=build /risk-domain/target/risk-domain-0.0.1-SNAPSHOT.jar /opt/risk-domain/risk-domain-0.0.1-SNAPSHOT.jar

COPY --from=build /trading-core/target/trading-core-0.0.1-SNAPSHOT-exec.jar app.jar



ENTRYPOINT ["java", "-jar", "app.jar"]
