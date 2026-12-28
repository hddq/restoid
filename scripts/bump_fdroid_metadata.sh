#!/usr/bin/env bash
set -euo pipefail

APP_ID="io.github.hddq.restoid"
UPSTREAM_URL="https://gitlab.com/fdroid/fdroiddata.git"
UPSTREAM_RAW_URL="https://gitlab.com/fdroid/fdroiddata/-/raw/master"
UPSTREAM_PROJECT_ID="140226"
METADATA_REL_PATH="metadata/${APP_ID}.yml"

TAG=""
COMMIT_OVERRIDE=""
BRANCH=""
FORK_PATH=""
WORK_DIR="${FDROIDDATA_DIR:-$HOME/fdroiddata}"
UPDATE_CURRENT_MODE="auto"
DRY_RUN=0

usage() {
  cat <<EOF
Usage: $(basename "$0") [options]

Updates your fdroiddata fork's master branch from upstream, creates a new branch
named after the version, bumps ${METADATA_REL_PATH}, commits, and pushes.
Opening the Merge Request is left manual.

Options:
  --tag <tag>             Git tag in restoid to package (e.g. v1.5.0-beta.1).
                          Defaults to current working tree app/build.gradle.kts.
  --commit <sha>          Override commit SHA for the new build blocks.
  --branch <name>         Branch name in fdroiddata fork (defaults to restoid-<versionName>).
  --fork <owner/repo>     GitLab fork path (defaults to '<glab-user>/fdroiddata').
  --work-dir <dir>        Local fdroiddata checkout dir (default: ${WORK_DIR}).
  --update-current        Force updating CurrentVersion / CurrentVersionCode.
  --no-update-current     Leave CurrentVersion / CurrentVersionCode unchanged.
  --dry-run               Print metadata diff without modifying git state or pushing.
  -h, --help              Show this help.
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --tag) TAG="$2"; shift 2 ;;
    --commit) COMMIT_OVERRIDE="$2"; shift 2 ;;
    --branch) BRANCH="$2"; shift 2 ;;
    --fork) FORK_PATH="$2"; shift 2 ;;
    --work-dir) WORK_DIR="$2"; shift 2 ;;
    --update-current) UPDATE_CURRENT_MODE="yes"; shift ;;
    --no-update-current) UPDATE_CURRENT_MODE="no"; shift ;;
    --dry-run) DRY_RUN=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage >&2; exit 1 ;;
  esac
done

for cmd in git glab awk sed grep; do
  command -v "$cmd" >/dev/null 2>&1 || { echo "Error: '$cmd' is required." >&2; exit 1; }
done

REPO_ROOT="$(git rev-parse --show-toplevel)"

if [[ -n "$TAG" ]]; then
  GRADLE_TEXT="$(git -C "$REPO_ROOT" show "${TAG}:app/build.gradle.kts")"
  COMMIT="${COMMIT_OVERRIDE:-$(git -C "$REPO_ROOT" rev-parse "${TAG}^{commit}")}"
else
  GRADLE_TEXT="$(cat "$REPO_ROOT/app/build.gradle.kts")"
fi

VERSION_NAME="$(printf '%s\n' "$GRADLE_TEXT" | sed -nE 's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' | head -n1)"
BASE_CODE="$(printf '%s\n' "$GRADLE_TEXT" | sed -nE 's/^[[:space:]]*versionCode[[:space:]]*=[[:space:]]*([0-9]+).*/\1/p' | head -n1)"

if [[ -z "$VERSION_NAME" || -z "$BASE_CODE" ]]; then
  echo "Error: could not parse versionName/versionCode from app/build.gradle.kts" >&2
  exit 1
fi

if [[ -z "$TAG" ]]; then
  if [[ -n "$COMMIT_OVERRIDE" ]]; then
    COMMIT="$(git -C "$REPO_ROOT" rev-parse "${COMMIT_OVERRIDE}^{commit}")"
  elif git -C "$REPO_ROOT" rev-parse --verify --quiet "refs/tags/v${VERSION_NAME}" >/dev/null; then
    COMMIT="$(git -C "$REPO_ROOT" rev-parse "v${VERSION_NAME}^{commit}")"
  else
    COMMIT="$(git -C "$REPO_ROOT" rev-parse HEAD)"
    echo "Note: tag v${VERSION_NAME} not found locally; using HEAD (${COMMIT})." >&2
  fi
