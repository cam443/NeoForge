#!/usr/bin/env bash
# Prueba la carpeta NeoForge YA empaquetada, con su propio Java y sus cartas:
# no el arbol compilado. Con Git Bash, despues de empaquetar.sh.
#
#   1. deckcheck: el motor carga las cartas desde el zip del paquete. Sin ventana.
#   2. la pantalla de inicio, capturada con el NeoForge.exe de verdad.
#   3. una partida contra la IA, capturada a mitad.
#
# Al acabar borra lo que dejan las pruebas (datos/ y el lanzador con consola):
# lo que se sube va limpio.
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="${ROOT:?}/_windows/out"
APP="${ROOT:?}/_windows/dist/NeoForge"
CONSOLA="$APP/NeoForge-prueba.exe"
# Las rutas que recibe el juego, al estilo de Windows (D:/...).
OUTW="$(cygpath -m "$OUT")"
mkdir -p "$OUT"
rm -f "${OUT:?}"/*.png "${OUT:?}"/*.log
fallos=0

echo "== 1. deckcheck con el paquete"
# En espanyol: varias comprobaciones miran el texto traducido (ver linux/probar.sh).
JAVA_TOOL_OPTIONS="-Duser.language=es -Duser.country=ES" \
    timeout 600 "$CONSOLA" deckcheck > "$OUT/deckcheck.log" 2>&1
tail -4 "$OUT/deckcheck.log"
# Los que no han pasado, por su nombre, y lo que tardo el buscador.
grep -E '\bFALLO\b|\[MAL\]|^ +busqueda "' "$OUT/deckcheck.log" || true
# La del tiempo del buscador mide una maquina, no el programa (ver mac/probar.sh).
TIEMPO='El buscador responde en menos de'
if grep -E '\bFALLO\b|\[MAL\]' "$OUT/deckcheck.log" | grep -vq "$TIEMPO" \
        || ! grep -Eq 'comprobaciones OK|TODO BIEN|OK - ' "$OUT/deckcheck.log"; then
    echo "::error::deckcheck no ha pasado con el paquete de Windows"
    fallos=$((fallos + 1))
fi

echo "== 2. La pantalla de inicio, con NeoForge.exe"
timeout 300 "$APP/NeoForge.exe" ui --snapshot="$OUTW/inicio.png" --wait=20 > "$OUT/inicio.log" 2>&1
tail -15 "$OUT/inicio.log"
if [ ! -s "$OUT/inicio.png" ]; then
    echo "::error::la ventana no ha llegado a pintarse"
    fallos=$((fallos + 1))
fi

echo "== 3. Una partida contra la IA"
timeout 600 "$CONSOLA" ui --live --auto --snapshot="$OUTW/partida.png" --wait=90 > "$OUT/partida.log" 2>&1
tail -15 "$OUT/partida.log"
if [ ! -s "$OUT/partida.png" ]; then
    echo "::warning::no ha salido la captura de la partida"
fi

find "$APP/datos" -name 'neo.log' -exec cp {} "$OUT/" \; 2>/dev/null || true

echo "== 4. Limpiar"
rm -rf "${APP:?}/datos"
# El perfil lo escribe el juego en cada arranque, con la ruta de esta maquina.
rm -f "${APP:?}/forge.profile.properties"
rm -f "${APP:?}/NeoForge-prueba.exe" "${APP:?}/app/NeoForge-prueba.cfg"
if [ -e "$APP/datos" ] || [ -e "$CONSOLA" ]; then
    echo "::error::el paquete no ha quedado limpio (algo sigue abierto)"
    fallos=$((fallos + 1))
fi
ls "$APP"

exit $fallos
