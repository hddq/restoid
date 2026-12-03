#!/usr/bin/env bash
set -euo pipefail

echo "==> Configuring git safe directory..."
git config --global --add safe.directory "*"

echo "==> Cloning source to working directory (simulating CI clone)..."
git clone -q --depth 1 "file:///src" /app
cd /app
git submodule update --init --depth 1

echo "==> Cleaning up environment..."
rm -f local.properties

echo "==> Building standard release APK..."
./gradlew clean assembleStandardRelease

echo "==> Copying APKs to output directory..."
cp app/build/outputs/apk/standard/release/*-unsigned.apk /out/

# Fix permissions so the host can access it if podman maps it to root
chmod 666 /out/*
