#!/usr/bin/env bash
# CI icin .env uretir: .env.example'daki "change-me-*" yer tutucularini rastgele degerlerle degistirir.
# Repoda gercek sir yoktur; bu betik yalnizca gecici (CI/yerel deneme) ortam icin kullanilir. Mevcut .env'in ustune YAZMAZ.
set -euo pipefail
cd "$(dirname "$0")/.."
[ -e .env ] && { echo ".env already exists; not overwriting" >&2; exit 0; }
while IFS= read -r line; do
  case "$line" in
    # Parola politikasi: >=12 karakter, buyuk/kucuk harf + rakam, e-posta adini ("admin") ICERMEZ.
    IDENTITY_BOOTSTRAP_ADMIN_PASSWORD=*) printf '%s\n' "IDENTITY_BOOTSTRAP_ADMIN_PASSWORD=Ci-Strong-$(openssl rand -hex 6)-A1" ;;
    *=change-me*) printf '%s\n' "${line%%=*}=ci-$(openssl rand -hex 12)" ;;
    *) printf '%s\n' "$line" ;;
  esac
done < .env.example > .env
echo ".env generated from .env.example with random secrets"
