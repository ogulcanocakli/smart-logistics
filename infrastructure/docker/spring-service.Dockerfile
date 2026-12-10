# syntax=docker/dockerfile:1
# Tum Spring Boot servisleri icin ortak, parametrik Dockerfile.
# Build context: ./backend    Kullanim: --build-arg SERVICE=product-service
#
# Imaj optimizasyonu (ADR-019): (1) katmanli jar -> bagimliliklar ayri katmanda, kod degisince yalnizca ince katman
# yeniden gonderilir; (2) jlink ile yalnizca gereken JDK modullerinden olusan kucuk calisma zamani (tam JRE ~190MB yerine
# ~70MB); (3) alpine tabani, root olmayan SAYISAL kullanici (Kubernetes runAsNonRoot icin gerekli); (4) sabit surumlu tabanlar.

# ---------- build ----------
FROM eclipse-temurin:21.0.13.1_2-jdk-alpine-3.24 AS build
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

# Calisma zamani: uygulamanin gercekten kullandigi modulleri jdeps ile bul, jlink ile kucuk bir JRE uret.
# Spring yansima ile yukledigi modullere (TLS, zip dosya sistemi, yonetim, locale) ek olarak sabit bir taban eklenir.
RUN CP="$(find /extracted -name '*.jar' -path '*/lib/*' | tr '\n' ':')" \
 && jdeps --ignore-missing-deps --recursive --multi-release 21 --print-module-deps --class-path "$CP" \
        /extracted/application/*.jar > /tmp/modules.txt \
 && MODULES="$(cat /tmp/modules.txt),java.base,java.logging,java.sql,java.naming,java.management,java.xml,java.security.jgss,java.instrument,jdk.unsupported,jdk.crypto.ec,jdk.zipfs,jdk.management,jdk.localedata,java.net.http,java.desktop" \
 && echo "jlink modules: $MODULES" \
 && jlink --add-modules "$MODULES" --strip-debug --no-man-pages --no-header-files --compress=zip-6 --output /jre

# ---------- runtime ----------
FROM alpine:3.25
ARG SERVICE
ARG VERSION=dev
ARG REVISION=unknown
LABEL org.opencontainers.image.title="smartlogistics/${SERVICE}" \
      org.opencontainers.image.description="SmartLogistics ${SERVICE}" \
      org.opencontainers.image.version="${VERSION}" \
      org.opencontainers.image.revision="${REVISION}" \
      org.opencontainers.image.source="https://github.com/smart-logistics/smart-logistics"
# `apk upgrade`: taban imajdan sonra yayimlanan isletim sistemi guvenlik duzeltmeleri (busybox, openssl) imaja alinir (Trivy HIGH).
RUN apk upgrade --no-cache
# Sayisal UID/GID: runAsNonRoot dogrulamasi kullanici adini cozemez, sayisal deger gerekir.
RUN addgroup -S -g 10001 app && adduser -S -u 10001 -G app -h /app -s /sbin/nologin app
ENV JAVA_HOME=/opt/jre PATH="/opt/jre/bin:${PATH}"
COPY --from=build /jre /opt/jre
WORKDIR /app

COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./

USER 10001:10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["sh", "-c", "exec java -jar /app/*.jar"]
