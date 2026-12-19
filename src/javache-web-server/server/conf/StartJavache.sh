#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CLASSPATH="$SCRIPT_DIR/bin/*"
if [ -d "$SCRIPT_DIR/server" ]; then
  CLASSPATH="$SCRIPT_DIR/server:$CLASSPATH"
fi

JVM_OPTS="${JAVACHE_JVM_OPTS:-} --add-opens java.base/java.time=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util=ALL-UNNAMED --add-opens java.base/java.math=ALL-UNNAMED --add-opens java.base/java.text=ALL-UNNAMED"

exec java $JVM_OPTS -cp "$CLASSPATH" com.cyecize.StartUp "$@"
