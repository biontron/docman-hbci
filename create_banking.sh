#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

CONTENT_CORE=exist-xar-package/content/hbci4j-core-4.1.17.jar
if [[ -f "$CONTENT_CORE" ]]; then
  CORE=$CONTENT_CORE
elif [[ -f hbci4j-core-4.1.17.jar ]]; then
  CORE=hbci4j-core-4.1.17.jar
else
  echo "hbci4j-core-4.1.17.jar fehlt (exist-xar-package/content oder Projektroot)." >&2
  exit 1
fi
if ! jar tf "$CORE" | grep -q 'org/kapott/hbci/manager/HBCIHandler.class'; then
  echo "$CORE enthält kein HBCI4Java (HBCIHandler fehlt)." >&2
  exit 1
fi
EXIST_CORE=exist-distribution-5.2.0/lib/exist-core-5.2.0.jar
XMLDB=exist-distribution-5.2.0/lib/xmldb-api-1.7.0.jar
CLASSPATH="${CORE}:${EXIST_CORE}:${XMLDB}"

rm -f hbci4java/existdb/*.class
compile_log=$(mktemp)
if ! javac --release 8 -nowarn -cp "$CLASSPATH" hbci4java/existdb/*.java >"$compile_log" 2>&1; then
  if ! javac --release 11 -nowarn -cp "$CLASSPATH" hbci4java/existdb/*.java >"$compile_log" 2>&1; then
    cat "$compile_log" >&2
    rm -f "$compile_log"
    exit 1
  fi
fi
rm -f "$compile_log"
jar cfe hbci4j-existdb-0.6.jar hbci4java.existdb.OnlineBanking hbci4java/existdb/*.class

mkdir -p exist-xar-package/content exist-xar-package/build
# Keep only the jars referenced by exist.xml
find exist-xar-package/content -type f -name '*.jar' ! -name 'hbci4j-core-4.1.17.jar' ! -name 'hbci4j-existdb-0.6.jar' -delete
if [[ "$CORE" != exist-xar-package/content/hbci4j-core-4.1.17.jar ]]; then
  cp -f "$CORE" exist-xar-package/content/hbci4j-core-4.1.17.jar
fi
cp -f hbci4j-existdb-0.6.jar exist-xar-package/content/hbci4j-existdb-0.6.jar

(
  cd exist-xar-package
  rm -f build/hbci4java-0.6.*.xar
  zip -qr build/hbci4java-0.6.19.xar expath-pkg.xml exist.xml repo.xml pre-install.xql post-install.xql build.xml content
)
echo "Created exist-xar-package/build/hbci4java-0.6.19.xar"
