# syntax=docker/dockerfile:1
# Tum Spring Boot servisleri icin ortak, parametrik Dockerfile.
# Build context: ./backend    Kullanim: --build-arg SERVICE=product-service

# ---------- build ----------
FROM eclipse-temurin:21-jdk-alpine AS build
ARG SERVICE
WORKDIR /workspace

COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY gateway-service/pom.xml gateway-service/pom.xml
COPY product-service/pom.xml product-service/pom.xml
COPY warehouse-service/pom.xml warehouse-service/pom.xml
COPY inventory-service/pom.xml inventory-service/pom.xml
COPY order-service/pom.xml order-service/pom.xml
COPY shipment-service/pom.xml shipment-service/pom.xml
COPY identity-service/pom.xml identity-service/pom.xml
COPY notification-service/pom.xml notification-service/pom.xml
COPY search-service/pom.xml search-service/pom.xml
COPY reporting-service/pom.xml reporting-service/pom.xml
COPY shared/event-contracts/pom.xml shared/event-contracts/pom.xml
COPY shared/observability/pom.xml shared/observability/pom.xml
COPY shared/messaging/pom.xml shared/messaging/pom.xml
COPY shared/security/pom.xml shared/security/pom.xml
COPY shared/security-test/pom.xml shared/security-test/pom.xml

# Paylasilan modullerin kaynaklari ve servisin kaynaklari (BuildKit cache mount ~/.m2'yi build'ler arasi korur).
COPY shared shared
COPY ${SERVICE}/src ${SERVICE}/src
RUN --mount=type=cache,target=/root/.m2 ./mvnw -q -B -pl ${SERVICE} -am -DskipTests package \
 && java -Djarmode=tools -jar ${SERVICE}/target/${SERVICE}-*.jar extract --layers --destination /extracted

# ---------- runtime ----------
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app

COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./

USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["sh", "-c", "exec java -jar /app/*.jar"]
