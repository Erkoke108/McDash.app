#!/bin/bash
set -e

JAR_FILE="target/McDash.jar"
if [ ! -f "$JAR_FILE" ]; then
    echo "McDash.jar not found in target/. Building project first..."
    ./setup.sh
fi

exec java -Xms128M -Xmx512M -jar "$JAR_FILE"
