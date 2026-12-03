#!/bin/bash
# Her servis icin ayri database ve ayri kullanici olusturur (database-per-service).
# Sifreler ortam degiskenlerinden okunur: <SERVIS>_DB_PASSWORD (ornegin PRODUCT_DB_PASSWORD).
# Bu script yalnizca bos bir volume ilk kez baslatildiginda calisir.
set -euo pipefail

SERVICES="identity product warehouse inventory order shipment notification reporting"

for svc in $SERVICES; do
  var="$(echo "${svc}" | tr '[:lower:]' '[:upper:]')_DB_PASSWORD"
  password="${!var:-}"
  if [ -z "$password" ]; then
    echo "ERROR: ${var} is not set" >&2
    exit 1
  fi

  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
       -v svc_user="${svc}_user" -v svc_db="${svc}_db" -v svc_pass="$password" <<'SQL'
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'svc_user', :'svc_pass')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = :'svc_user') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', :'svc_db', :'svc_user')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = :'svc_db') \gexec
SELECT format('REVOKE ALL ON DATABASE %I FROM PUBLIC', :'svc_db') \gexec
SQL
  echo "Provisioned ${svc}_db / ${svc}_user"
done
