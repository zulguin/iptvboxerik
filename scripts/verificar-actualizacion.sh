#!/usr/bin/env bash
# Check upgrade identity without reading the signing key or installing anything.
set -euo pipefail
if [ "$#" -ne 2 ]; then echo "Uso: verificar-actualizacion.sh anterior.apk nueva.apk" >&2; exit 2; fi
AAPT="${AAPT:-aapt}"
APKSIGNER="${APKSIGNER:-apksigner}"
FIRMA='82c861bd5c0b678f1be7f62e53cd2a8219a33074da338224bdf6380b57400bad'
paquete='cl.garces.galeriaclara'
leer_id() { "$AAPT" dump badging "$1" | sed -n "s/^package: name='\([^']*\)'.*/\1/p"; }
leer_codigo() { "$AAPT" dump badging "$1" | sed -n "s/^package:.*versionCode='\([0-9][0-9]*\)'.*/\1/p"; }
leer_firma() {
    "$APKSIGNER" verify --print-certs "$1" | awk '/^Signer #[0-9]+ certificate SHA-256 digest:/ {print $NF}'
}
for apk in "$@"; do
    if [ "$(leer_id "$apk")" != "$paquete" ]; then echo "Paquete incorrecto: $apk" >&2; exit 1; fi
    if [ "$(leer_firma "$apk")" != "$FIRMA" ]; then echo "La firma no es la de Galería APK." >&2; exit 1; fi
done
anterior="$(leer_codigo "$1")"
nueva="$(leer_codigo "$2")"
if ! [[ "$anterior" =~ ^[0-9]+$ && "$nueva" =~ ^[0-9]+$ ]] || [ "$nueva" -le "$anterior" ]; then
    echo "El código de versión debe subir." >&2; exit 1
fi
printf 'Mismo paquete y certificado. El código de versión pasó de %s a %s.\n' "$anterior" "$nueva"
