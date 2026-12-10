#!/usr/bin/env bash
# Kubernetes manifest'lerini uretir (kustomize). Kullanim:
#   scripts/k8s-render.sh dev | kubectl apply -f -
#   scripts/k8s-render.sh production > rendered.yaml
# --load-restrictor=LoadRestrictionsNone: pano/alarm/DB baslatma dosyalari docker-compose ile PAYLASILIR (tek dogruluk kaynagi).
set -euo pipefail
overlay="${1:?usage: k8s-render.sh <dev|production>}"
case "$overlay" in dev|production) ;; *) echo "unknown overlay: $overlay (dev|production)" >&2; exit 2 ;; esac
cd "$(dirname "$0")/.."
exec kubectl kustomize --load-restrictor=LoadRestrictionsNone "infrastructure/kubernetes/overlays/$overlay"
