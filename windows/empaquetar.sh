#!/usr/bin/env bash
# Genera NeoForge para Windows: una carpeta con NeoForge.exe y su propio Java
# dentro. Se descomprime y se juega, sin instalar nada. Hay que ejecutarlo EN
# Windows, con Git Bash: jpackage no fabrica paquetes para otro sistema.
#
# Lo usa el flujo de GitHub Actions (.github/workflows/windows.yml), pero vale
# igual a mano en un Windows con JDK 17, Maven y Python 3:
#
#   FORGE_REF=<commit de Forge> bash windows/empaquetar.sh
#
# Deja en _windows/dist/NeoForge la carpeta del juego.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
FORGE_REF="${FORGE_REF:?falta FORGE_REF: el commit de Forge sobre el que se ha probado}"
# La version sale de <neo.version> de nuestro pom, el UNICO sitio donde se
# escribe. Se puede forzar con VERSION=... para una prueba.
VERSION="${VERSION:-$(sed -n 's:.*<neo.version>\(.*\)</neo.version>.*:\1:p' "$ROOT/forge-gui-neo/pom.xml" | head -n 1)}"
VERSION="${VERSION:?no se encuentra <neo.version> en forge-gui-neo/pom.xml}"
WORK="${ROOT:?}/_windows"

mkdir -p "$WORK/out"

echo "== 1. Forge, en el commit probado ($FORGE_REF)"
FORGE="$WORK/forge"
if [ ! -d "$FORGE/.git" ]; then
    git init -q "$FORGE"
    git -C "$FORGE" remote add upstream https://github.com/Card-Forge/forge.git
fi
git -C "$FORGE" config core.longpaths true
git -C "$FORGE" config core.autocrlf false
git -C "$FORGE" fetch -q --depth 1 upstream "$FORGE_REF"
git -C "$FORGE" checkout -q --force FETCH_HEAD

echo "== 2. Nuestro modulo dentro, y la unica linea que se toca de Forge"
rm -rf "${FORGE:?}/forge-gui-neo"
cp -R "$ROOT/forge-gui-neo" "$FORGE/forge-gui-neo"
rm -rf "${FORGE:?}/forge-gui-neo/target"
if ! grep -q '<module>forge-gui-neo</module>' "$FORGE/pom.xml"; then
    perl -0pi -e 's#(\s*)<module>forge-gui-desktop</module>#$1<module>forge-gui-desktop</module>$1<module>forge-gui-neo</module>#' "$FORGE/pom.xml"
fi
grep -q '<module>forge-gui-neo</module>' "$FORGE/pom.xml"

echo "== 3. Compilar (siempre dentro del reactor, con -am)"
export MAVEN_OPTS="-Dfile.encoding=UTF-8 -Xmx2g"
# Sin checkstyle, ni el jar gordo ni el .exe de forge-gui-mobile-dev, que aqui
# no se usan (ver mac/empaquetar.sh).
(cd "$FORGE" && mvn -B -ntp install -DskipTests -Pweb -Dcheckstyle.skip=true \
    -Dassembly.skipAssembly=true -DskipLaunch4j=true -pl forge-gui-neo -am)

