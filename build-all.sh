#!/usr/bin/env bash
set -euo pipefail

repo_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
compose_project="${COMPOSE_PROJECT_NAME:-yelobank-phase2d}"
cd "$repo_dir"

if [[ -n "${JAVA_HOME:-}" ]] \
    && [[ -x "$JAVA_HOME/bin/java" ]] \
    && "$JAVA_HOME/bin/java" -version 2>&1 | grep -Eq 'version "17([.]|")'; then
    echo "Building services with JAVA_HOME Java 17 and the Gradle wrapper."
    PATH="$JAVA_HOME/bin:$PATH" ./gradlew clean build -x test
else
    echo "JAVA_HOME does not provide Java 17; building with Gradle 8.5 and JDK 17 in Docker."
    docker run --rm \
        -v "$repo_dir:/workspace" \
        -w /workspace \
        gradle:8.5-jdk17 \
        ./gradlew clean build -x test --no-daemon
fi

echo "Building and starting the Compose stack."
docker compose -p "$compose_project" build
docker compose -p "$compose_project" up -d --wait
echo "Stack is ready. Use 'docker compose logs -f loan-processing' to follow logs."
