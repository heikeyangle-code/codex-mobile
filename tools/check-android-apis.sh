#!/usr/bin/env bash
# Reject Java 9/11+ stdlib APIs that compile under JDK 17 / compileSdk 37
# but throw NoSuchMethodError on Android API 26 (minSdk = 26).
set -uo pipefail
cd "$(dirname "$0")/.."

ROOTS=()
for d in app/src/main codex-protocol/src/main core-i18n/src/main core-runtime/src/main core-render/src/main core-terminal/src/main; do
  [ -d "$d" ] && ROOTS+=("$d")
done

if [ "${#ROOTS[@]}" -eq 0 ]; then
  echo "android-api: FAILED (no source directories found)"
  exit 2
fi

fails=0
scan() {
  local pattern="$1" instead="$2" hits
  hits="$(grep -rnE --include='*.kt' -- "$pattern" "${ROOTS[@]}" 2>/dev/null \
    | grep -vE ':[0-9]+:[[:space:]]*(//|\*|/\*)' || true)"
  if [ -n "$hits" ]; then
    printf '%s\n' "$hits" | sed 's/^/  /'
    echo "  -> $instead"
    fails=$((fails + 1))
  fi
}

scan 'Path\.of\('                        'Path.of is API 33+; use Paths.get(...) (API 26)'
scan 'Files\.(readString|writeString)\(' 'Java 11 API absent on Android; read/write via File/streams'
scan '\b(List|Set|Map)\.of\('            'java.util.*.of is API 30+; use listOf/setOf/mapOf'
scan '\.readAllBytes\(\)'                'Java 9 API; use Kotlin InputStream.readBytes()'
scan 'Optional[^;]*\.isEmpty\(\)'        'Optional.isEmpty is API 33+; use !isPresent'

if [ "$fails" -gt 0 ]; then
  echo "android-api: FAILED ($fails category(s))"
  exit 1
fi
echo "android-api: OK — zero Java 9+ APIs incompatible with minSdk 26"
