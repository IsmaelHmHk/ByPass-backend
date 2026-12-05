#!/usr/bin/env bash
# =============================================================================
# Importa en ByPass los GTFS (horarios oficiales) de los operadores de Madrid.
#
# Uso:
#   ./scripts/importar-gtfs.sh                 # importa todo lo que tenga URL o fichero
#   BYPASS_URL=http://mi-servidor:8080 ./scripts/importar-gtfs.sh
#
# Cada operador se configura con una URL de descarga (*_URL) o un fichero ZIP local
# (*_ZIP). Si no hay ninguna de las dos, se salta. Las URLs del Consorcio (CRTM)
# cambian de vez en cuando y algunas piden registro: descárgalas desde su portal
# de datos abiertos y usa la variable *_ZIP. Ver la sección "Datos" del README.
# =============================================================================
set -euo pipefail

BYPASS_URL="${BYPASS_URL:-http://localhost:8080}"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

# prefijo | operador | filtro route_id | variable URL | variable ZIP
FEEDS=(
  "madrid_renfe_|RENFE_CERCANIAS|10|RENFE_URL|RENFE_ZIP"
  "madrid_metro_|METRO_MADRID||METRO_URL|METRO_ZIP"
  "madrid_ml_|METRO_LIGERO||ML_URL|ML_ZIP"
  "madrid_emt_|EMT_MADRID||EMT_URL|EMT_ZIP"
  "madrid_interurbanos_|INTERURBANOS_CRTM||INTERURBANOS_URL|INTERURBANOS_ZIP"
  "madrid_urbanos_|URBANOS_CRTM||URBANOS_URL|URBANOS_ZIP"
)

# GTFS de Renfe Cercanías (público, toda España; el filtro "10" deja solo Madrid)
RENFE_URL="${RENFE_URL:-https://ssl.renfe.com/ftransit/Fichero_CER_FOMENTO/fomento_transit.zip}"

importar() {
  local prefijo="$1" operador="$2" filtro="$3" zip="$4"
  echo "→ ${operador}: importando paradas y líneas..."
  curl -fsS -F "file=@${zip}" -F "prefijo=${prefijo}" -F "operador=${operador}" \
       -F "filtroRoutePrefix=${filtro}" "${BYPASS_URL}/api/v1/admin/gtfs/importar"; echo
  echo "→ ${operador}: importando horarios..."
  curl -fsS -F "file=@${zip}" -F "prefijo=${prefijo}" \
       -F "filtroRoutePrefix=${filtro}" "${BYPASS_URL}/api/v1/admin/gtfs/horarios"; echo
}

for feed in "${FEEDS[@]}"; do
  IFS='|' read -r prefijo operador filtro var_url var_zip <<< "$feed"
  url="${!var_url:-}"
  zip="${!var_zip:-}"
  if [[ -z "$zip" && -n "$url" ]]; then
    zip="$TMP/${prefijo}gtfs.zip"
    echo "↓ ${operador}: descargando ${url}"
    curl -fsSL -o "$zip" "$url"
  fi
  if [[ -z "$zip" ]]; then
    echo "· ${operador}: sin ${var_url} ni ${var_zip}, se salta"
    continue
  fi
  importar "$prefijo" "$operador" "$filtro" "$zip"
done

echo "Hecho. Comprueba el resultado en ${BYPASS_URL}/api/v1/estado"
