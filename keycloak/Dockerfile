FROM maven:3.9-eclipse-temurin-17 AS spi-builder

WORKDIR /build
COPY keycloak-telegram-spi/pom.xml .
RUN mvn dependency:go-offline -B
COPY keycloak-telegram-spi/src ./src
RUN mvn clean package -DskipTests -B

FROM quay.io/keycloak/keycloak:25.0

COPY --from=spi-builder /build/target/keycloak-telegram-authenticator-1.0.0.jar /opt/keycloak/providers/
