FROM maven:3.9.9-eclipse-temurin-21 AS builder

WORKDIR /app
COPY secret-crypto/pom.xml secret-crypto/pom.xml
COPY secret-crypto/src secret-crypto/src

COPY ctrader-openapi-technical/pom.xml ctrader-openapi-technical/pom.xml
COPY ctrader-openapi-technical/src ctrader-openapi-technical/src

COPY market-data/pom.xml market-data/pom.xml
COPY market-data/src market-data/src
# The Maven repository is kept between builds, so a code change does not download
# every dependency again. Tests run in the CI, not here.
# The local modules are installed in the same step as the service. The kept
# repository is not part of the image layers, so a separate step could be reused
# while the repository no longer holds the module.
RUN --mount=type=cache,id=trading-os-m2-market-data,target=/root/.m2/repository \
    mvn -f secret-crypto/pom.xml clean install -DskipTests \
    && mvn -f ctrader-openapi-technical/pom.xml clean install -DskipTests \
    && mvn -f market-data/pom.xml clean package -DskipTests

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=builder /app/market-data/target/market-data-*.jar app.jar

ARG GIT_SHA
LABEL org.opencontainers.image.revision="${GIT_SHA}"



ENTRYPOINT ["java", "-jar", "app.jar"]
