#!/bin/bash
set -e

echo "Building McDash.app Universal Standalone Dashboard..."
mvn clean package -DskipTests

echo ""
echo "Build complete: target/McDash.jar"
echo "Run './start.sh' or 'java -jar target/McDash.jar' to launch."
