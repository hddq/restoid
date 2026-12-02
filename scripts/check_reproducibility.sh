#!/usr/bin/env bash
set -euo pipefail

# Ensure we're in the project root
cd "$(dirname "$0")/.."

echo "==> Extracting dependencies versions (Single source of truth)..."
GO_VER=$(cat .go-version | tr -d '\r\n')
COMPILE_SDK=$(awk '
    /^[[:space:]]*compileSdk[[:space:]]*=/ {
        val = $0
        sub(/^.*=[[:space:]]*/, "", val)
        sub(/[^0-9].*$/, "", val)
        if (val != "") major = val
    }
    /^[[:space:]]*compileSdkMinor[[:space:]]*=/ {
        val = $0
        sub(/^.*=[[:space:]]*/, "", val)
        sub(/[^0-9].*$/, "", val)
        if (val != "") minor = val
    }
    /^[[:space:]]*compileSdk[[:space:]]*\{/ { in_block = 1; depth = 0 }
    in_block {
        if ($0 ~ /release\([0-9]+\)/) {
            val = $0
            sub(/^.*release\(/, "", val)
            sub(/\).*$/, "", val)
            if (val != "") major = val
        }
        if ($0 ~ /minorApiLevel[[:space:]]*=[[:space:]]*[0-9]+/) {
            val = $0
            sub(/^.*minorApiLevel[[:space:]]*=[[:space:]]*/, "", val)
            sub(/[^0-9].*$/, "", val)
            if (val != "") minor = val
        }
        line = $0
        depth += gsub(/\{/, "{", line)
        depth -= gsub(/\}/, "}", line)
        if (depth <= 0) in_block = 0
    }
    END {
        if (major != "") {
            if (minor != "") printf "%s.%s", major, minor
            else printf "%s", major
        }
    }
' app/build.gradle.kts)
if [ -z "$COMPILE_SDK" ]; then
    echo "Error: Failed to extract compileSdk from app/build.gradle.kts" >&2
    exit 1
fi
BUILD_TOOLS=$(grep "buildToolsVersion =" app/build.gradle.kts | sed -E 's/.*"(.*)".*/\1/' | tr -d ' ')
NDK_VER=$(grep "ndkVersion =" app/build.gradle.kts | sed -E 's/.*"(.*)".*/\1/' | tr -d ' ')

echo "Detected Versions:"
echo "  Go:          $GO_VER"
echo "  Compile SDK: $COMPILE_SDK"
echo "  Build Tools: $BUILD_TOOLS"
echo "  NDK:         $NDK_VER"

rm -rf out
mkdir -p out

build_in_docker() {
    local base_image=$1
    local tag_name=$2

    echo ""
    echo "=========================================================="
    echo "==> Building Docker image ($base_image) as $tag_name..."
    echo "=========================================================="
    docker build -t "$tag_name" \
        --build-arg BASE_IMAGE="$base_image" \
        --build-arg GO_VERSION="$GO_VER" \
        --build-arg COMPILE_SDK="$COMPILE_SDK" \
        --build-arg BUILD_TOOLS="$BUILD_TOOLS" \
        --build-arg NDK_VER="$NDK_VER" \
        -f scripts/Dockerfile.repro .

    mkdir -p "out/$tag_name"
    echo "==> Running build in $tag_name container..."
    docker run --rm \
        --ulimit nofile=65535:65535 \
        -v "$(pwd):/src:ro" \
        -v "$(pwd)/out/$tag_name:/out" \
        "$tag_name" bash /src/scripts/repro-build.sh
}

# Step 1: Ubuntu (GitHub Actions simulation)
build_in_docker "ubuntu:26.04" "restoid-repro-ubuntu"

# Step 2: Debian Trixie (F-Droid simulation)
build_in_docker "debian:trixie" "restoid-repro-debian"

echo ""
echo "=========================================================="
echo "==> Verification"
echo "=========================================================="

DIFFERS=0

check_apk() {
    local apk_name=$1
    local ubuntu_apk="out/restoid-repro-ubuntu/$apk_name"
    local debian_apk="out/restoid-repro-debian/$apk_name"

    if [ ! -f "$ubuntu_apk" ] || [ ! -f "$debian_apk" ]; then
        echo "❌ Error: Missing $apk_name in one or both outputs!"
        DIFFERS=1
        return
    fi

    local ubuntu_sha=$(sha256sum "$ubuntu_apk" | awk '{print $1}')
    local debian_sha=$(sha256sum "$debian_apk" | awk '{print $1}')

    echo "Verifying $apk_name:"
    echo "  Ubuntu: $ubuntu_sha"
    echo "  Debian: $debian_sha"

    if [ "$ubuntu_sha" = "$debian_sha" ]; then
        echo "  ✅ Matches!"
    else
        echo "  ❌ Differs!"
        DIFFERS=1
    fi
}

check_apk "app-standard-arm64-v8a-release-unsigned.apk"
check_apk "app-standard-x86_64-release-unsigned.apk"
check_apk "app-standard-universal-release-unsigned.apk"

if [ -d "out/restoid-repro-ubuntu" ]; then
    (cd out/restoid-repro-ubuntu && sha256sum *.apk > ../SHA256SUMS-ubuntu.txt)
fi
if [ -d "out/restoid-repro-debian" ]; then
    (cd out/restoid-repro-debian && sha256sum *.apk > ../SHA256SUMS-debian.txt)
fi

echo ""
if [ "$DIFFERS" -eq 0 ]; then
    echo "🎉 All builds are 100% reproducible across different distributions!"
    exit 0
else
    echo "❌ One or more builds differed between Ubuntu and Debian!"
    exit 1
fi
