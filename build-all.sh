#!/bin/bash
set -e
echo "Building all services..."
./gradlew clean build -x test
echo "Starting Docker Compose..."
docker compose build
docker compose up -d
echo "Done. Tailing loan-processing logs (filtering Gradle noise):"
docker compose logs -f loan-processing | grep -v "Download\|Progress\|Resolving"
