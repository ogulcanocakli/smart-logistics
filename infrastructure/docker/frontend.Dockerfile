# syntax=docker/dockerfile:1
# Angular yonetim paneli: build (Node) -> statik dosyalar + ters vekil (nginx, root olmayan kullanici).
# Build context: ./frontend/admin-dashboard

# ---------- build ----------
FROM node:24-alpine AS build
WORKDIR /workspace
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
RUN npx ng build --configuration production

# ---------- runtime ----------
FROM nginxinc/nginx-unprivileged:1.31.7-alpine
# Isletim sistemi guvenlik duzeltmeleri (Trivy: eski taban 3 CRITICAL + 75 HIGH tasiyordu); ardindan tekrar root olmayan kullanici
USER root
RUN apk upgrade --no-cache
ENV GATEWAY_URL=http://gateway-service:8080
# envsubst yalnizca GATEWAY_URL'yi doldurur (nginx degiskenleri $host vb. korunur)
ENV NGINX_ENVSUBST_FILTER=GATEWAY_URL
COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /workspace/dist/admin-dashboard/browser /usr/share/nginx/html
EXPOSE 8080
# nginx-unprivileged zaten 101 kullanicisiyla calisir; acik ve sayisal belirtmek denetimi (runAsNonRoot) ve tarayicilari tatmin eder.
USER 101
