#!/usr/bin/env bash
# Generate the public GitHub feed entry and sidecar only after verifying an upgrade.
set -euo pipefail
if [ "$#" -ne 2 ]; then
    echo 'Uso: bash scripts/preparar-actualizacion.sh anterior.apk descargas/Galeria-APK-X.Y.Z-prueba.apk' >&2
    exit 2
fi
DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
bash "$DIR/verificar-actualizacion.sh" "$1" "$2"
metadata="$("${AAPT:-aapt}" dump badging "$2")"
version="$(sed -n "s/^package:.*versionName='\([^']*\)'.*/\1/p" <<< "$metadata")"
code="$(sed -n "s/^package:.*versionCode='\([0-9][0-9]*\)'.*/\1/p" <<< "$metadata")"
name="$(basename -- "$2")"
if ! [[ "$version" =~ ^[0-9]{1,6}\.[0-9]{1,6}\.[0-9]{1,6}$ && "$code" =~ ^[1-9][0-9]{0,9}$ && "$name" == "Galeria-APK-$version-prueba.apk" ]]; then
    echo 'El APK debe tener código positivo, versión X.Y.Z y nombre oficial.' >&2
    exit 1
fi
if [ "$code" -gt 2147483647 ] || [ "$(wc -c < "$2")" -gt 33554432 ]; then
    echo 'La versión o el tamaño del APK supera el límite del actualizador.' >&2
    exit 1
fi
sha="$(sha256sum -- "$2" | cut -d ' ' -f 1)"
dir="$(dirname -- "$2")"
tmp="$(mktemp "$dir/.actualizacion.XXXXXX")"
trap 'rm -f -- "$tmp"' EXIT
printf '%s  %s\n' "$sha" "$name" > "$dir/$name.sha256"
printf '{"versionCode":%s,"versionName":"%s","apk":"%s","sha256":"%s"}\n' "$code" "$version" "$name" "$sha" > "$tmp"
mv -f -- "$tmp" "$dir/actualizacion.json"
