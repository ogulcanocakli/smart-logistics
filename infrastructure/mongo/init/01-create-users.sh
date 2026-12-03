#!/bin/bash
# Servis basina ayri MongoDB database ve ayri kullanici olusturur (database-per-service).
# Sifreler ortam degiskenlerinden okunur. Bu script yalnizca bos bir volume ilk kez baslatildiginda calisir.
set -euo pipefail

: "${SHIPMENT_MONGO_PASSWORD:?SHIPMENT_MONGO_PASSWORD is not set}"

mongosh --quiet -u "$MONGO_INITDB_ROOT_USERNAME" -p "$MONGO_INITDB_ROOT_PASSWORD" --authenticationDatabase admin <<JS
const shipment = db.getSiblingDB('shipment_db');
shipment.createUser({
  user: 'shipment_user',
  pwd: '${SHIPMENT_MONGO_PASSWORD}',
  roles: [{ role: 'readWrite', db: 'shipment_db' }]
});
print('Provisioned shipment_db / shipment_user');
JS
