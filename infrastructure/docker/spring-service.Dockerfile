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
RUN --mount=type=cache,target=/root/.m2 ./mvnw -q -B -pl ${SERVICE} -am dependency:go-offline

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
