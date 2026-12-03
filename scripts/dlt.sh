#!/usr/bin/env bash
# Dead-letter topic araci (Compose'taki kafka container'ini kullanir).
#
#   scripts/dlt.sh list                                        tum DLT'lerdeki mesaj sayisi
#   scripts/dlt.sh inspect <topic> [--from-offset N] [--full]  <topic>.DLT icerigi (hata basliklariyla; --full: stack trace dahil)
#   scripts/dlt.sh replay  <topic> [--from-offset N] [--yes]   <topic>.DLT mesajlarini <topic>'e geri yayinlar
#                                                              (100'den fazla mesaj icin --yes gerekir)
#
# <topic> orijinal topic adidir (ornek: product.events). Replay guvenlidir: tuketiciler inbox ile tekrarlari eler;
# ancak sorunun (kod hatasi, eksik veri) once giderildiginden emin olun, aksi halde mesaj tekrar DLT'ye duser.
set -euo pipefail

KAFKA_BIN=/opt/kafka/bin
BOOTSTRAP=kafka:9092
TAB=$'\t'

usage() { sed -n '2,11p' "$0" | sed 's/^# \{0,1\}//'; exit 2; }

[ $# -ge 1 ] || usage
cmd="$1"; shift
topic=""
if [ "$cmd" != "list" ]; then
  [ $# -ge 1 ] || usage
  topic="$1"; shift
fi
from_offset="earliest"; full="no"; yes="no"
while [ $# -gt 0 ]; do
  case "$1" in
    --from-offset) from_offset="${2:?--from-offset needs a value}"; shift 2 ;;
    --full) full="yes"; shift ;;
    --yes) yes="yes"; shift ;;
    *) echo "Bilinmeyen secenek: $1" >&2; usage ;;
  esac
done

kexec() { docker compose exec -T kafka "$@"; }

# DLT'yi (tek partition) okur; tuketici --timeout-ms ile kendiliginden biter.
read_dlt() {  # $1: ek tuketici ozellikleri
  kexec $KAFKA_BIN/kafka-console-consumer.sh --bootstrap-server $BOOTSTRAP --topic "$topic.DLT" \
    --partition 0 --offset "$from_offset" --timeout-ms 5000 --property print.key=true \
    --property "key.separator=$TAB" $1 2>/dev/null
}

case "$cmd" in
  list)
    for t in $(kexec $KAFKA_BIN/kafka-topics.sh --bootstrap-server $BOOTSTRAP --list | tr -d '\r' | grep '\.DLT$' | sort); do
      count=$(kexec $KAFKA_BIN/kafka-get-offsets.sh --bootstrap-server $BOOTSTRAP --topic "$t" --time -1 \
        | tr -d '\r' | awk -F: '{s+=$3} END {print s+0}')
      printf '%-28s %s message(s)\n' "$t" "$count"
    done
    ;;
  inspect)
    out=$(read_dlt "--property print.offset=true --property print.headers=true" || true)
    if [ "$full" = "yes" ]; then
      printf '%s\n' "$out"
    else
      # Cok satirli stack trace basligini kisalt (hata nedeni kafka_dlt-exception-message'ta kalir).
      printf '%s\n' "$out" | perl -0pe 's/kafka_dlt-exception-stacktrace:.*?(,kafka_dlt-original-topic)/kafka_dlt-exception-stacktrace:<omitted, use --full>$1/gs'
    fi
    ;;
  replay)
    tmp=$(mktemp); trap 'rm -f "$tmp"' EXIT
    read_dlt "" > "$tmp" || true
    count=$(grep -c . "$tmp" || true)
    if [ "$count" -eq 0 ]; then echo "Nothing to replay in $topic.DLT (offset: $from_offset)"; exit 0; fi
    if [ "$count" -gt 100 ] && [ "$yes" != "yes" ]; then
      echo "Refusing to replay $count messages without --yes (is the root cause fixed? use --from-offset to limit)." >&2
      exit 1
    fi
    echo "Replaying $count message(s) from $topic.DLT (offset: $from_offset) -> $topic"
    kexec $KAFKA_BIN/kafka-console-producer.sh --bootstrap-server $BOOTSTRAP --topic "$topic" \
      --property parse.key=true --property "key.separator=$TAB" < "$tmp" >/dev/null
    echo "Done. Check: scripts/dlt.sh list  (mesaj yine basarisiz olursa DLT'ye yeni bir kopya duser)"
    ;;
  *) usage ;;
esac
