#!/usr/bin/env bash
set -euo pipefail

# Builds bundled native Go dependencies for all required Android ABIs.
# Usage: ./build_dependencies.sh [--go <path_to_go_binary>] [restic|rclone|ssh ...]
#   With no targets specified, builds all dependencies (restic, rclone, ssh).
#   GO_BIN env var can also be used to specify the Go binary (default: go).

usage() {
    cat <<'EOF'
Usage: build_dependencies.sh [--go <path_to_go_binary>] [restic|rclone|ssh ...]

Options:
  --go <path>   Path to the Go binary (default: $GO_BIN or "go")
  -h, --help    Show this help message

Targets:
  restic        Build librestic.so from ./restic
  rclone        Build librclone.so from ./rclone
  ssh           Build librestoid_ssh.so from ./ssh-bridge

If no targets are specified, all targets are built in order: restic, rclone, ssh.
EOF
}

GO_BIN="${GO_BIN:-go}"
TARGETS=()

while [ $# -gt 0 ]; do
    case "$1" in
        --go)
            if [ $# -lt 2 ]; then
                echo "Error: --go requires a path argument" >&2
                exit 1
            fi
            GO_BIN="$2"
            shift 2
            ;;
        --go=*)
            GO_BIN="${1#--go=}"
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        restic|rclone|ssh)
            TARGETS+=("$1")
            shift
            ;;
        *)
            echo "Error: unknown argument or target '$1'" >&2
            usage >&2
            exit 1
            ;;
    esac
done

