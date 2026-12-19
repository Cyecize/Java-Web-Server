#!/bin/bash

libraries="."
for FILE in bin/*; do
  libraries="$libraries:../$FILE"
done

JVM_OPTS="--add-opens java.base/java.time=ALL-UNNAMED \
--add-opens java.base/java.lang=ALL-UNNAMED \
--add-opens java.base/java.util=ALL-UNNAMED \
--add-opens java.base/java.math=ALL-UNNAMED \
--add-opens java.base/java.text=ALL-UNNAMED"

cd server || exit 1
java $JVM_OPTS -cp "$libraries" com.cyecize.StartUp "$@"
