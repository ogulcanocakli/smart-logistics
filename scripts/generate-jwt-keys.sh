#!/usr/bin/env bash
# JWT imzalama anahtar cifti uretir (RS256): ozel anahtar yalnizca Identity Service'te, genel anahtar tum servislerde.
#
# Kullanim:  ./scripts/generate-jwt-keys.sh [--force]
# Cikti:     secrets/jwt/private.pem  (PKCS#8, yalnizca Identity)   secrets/jwt/public.pem  (X.509, herkes)
#
# Anahtarlar REPOYA EKLENMEZ (/secrets/ .gitignore'dadir). Mevcut anahtarlar --force olmadan ezilmez: yeni anahtar
# uretmek, dolasimdaki TUM access token'lari gecersiz kilar.
set -euo pipefail

dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/secrets/jwt"
force=false
[ "${1:-}" = "--force" ] && force=true

command -v openssl >/dev/null || { echo "ERROR: openssl is required" >&2; exit 1; }

if [ -e "$dir/private.pem" ] && [ "$force" != true ]; then
  echo "Keys already exist in $dir (use --force to rotate them; this invalidates all issued tokens)."
  exit 0
fi

mkdir -p "$dir"
umask 077
tmp="$(mktemp "$dir/.key.XXXXXX")"
trap 'rm -f "$tmp"' EXIT

# 3072 bit RSA; PKCS#8 ozel anahtar + SubjectPublicKeyInfo genel anahtar
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out "$tmp" 2>/dev/null
openssl pkcs8 -topk8 -nocrypt -in "$tmp" -out "$dir/private.pem"
openssl pkey -in "$dir/private.pem" -pubout -out "$dir/public.pem"

# Docker secret dosyalari container icinde yalnizca kendi kullanicisi tarafindan okunabilir olmali; yerel gelistirmede
# container kullanicisi host kullanicisindan farkli oldugundan dosyalar okunabilir birakilir. /secrets/ yereldir ve
# paylasilmamalidir. Uretimde anahtarlar bir secret manager'dan (Kubernetes Secret, Vault) gelir.
chmod 644 "$dir/private.pem" "$dir/public.pem"

echo "Generated RS256 key pair in $dir"
echo "  private: $dir/private.pem  (Identity Service only; never commit or share)"
echo "  public : $dir/public.pem"