if [ ${#TARGETS[@]} -eq 0 ]; then
    TARGETS=("restic" "rclone" "ssh")
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
OUTPUT_BASE="$REPO_ROOT/app/src/main/jniLibs"

NDK_VER=$(sed -n -E 's/.*ndkVersion = "(.*)".*/\1/p' "$REPO_ROOT/app/build.gradle.kts" | tr -d ' ')
MIN_SDK=$(sed -n -E 's/.*minSdk = ([0-9]+).*/\1/p' "$REPO_ROOT/app/build.gradle.kts" | tr -d ' ')

if [ -z "$MIN_SDK" ]; then
    echo "Error: minSdk not found in app/build.gradle.kts" >&2
    exit 1
fi

if [ -n "${ANDROID_HOME:-}" ]; then
    EXPECTED_NDK_HOME="$ANDROID_HOME/ndk/$NDK_VER"
else
    EXPECTED_NDK_HOME=""
fi

if [ -n "${ANDROID_NDK_HOME:-}" ] && [ -n "$EXPECTED_NDK_HOME" ] && [ "$ANDROID_NDK_HOME" != "$EXPECTED_NDK_HOME" ]; then
    echo "Warning: ANDROID_NDK_HOME points to $ANDROID_NDK_HOME, overriding to $EXPECTED_NDK_HOME"
    ANDROID_NDK_HOME="$EXPECTED_NDK_HOME"
fi

if [ -z "${ANDROID_NDK_HOME:-}" ]; then
    if [ -n "$EXPECTED_NDK_HOME" ]; then
        ANDROID_NDK_HOME="$EXPECTED_NDK_HOME"
    else
        echo "Error: ANDROID_NDK_HOME or ANDROID_HOME must be set" >&2
        exit 1
    fi
fi

if [ ! -d "$ANDROID_NDK_HOME" ]; then
    echo "Error: NDK not found at $ANDROID_NDK_HOME" >&2
    exit 1
fi

NDK_REV=""
if [ -f "$ANDROID_NDK_HOME/source.properties" ]; then
    NDK_REV=$(sed -n -E 's/^Pkg.Revision\s*=\s*(.*)$/\1/p' "$ANDROID_NDK_HOME/source.properties" | tr -d ' ')
fi

if [ -n "$NDK_REV" ] && [ "$NDK_REV" != "$NDK_VER" ]; then
    echo "Error: NDK revision $NDK_REV does not match expected $NDK_VER" >&2
    exit 1
fi

if [ "$(uname -s)" = "Darwin" ]; then
    HOST_TAG="darwin-x86_64"
else
    HOST_TAG="linux-x86_64"
fi

TOOLCHAIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST_TAG"
API="$MIN_SDK"

ABIS=("arm64-v8a" "x86_64")

declare -A ABI_TO_GOARCH=(
    ["arm64-v8a"]="arm64"
    ["x86_64"]="amd64"
)

declare -A ABI_TO_CC=(
    ["arm64-v8a"]="$TOOLCHAIN/bin/aarch64-linux-android${API}-clang"
    ["x86_64"]="$TOOLCHAIN/bin/x86_64-linux-android${API}-clang"
)

export CGO_CFLAGS="-O2 -ffile-prefix-map=$ANDROID_NDK_HOME=/ndk"
export CGO_LDFLAGS="-Wl,--build-id=none"

OVERLAY_DIR=""
cleanup() {
    if [ -n "$OVERLAY_DIR" ]; then
        rm -rf "$OVERLAY_DIR"
    fi
}
trap cleanup EXIT

json_escape() {
    local s="${1//\\/\\\\}"
    s="${s//\"/\\\"}"
    if [[ "$s" == *[[:cntrl:]]* ]]; then
        echo "Error: path contains control characters: $1" >&2
        exit 1
    fi
    printf '%s' "$s"
}

build_go_binary() {
    local label="$1"
    local src_dir="$2"
    local output_name="$3"
    local pkg="$4"
    shift 4
    local extra_args=("$@")

    for abi in "${ABIS[@]}"; do
        local goarch="${ABI_TO_GOARCH[$abi]}"
        local cc="${ABI_TO_CC[$abi]}"
        local out_dir="$OUTPUT_BASE/$abi"
        local out_file="$out_dir/$output_name"

        mkdir -p "$out_dir"
        echo "==> Building $label: abi=$abi GOARCH=$goarch CC=$cc"

        GOOS=android \
        GOARCH="$goarch" \
        CGO_ENABLED=1 \
        CC="$cc" \
            "$GO_BIN" build \
                -C "$src_dir" \
                -buildvcs=false \
                -trimpath \
                "${extra_args[@]}" \
                -o "$out_file" \
                "$pkg"

        echo "    OK: $out_file"
    done

    echo "==> All $label binaries built."
}

build_restic() {
    build_go_binary \
        "restic" \
        "$REPO_ROOT/restic" \
        "librestic.so" \
        "./cmd/restic" \
        -ldflags="-s -w -buildid="
}

build_rclone() {
    ulimit -n 65535 2>/dev/null || true

    local rclone_dir="$REPO_ROOT/rclone"
    # Exclude rclone's web GUI (cmd/gui embeds a prebuilt dist.zip, which is deleted for F-Droid).
    # A Go build overlay drops the blank import from cmd/all/all.go without touching the submodule.
    local rclone_all_go="$rclone_dir/cmd/all/all.go"
    local rclone_version_file="$rclone_dir/VERSION"
    local rclone_gui_import_re='^[[:space:]]*_[[:space:]]*"github\.com/rclone/rclone/cmd/gui"[[:space:]]*$'

    if [ ! -f "$rclone_version_file" ]; then
        echo "Error: $rclone_version_file not found" >&2
        exit 1
    fi

    local rclone_version
    rclone_version=$(tr -d '[:space:]' < "$rclone_version_file")
    if [ -z "$rclone_version" ]; then
        echo "Error: $rclone_version_file is empty" >&2
        exit 1
    fi

    if ! grep -q "$rclone_gui_import_re" "$rclone_all_go"; then
        echo "Error: cmd/gui import not found in $rclone_all_go; update build_dependencies.sh" >&2
        exit 1
    fi

    if grep -rl --include='*.go' --exclude='*_test.go' '"github\.com/rclone/rclone/cmd/gui"' "$rclone_dir" | grep -vxF "$rclone_all_go" | grep -q .; then
        echo "Error: unexpected cmd/gui import found outside $rclone_all_go; update build_dependencies.sh" >&2
        exit 1
    fi

    OVERLAY_DIR="$(mktemp -d)"
    grep -v "$rclone_gui_import_re" "$rclone_all_go" > "$OVERLAY_DIR/all.go"
    local overlay_src_json overlay_dst_json
    overlay_src_json="$(json_escape "$rclone_all_go")"
    overlay_dst_json="$(json_escape "$OVERLAY_DIR/all.go")"
    printf '{"Replace":{"%s":"%s"}}\n' "$overlay_src_json" "$overlay_dst_json" > "$OVERLAY_DIR/overlay.json"

    build_go_binary \
        "rclone" \
        "$rclone_dir" \
        "librclone.so" \
        "." \
        -tags "noselfupdate" \
        -ldflags="-s -w -buildid= -X github.com/rclone/rclone/fs.Version=$rclone_version" \
        -overlay "$OVERLAY_DIR/overlay.json"

    rm -rf "$OVERLAY_DIR"
    OVERLAY_DIR=""
}

build_ssh() {
    build_go_binary \
        "ssh-bridge" \
        "$REPO_ROOT/ssh-bridge" \
        "librestoid_ssh.so" \
        "." \
        -ldflags="-s -w -buildid="
}

declare -A BUILT=()
for target in "${TARGETS[@]}"; do
    if [ -n "${BUILT[$target]:-}" ]; then
        continue
    fi
    BUILT["$target"]=1
    "build_$target"
done