fi

ARM64_CODE=$((BASE_CODE * 10 + 1))
X86_64_CODE=$((BASE_CODE * 10 + 2))
BRANCH="${BRANCH:-restoid-${VERSION_NAME}}"

if [[ "$BRANCH" == "master" ]]; then
  echo "Error: release branch cannot be 'master'." >&2
  exit 1
fi

case "$UPDATE_CURRENT_MODE" in
  yes) UPDATE_CURRENT=1 ;;
  no) UPDATE_CURRENT=0 ;;
  auto)
    if [[ "$VERSION_NAME" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
      UPDATE_CURRENT=1
    else
      UPDATE_CURRENT=0
    fi
    ;;
esac

if [[ -z "$FORK_PATH" ]]; then
  GLAB_USER="$(glab api user | sed -nE 's/.*"username":"([^"]+)".*/\1/p' | head -n1)"
  if [[ -z "$GLAB_USER" ]]; then
    echo "Error: could not determine GitLab username via 'glab api user'. Run 'glab auth login' or pass --fork." >&2
    exit 1
  fi
  FORK_PATH="${GLAB_USER}/fdroiddata"
fi

echo "Preparing ${APP_ID} ${VERSION_NAME} (codes ${ARM64_CODE}/${X86_64_CODE}, commit ${COMMIT:0:12}, update_current=${UPDATE_CURRENT}) in ${FORK_PATH}..."

TMP_IN="$(mktemp)"
TMP_FILE="$(mktemp)"
trap 'rm -f "$TMP_IN" "$TMP_FILE"' EXIT

if [[ "$DRY_RUN" -eq 1 ]]; then
  command -v curl >/dev/null 2>&1 || { echo "Error: 'curl' is required for --dry-run." >&2; exit 1; }
  curl -fsSL "${UPSTREAM_RAW_URL}/${METADATA_REL_PATH}" > "$TMP_IN"
else
  if [[ ! -d "${WORK_DIR}/.git" ]]; then
    echo "Error: fdroiddata repo not found at ${WORK_DIR}. Clone your fork there or pass --work-dir." >&2
    exit 1
  fi

  if [[ -n "$(git -C "$WORK_DIR" status --porcelain)" ]]; then
    echo "Error: ${WORK_DIR} has uncommitted changes. Commit or stash them first." >&2
    exit 1
  fi

  ORIGIN_URL="$(git -C "$WORK_DIR" remote get-url --push origin)"
  ORIGIN_PATH="$(printf '%s\n' "$ORIGIN_URL" | sed -nE 's#^(https?://([^/@]+@)?gitlab\.com/|ssh://([^/@]+@)?gitlab\.com/|git@gitlab\.com:)##p' | sed 's/\.git$//')"
  if [[ "$ORIGIN_PATH" != "$FORK_PATH" ]]; then
    echo "Error: origin in ${WORK_DIR} points to '${ORIGIN_URL}' (expected gitlab.com/${FORK_PATH})." >&2
    exit 1
  fi

  if git -C "$WORK_DIR" remote get-url upstream >/dev/null 2>&1; then
    git -C "$WORK_DIR" remote set-url upstream "$UPSTREAM_URL"
  else
    git -C "$WORK_DIR" remote add upstream "$UPSTREAM_URL"
  fi

  git -C "$WORK_DIR" fetch upstream master
  if git -C "$WORK_DIR" show-ref --verify --quiet refs/heads/master; then
    git -C "$WORK_DIR" checkout master
    git -C "$WORK_DIR" merge --ff-only upstream/master
    if [[ "$(git -C "$WORK_DIR" rev-parse master)" != "$(git -C "$WORK_DIR" rev-parse upstream/master)" ]]; then
      echo "Error: local master in ${WORK_DIR} is ahead of upstream/master; refusing to push." >&2
      exit 1
    fi
  else
    git -C "$WORK_DIR" checkout -b master upstream/master
  fi
  git -C "$WORK_DIR" push origin master
  git -C "$WORK_DIR" checkout -b "$BRANCH" upstream/master
  cp "${WORK_DIR}/${METADATA_REL_PATH}" "$TMP_IN"
fi

if grep -Eq "^[[:space:]]*versionCode:[[:space:]]*(${ARM64_CODE}|${X86_64_CODE})[[:space:]]*$" "$TMP_IN"; then
  echo "Error: versionCode ${ARM64_CODE} or ${X86_64_CODE} already exists in ${METADATA_REL_PATH}" >&2
  exit 1
fi

awk \
  -v ver="$VERSION_NAME" \
  -v arm64_code="$ARM64_CODE" \
  -v x86_64_code="$X86_64_CODE" \
  -v commit="$COMMIT" \
  -v update_current="$UPDATE_CURRENT" '
function rewrite_block(blk, code,    out) {
  out = blk
  sub(/\n+$/, "", out)
  sub(/  - versionName: [^\n]*/, "  - versionName: " ver, out)
  sub(/    versionCode: [0-9]+/, "    versionCode: " code, out)
  sub(/    commit: [0-9a-fA-F]+/, "    commit: " commit, out)
  return out
}

BEGIN {
  in_builds = 0
  inserted = 0
  cur = ""
  prev1 = ""
  prev2 = ""
}

{
  if ($0 == "Builds:") {
    in_builds = 1
    print
    next
  }

  if (in_builds && /^[A-Z][A-Za-z0-9]*:/) {
    if (cur != "") {
      prev2 = prev1
      prev1 = cur
      cur = ""
    }
    if (prev2 == "" || prev1 == "") {
      print "Error: expected at least two build blocks in Builds:" > "/dev/stderr"
      exit 2
    }
    if (index(prev2, "arm64-v8a") == 0 || index(prev1, "x86_64") == 0) {
      print "Error: last two build blocks do not match expected [arm64-v8a, x86_64] order" > "/dev/stderr"
      exit 3
    }
    print rewrite_block(prev2, arm64_code)
    print ""
    print rewrite_block(prev1, x86_64_code)
    print ""
    in_builds = 0
    inserted = 1
  }

  if (in_builds) {
    if (/^  - versionName:/) {
      if (cur != "") {
        prev2 = prev1
        prev1 = cur
      }
      cur = $0
    } else if (cur != "") {
      cur = cur "\n" $0
    }
    print
    next
  }

  if (update_current == 1 && /^CurrentVersion: /) {
    print "CurrentVersion: " ver
    next
  }
  if (update_current == 1 && /^CurrentVersionCode: /) {
    print "CurrentVersionCode: " x86_64_code
    next
  }

  print
}

END {
  if (!inserted) {
    print "Error: could not locate end of Builds: section" > "/dev/stderr"
    exit 4
  }
}
' "$TMP_IN" > "$TMP_FILE"

if [[ "$DRY_RUN" -eq 1 ]]; then
  echo
  echo "--- Diff (dry run; ${WORK_DIR} untouched) ---"
  diff -u --label "a/${METADATA_REL_PATH}" --label "b/${METADATA_REL_PATH}" "$TMP_IN" "$TMP_FILE" || true
  exit 0
fi

mv "$TMP_FILE" "${WORK_DIR}/${METADATA_REL_PATH}"

echo
echo "--- Diff ---"
git -C "$WORK_DIR" diff "$METADATA_REL_PATH"

git -C "$WORK_DIR" add "$METADATA_REL_PATH"
git -C "$WORK_DIR" commit -m "Update ${APP_ID} to ${VERSION_NAME}"
git -C "$WORK_DIR" push -u origin "$BRANCH"

MR_URL="https://gitlab.com/${FORK_PATH}/-/merge_requests/new?merge_request%5Bsource_branch%5D=${BRANCH}&merge_request%5Btarget_project_id%5D=${UPSTREAM_PROJECT_ID}&merge_request%5Btarget_branch%5D=master"
echo
echo "Pushed branch '${BRANCH}' to ${FORK_PATH}."
echo "Open MR manually: ${MR_URL}"