echo "== 4. El programa y sus librerias, en una carpeta plana"
STAGE="$WORK/stage"
rm -rf "${WORK:?}/stage"
mkdir -p "$STAGE"
cp "$FORGE"/forge-gui-neo/target/forge-gui-neo-*.jar "$STAGE/neo.jar"
cp "$FORGE"/forge-gui-neo/target/lib/*.jar "$STAGE/"
# Que las librerias nativas de JavaFX sean las de Windows: Maven las elige por
# el sistema que compila, y con las de otro la ventana no llega a abrirse.
ls "$STAGE" | grep -q 'javafx-graphics-.*-win' || { echo "No estan las librerias de JavaFX para Windows"; exit 1; }

echo "== 5. El icono (.ico) a partir de los PNG del logo"
python "$ROOT/windows/icono.py" "$FORGE/forge-gui-neo/src/main/resources/forge/neo/logo" "$WORK/NeoForge.ico"

echo "== 6. La carpeta NeoForge, con su Java dentro"
DIST="$WORK/dist"
rm -rf "${WORK:?}/dist"
# El segundo lanzador es solo para las pruebas: el mismo programa, pero con
# consola, para poder leer lo que dice. probar.sh lo borra al acabar.
echo "win-console=true" > "$WORK/prueba.properties"
# $ROOTDIR lo sustituye el lanzador al arrancar: es la carpeta de NeoForge.exe.
# res/ va ahi (paso 7) y los datos del jugador en datos/, como en Linux.
# assetsDir va con la barra final porque Forge hace ASSETS_DIR + "res".
OPCIONES=(
    --java-options "-Dfile.encoding=UTF-8"
    --java-options "-XX:MaxRAMPercentage=50"
    --java-options '-Dforge.assetsDir=$ROOTDIR/'
    --java-options '-Dneo.dataDir=$ROOTDIR/datos'
    --java-options "--add-opens=java.base/java.util=ALL-UNNAMED"
    --java-options "--add-opens=java.base/java.lang=ALL-UNNAMED"
    --java-options "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED"
    --java-options "--add-opens=java.base/java.text=ALL-UNNAMED"
    --java-options "--add-opens=java.base/java.util.concurrent=ALL-UNNAMED"
    --java-options "--add-opens=java.base/java.math=ALL-UNNAMED"
    --java-options "--add-opens=java.base/java.net=ALL-UNNAMED"
)
if [ -n "${SIN_AVISO_VERSION:-}" ]; then
    # "La ultima version es esta misma": sin aviso, y sin el boton que pondria
    # la release oficial encima de una compilacion propia (NeoUpdate.start).
    OPCIONES+=(--java-options "-Dneo.update.fake=$VERSION")
fi
jpackage --type app-image \
    --name NeoForge \
    --app-version "$VERSION" \
    --icon "$WORK/NeoForge.ico" \
    --input "$STAGE" \
    --main-jar neo.jar \
    --main-class forge.neo.NeoMain \
    --arguments ui \
    --add-launcher "NeoForge-prueba=$(cygpath -m "$WORK/prueba.properties")" \
    --dest "$DIST" \
    "${OPCIONES[@]}"
APP="$DIST/NeoForge"
[ -f "$APP/NeoForge.exe" ]

echo "== 7. Los recursos del motor, al lado del .exe"
cp -R "$FORGE/forge-gui/res" "$APP/res"

# Los 33.000 scripts de carta en UN zip, como en los otros paquetes: el motor
# lo lee solo, y sueltos tarda mas. Hay que BORRAR los .txt: con los dos, el
# motor carga las cartas dos veces.
python - "$APP/res/cardsfolder" <<'PY'
import os, sys, zipfile
carpeta = sys.argv[1]
scripts = []
for raiz, _, ficheros in os.walk(carpeta):
    for f in ficheros:
        if f.endswith(".txt"):
            completo = os.path.join(raiz, f)
            scripts.append((completo, os.path.relpath(completo, carpeta).replace(os.sep, "/")))
scripts.sort(key=lambda p: p[1])
with zipfile.ZipFile(os.path.join(carpeta, "cardsfolder.zip"), "w",
                     zipfile.ZIP_DEFLATED, compresslevel=1) as zf:
    for completo, relativo in scripts:
        zf.write(completo, relativo)
for completo, _ in scripts:
    os.remove(completo)
for raiz, _, _ in sorted(os.walk(carpeta), key=lambda t: -len(t[0])):
    if raiz != carpeta and not os.listdir(raiz):
        os.rmdir(raiz)
print("  cardsfolder.zip: %d scripts" % len(scripts))
PY

echo "== 8. Los textos"
cp "$ROOT/AVISOS.txt" "$APP/"
cp "$ROOT/LICENSE" "$APP/LICENSE-GPL3.txt"
du -sh "$APP"
