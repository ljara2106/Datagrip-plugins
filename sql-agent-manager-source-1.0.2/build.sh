#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
IDE="${DATAGRIP_HOME:-/Applications/DataGrip.app/Contents}"
JAVA="${PLUGIN_JAVA_HOME:-$IDE/jbr/Contents/Home}"
CP="$(find "$IDE/lib" "$IDE/plugins/DatabaseTools/lib" -name '*.jar' -print | paste -s -d : -)"
rm -rf build
mkdir -p build/classes build/sql-agent-manager/lib
"$JAVA/bin/javac" --release 25 -cp "$CP" -d build/classes $(find src -name '*.java')
cp -R resources/. build/classes/
(cd build/classes && zip -qr ../sql-agent-manager/lib/sql-agent-manager-1.0.2.jar .)
(cd build && zip -qr sql-agent-manager-1.0.2.zip sql-agent-manager)
echo "Built: build/sql-agent-manager-1.0.2.zip"
