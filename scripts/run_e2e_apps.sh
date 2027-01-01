#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RESTOID_APK="${RESTOID_APK:-$ROOT_DIR/app/build/outputs/apk/standard/debug/app-standard-x86_64-debug.apk}"
RESTOID_TEST_APK="${RESTOID_TEST_APK:-$ROOT_DIR/app/build/outputs/apk/androidTest/standard/debug/app-standard-debug-androidTest.apk}"
FIXTURE_APK="${FIXTURE_APK:-$ROOT_DIR/e2e-fixture/build/outputs/apk/debug/e2e-fixture-debug.apk}"
E2E_MODE="${E2E_MODE:-root}"
E2E_SU_BIN="${E2E_SU_BIN:-}"
SHIZUKU_APK="${SHIZUKU_APK:-}"
E2E_ARTIFACT_DIR="${E2E_ARTIFACT_DIR:-}"
AVD_NAME="${AVD_NAME:-}"
E2E_EMU_PORT="${E2E_EMU_PORT:-5580}"
ALLOW_DEVICE_DATA_MUTATION="${ALLOW_DEVICE_DATA_MUTATION:-0}"
SKIP_REBOOT="${SKIP_REBOOT:-0}"
EXPECTED_INSTALLER="${EXPECTED_INSTALLER:-com.android.settings}"
E2E_INSTRUMENT_TIMEOUT="${E2E_INSTRUMENT_TIMEOUT:-900}"

RESTOID_PKG="io.github.hddq.restoid.debug"
RESTOID_TEST_PKG="io.github.hddq.restoid.debug.test"
FIXTURE_PKG="io.github.hddq.restoid.e2efixture"
SHIZUKU_PKG="moe.shizuku.privileged.api"
DEVICE_REPO_PATH="/storage/emulated/0/restoid-e2e-repo"
DEVICE_MANIFEST_PATH="/storage/emulated/0/restoid-e2e-device-manifest.json"
STAGE1_AUDIT_PATH="/storage/emulated/0/restoid-e2e-audit-stage1.txt"
STAGE2_AUDIT_PATH="/storage/emulated/0/restoid-e2e-audit-stage2.txt"

WORKDIR="$(mktemp -d)"
EMU_PID=""
EMU_LOG_FILE=""
VM_NUM=0
ROOT_BRIDGE_INSTALLED=0
ROOT_BRIDGE_MOUNTED=0
ROOT_BRIDGE_MOUNT_PATH=""

teardown_root_bridge() {
  if [[ "$ROOT_BRIDGE_INSTALLED" != "1" ]]; then
    return 0
  fi
  echo "==> Cleaning up e2e-su-bridge on device..."
  if [[ "$ROOT_BRIDGE_MOUNTED" == "1" && -n "$ROOT_BRIDGE_MOUNT_PATH" ]]; then
    timeout 10 adb shell "umount '$ROOT_BRIDGE_MOUNT_PATH'" >/dev/null 2>&1 || true
  fi
  timeout 10 adb shell 'pkill -x e2e-su >/dev/null 2>&1 || true; rm -f /data/local/tmp/e2e-su' >/dev/null 2>&1 || true
  ROOT_BRIDGE_INSTALLED=0
  ROOT_BRIDGE_MOUNTED=0
  ROOT_BRIDGE_MOUNT_PATH=""
}

# Saves logcat, the emulator log and any stage audit logs of the current device. Never fails.
collect_logs() {
  if [[ -z "$E2E_ARTIFACT_DIR" ]]; then
    return 0
  fi
  local tag="device"
  if [[ -n "$AVD_NAME" ]]; then
    tag="vm${VM_NUM}"
  fi
  mkdir -p "$E2E_ARTIFACT_DIR" || return 0
  timeout 60 adb logcat -d -v time > "$E2E_ARTIFACT_DIR/logcat-${tag}.txt" 2>&1 || true
  if [[ -n "$EMU_LOG_FILE" && -f "$EMU_LOG_FILE" ]]; then
    cp "$EMU_LOG_FILE" "$E2E_ARTIFACT_DIR/emulator-${tag}.log" || true
  fi
  local audit
  for audit in "$STAGE1_AUDIT_PATH" "$STAGE2_AUDIT_PATH"; do
    timeout 30 adb pull "$audit" "$E2E_ARTIFACT_DIR/" >/dev/null 2>&1 || true
  done
}

cleanup() {
  collect_logs
  if [[ -n "$EMU_PID" ]]; then
    if kill -0 "$EMU_PID" 2>/dev/null; then
      adb emu kill >/dev/null 2>&1 || true
      kill "$EMU_PID" >/dev/null 2>&1 || true
    fi
  elif [[ "$ROOT_BRIDGE_INSTALLED" == "1" ]]; then
    teardown_root_bridge
  fi
  rm -rf "$WORKDIR"
}
trap cleanup EXIT

require_file() {
  if [[ ! -f "$1" ]]; then
    echo "Error: required file not found: $1" >&2
    exit 1
  fi
}

require_file "$RESTOID_APK"
require_file "$RESTOID_TEST_APK"
require_file "$FIXTURE_APK"

if [[ "$E2E_MODE" != "root" && "$E2E_MODE" != "shizuku" ]]; then
  echo "Error: E2E_MODE must be 'root' or 'shizuku' (got '$E2E_MODE')" >&2
  exit 1
fi
if [[ "$E2E_MODE" == "shizuku" ]]; then
  require_file "$SHIZUKU_APK"
fi

if [[ -z "$AVD_NAME" && "$ALLOW_DEVICE_DATA_MUTATION" != "1" ]]; then
  echo "Error: AVD_NAME is unset. Running this E2E suite without a wiped AVD mutates live device data (Contacts, Call Logs, SMS, Calendar, Settings, Wi-Fi, Health Connect, /data/adb, and in shizuku mode /data/user_de/0/com.android.shell/shizuku.json)." >&2
  echo "Set AVD_NAME=<avd> (recommended) or pass ALLOW_DEVICE_DATA_MUTATION=1 on a dedicated test device." >&2
  exit 1
fi

if [[ -n "$AVD_NAME" ]]; then
  # Always bind ADB to the dedicated emulator port we launch so an existing ANDROID_SERIAL
  # or attached physical device can never be targeted or mutated.
  export ANDROID_SERIAL="emulator-${E2E_EMU_PORT}"
fi

read_boot_id() {
  timeout 10 adb shell cat /proc/sys/kernel/random/boot_id 2>/dev/null | tr -d '\r\n' || true
}

# Pass the boot id read before a reboot so the old boot's sys.boot_completed=1 is not mistaken for the new one.
wait_for_boot() {
  local previous_boot_id="${1:-}"
  echo "==> Waiting for Android boot..."
  local deadline=$((SECONDS + 240))
  while (( SECONDS < deadline )); do
    if [[ -n "$EMU_PID" ]] && ! kill -0 "$EMU_PID" 2>/dev/null; then
      echo "Error: emulator process exited before completing boot" >&2
      if [[ -n "$EMU_LOG_FILE" && -f "$EMU_LOG_FILE" ]]; then
        tail -n 50 "$EMU_LOG_FILE" >&2 || true
      fi
      return 1
    fi
    local state
    state="$(timeout 10 adb get-state 2>/dev/null | tr -d '\r\n' || true)"
    if [[ "$state" == "device" ]]; then
      local boot_done boot_id=""
      boot_done="$(timeout 10 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r\n' || true)"
      if [[ -n "$previous_boot_id" ]]; then
        boot_id="$(read_boot_id)"
      fi
      if [[ "$boot_done" == "1" ]] \
        && [[ -z "$previous_boot_id" || ( -n "$boot_id" && "$boot_id" != "$previous_boot_id" ) ]] \
        && timeout 10 adb shell pm path android >/dev/null 2>&1 \
        && timeout 10 adb shell '[ -d /storage/emulated/0/Android ]' >/dev/null 2>&1; then
        echo "==> Device booted."
        return 0
      fi
    fi
    sleep 2
  done
  echo "Error: timed out waiting for Android boot" >&2
  return 1
}

start_emulator() {
  local extra_flags=("$@")
  if adb -s "$ANDROID_SERIAL" get-state >/dev/null 2>&1; then
    echo "Error: target serial '$ANDROID_SERIAL' is already online; set E2E_EMU_PORT to a free even port." >&2
    exit 1
  fi
  VM_NUM=$((VM_NUM + 1))
  EMU_LOG_FILE="$WORKDIR/emulator-${SECONDS}.log"
  echo "==> Starting AVD '$AVD_NAME' on $ANDROID_SERIAL (${extra_flags[*]:-normal})..."
  "$ANDROID_HOME/emulator/emulator" \
    -avd "$AVD_NAME" \
    -port "$E2E_EMU_PORT" \
    "${extra_flags[@]}" \
    -no-window -no-audio -no-boot-anim \
    -gpu swiftshader_indirect \
    -cores 4 -memory 6144 \
    -no-snapshot \
    >"$EMU_LOG_FILE" 2>&1 &
  EMU_PID=$!
  wait_for_boot
}

stop_emulator() {
  collect_logs
  echo "==> Stopping AVD '$AVD_NAME'..."
  adb emu kill >/dev/null 2>&1 || true
  if [[ -n "$EMU_PID" ]]; then
    local deadline=$((SECONDS + 60))
    while kill -0 "$EMU_PID" 2>/dev/null && (( SECONDS < deadline )); do
      sleep 1
    done
    kill -9 "$EMU_PID" >/dev/null 2>&1 || true
    wait "$EMU_PID" 2>/dev/null || true
    EMU_PID=""
  fi
  ROOT_BRIDGE_INSTALLED=0
  ROOT_BRIDGE_MOUNTED=0
  ROOT_BRIDGE_MOUNT_PATH=""
}

setup_root_bridge() {
  if [[ -z "$E2E_SU_BIN" ]]; then
    return 0
  fi
  require_file "$E2E_SU_BIN"
  echo "==> Installing e2e-su-bridge via adb root (SELinux stays Enforcing)..."
  local attempt adb_uid=""
  for attempt in 1 2 3 4 5; do
    adb root >/dev/null 2>&1 || true
    sleep 2
    timeout 30 adb wait-for-device || true
    adb_uid="$(timeout 10 adb shell id -u 2>/dev/null | tr -d '\r\n' || true)"
    if [[ "$adb_uid" == "0" ]]; then
      break
    fi
    echo "==> adb root attempt $attempt did not settle as uid=0 (got '$adb_uid'); retrying..."
  done
  if [[ "$adb_uid" != "0" ]]; then
    echo "Error: adbd did not switch to root (uid='$adb_uid')" >&2
    exit 1
  fi
  ROOT_BRIDGE_MOUNT_PATH="$(adb shell '
    if [ -d /system/xbin ]; then
      echo /system/xbin
    elif [ -e /system/bin/su ]; then
      echo /system/bin/su
    fi
  ' | tr -d '\r\n')"
  if [[ -z "$ROOT_BRIDGE_MOUNT_PATH" ]]; then
    echo "Error: No su mount path found" >&2
    exit 1
  fi
  ROOT_BRIDGE_INSTALLED=1
  adb push "$E2E_SU_BIN" /data/local/tmp/e2e-su >/dev/null
  adb shell "
    set -eu
    chmod 0755 /data/local/tmp/e2e-su
    chcon u:object_r:system_file:s0 /data/local/tmp/e2e-su
    pkill -x e2e-su >/dev/null 2>&1 || true
    setsid /data/local/tmp/e2e-su --e2e-server </dev/null >/dev/null 2>&1 &
    sleep 1
    if [ '$ROOT_BRIDGE_MOUNT_PATH' = '/system/xbin' ]; then
      # /system/xbin is 0750 root:shell on AOSP userdebug, so mount a 0755 tmpfs there for app UIDs.
      mount -t tmpfs -o mode=0755 tmpfs /system/xbin
      chcon u:object_r:system_file:s0 /system/xbin
      cp /data/local/tmp/e2e-su /system/xbin/su
      chmod 0755 /system/xbin/su
      chcon u:object_r:system_file:s0 /system/xbin/su
    else
      mount --bind /data/local/tmp/e2e-su '$ROOT_BRIDGE_MOUNT_PATH'
    fi
  "
  ROOT_BRIDGE_MOUNTED=1
  local enforce_mode uid_out
  enforce_mode="$(adb shell getenforce | tr -d '\r\n')"
  uid_out="$(adb shell "run-as $RESTOID_PKG sh -c 'echo id | su'" 2>&1 | tr -d '\r\n' || true)"
  echo "==> SELinux=$enforce_mode | app su -> $uid_out"
  if [[ "$uid_out" != *"uid=0(root)"* ]]; then
    echo "Error: app could not obtain root via e2e-su-bridge" >&2
    exit 1
  fi
}

setup_shizuku() {
  echo "==> Setting up Shizuku (non-root, shell UID 2000)..."
  local adb_uid
  adb_uid="$(timeout 10 adb shell id -u 2>/dev/null | tr -d '\r\n' || true)"
  if [[ "$adb_uid" == "0" ]]; then
    adb unroot >/dev/null 2>&1 || true
    sleep 2
    timeout 30 adb wait-for-device || true
    adb_uid="$(timeout 10 adb shell id -u 2>/dev/null | tr -d '\r\n' || true)"
  fi
  if [[ "$adb_uid" != "2000" ]]; then
    echo "Error: expected adbd as shell (uid=2000) for shizuku mode, got '$adb_uid'" >&2
    exit 1
  fi

  adb install -r "$SHIZUKU_APK"

  local apk_path apk_dir starter_bin
  apk_path="$(adb shell pm path "$SHIZUKU_PKG" | head -n 1 | cut -d: -f2 | tr -d '\r\n')"
  if [[ -z "$apk_path" ]]; then
    echo "Error: failed to resolve APK path for $SHIZUKU_PKG" >&2
    exit 1
  fi
  apk_dir="$(dirname "$apk_path")"
  starter_bin="$(adb shell "ls '$apk_dir'/lib/*/libshizuku.so 2>/dev/null | head -n 1" | tr -d '\r\n')"
  if [[ -z "$starter_bin" ]]; then
    echo "Error: libshizuku.so not found under $apk_dir/lib" >&2
    exit 1
  fi

  local restoid_uid
  restoid_uid="$(adb shell "pm list packages -U '$RESTOID_PKG'" | sed -n -E "s/^package:${RESTOID_PKG//./\\.}[[:space:]]+uid:([0-9]+).*/\1/p" | head -n 1 | tr -d '\r\n')"
  if [[ -z "$restoid_uid" ]]; then
    echo "Error: failed to resolve UID for $RESTOID_PKG" >&2
    exit 1
  fi
  echo "==> Pre-authorizing $RESTOID_PKG (uid=$restoid_uid) in /data/user_de/0/com.android.shell/shizuku.json..."
  adb shell "printf '%s\n' '{\"version\":2,\"packages\":[{\"uid\":${restoid_uid},\"flags\":2,\"packages\":[\"${RESTOID_PKG}\"]}]}' > /data/user_de/0/com.android.shell/shizuku.json"

  echo "==> Starting Shizuku server via $starter_bin..."
  adb shell "$starter_bin"

  local server_pid=""
  local attempt
  for attempt in 1 2 3 4 5 6 7 8 9 10; do
    server_pid="$(adb shell "ps -A | grep shizuku_server | awk '{print \$2}' | head -n 1" 2>/dev/null | tr -d '\r\n' || true)"
    if [[ -n "$server_pid" ]]; then
      break
    fi
    sleep 1
  done
  if [[ -z "$server_pid" ]]; then
    echo "Error: shizuku_server did not start" >&2
    exit 1
  fi
  echo "==> shizuku_server running (pid=$server_pid)"

  adb shell "pm grant --user 0 $RESTOID_PKG moe.shizuku.manager.permission.API_V23" || true
  # Grant REQUEST_INSTALL_PACKAGES before launching instrumentation so Restoid spawns with ext_obb_rw (GID 1079).
  adb shell "cmd appops set --user 0 $RESTOID_PKG REQUEST_INSTALL_PACKAGES allow"
}

setup_privilege_mode() {
  if [[ "$E2E_MODE" == "shizuku" ]]; then
    setup_shizuku
  else
    setup_root_bridge
  fi
}

# Runs `am instrument` for one class spec and fails unless exactly expected_tests tests ran and passed.
run_test_class() {
  local name="$1"
  local class_spec="$2"
  local expected_tests="$3"
  shift 3
  local out_file="$WORKDIR/inst-${name}.log"
  local inst_rc=0
  timeout "$E2E_INSTRUMENT_TIMEOUT" adb shell am instrument -w -r \
    "$@" \
    -e class "$class_spec" \
    "$RESTOID_TEST_PKG/androidx.test.runner.AndroidJUnitRunner" \
    | tee "$out_file" || inst_rc=$?
  if [[ -n "$E2E_ARTIFACT_DIR" ]]; then
    mkdir -p "$E2E_ARTIFACT_DIR"
    cp "$out_file" "$E2E_ARTIFACT_DIR/" || true
  fi
  if [[ "$inst_rc" -eq 124 ]]; then
    echo "Error: instrumentation $name timed out after ${E2E_INSTRUMENT_TIMEOUT}s" >&2
    exit 1
  fi
  # AndroidJUnitRunner still prints "OK (N tests)" for ignored (-3) and assumption-failed (-4) tests.
  if [[ "$inst_rc" -ne 0 ]] || grep -q "FAILURES!!!" "$out_file" \
    || grep -Eq '^INSTRUMENTATION_STATUS_CODE: -(3|4)' "$out_file" \
    || ! grep -Eq "^OK \\(${expected_tests} tests?\\)" "$out_file"; then
    echo "Error: instrumentation $name failed or skipped tests (exit=$inst_rc)" >&2
    exit 1
  fi
}

run_instrumentation() {
  local test_method="$1"
  local audit_device_path="$2"
  shift 2
  echo "==> Running AppBackupRestoreE2eTest#$test_method..."
  run_test_class "$test_method" "io.github.hddq.restoid.e2e.AppBackupRestoreE2eTest#$test_method" 1 \
    -e e2e true \
    -e e2e_mode "$E2E_MODE" \
    -e repo_path "$DEVICE_REPO_PATH" \
    -e device_manifest_path "$DEVICE_MANIFEST_PATH" \
    -e audit_path "$audit_device_path" \
    "$@"
}

grant_restoid_device_data_permissions() {
  echo "==> Granting device-data runtime permissions and storage access to $RESTOID_PKG..."
  local perm
  for perm in \
    android.permission.READ_CONTACTS \
    android.permission.WRITE_CONTACTS \
    android.permission.READ_CALL_LOG \
    android.permission.WRITE_CALL_LOG \
    android.permission.READ_SMS \
    android.permission.READ_CALENDAR \
    android.permission.WRITE_CALENDAR; do
    adb shell "pm grant --user 0 $RESTOID_PKG $perm"
  done
  adb shell "cmd appops set --user 0 $RESTOID_PKG MANAGE_EXTERNAL_STORAGE allow"
}

broadcast_fixture() {
  local action="$1"
  shift
  adb shell am broadcast \
    -a "$action" \
    -n "$FIXTURE_PKG/.E2eCommandReceiver" \
    -f 0x01000020 \
    "$@"
}

# ── Stage 1: VM #1 — Seed, Backup, Snapshot Contract & In-place Restore ──────
if [[ -n "$AVD_NAME" ]]; then
  start_emulator -wipe-data
else
  wait_for_boot
fi

echo "==> Installing Restoid debug, androidTest, and fixture APKs on VM #1..."
adb install -r "$RESTOID_APK"
adb install -r "$RESTOID_TEST_APK"
adb uninstall "$FIXTURE_PKG" >/dev/null 2>&1 || true
adb install -r -i "$EXPECTED_INSTALLER" "$FIXTURE_APK"

setup_privilege_mode
grant_restoid_device_data_permissions

echo "==> Configuring runtime permissions, special access, and accessibility on fixture app..."
adb shell "pm grant --user 0 $FIXTURE_PKG android.permission.READ_CONTACTS"
adb shell "pm grant --user 0 $FIXTURE_PKG android.permission.POST_NOTIFICATIONS" || true
adb shell "pm grant --user 0 $FIXTURE_PKG android.permission.health.READ_STEPS" || true
adb shell "pm grant --user 0 $FIXTURE_PKG android.permission.health.WRITE_STEPS" || true
adb shell "pm grant --user 0 $FIXTURE_PKG android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND" || true
adb shell "cmd appops set --user 0 $FIXTURE_PKG MANAGE_EXTERNAL_STORAGE allow"
adb shell "cmd appops set --user 0 $FIXTURE_PKG GET_USAGE_STATS allow"
adb shell "dumpsys deviceidle whitelist +$FIXTURE_PKG"
adb shell "settings put --user 0 secure enabled_accessibility_services $FIXTURE_PKG/$FIXTURE_PKG.E2eAccessibilityService"
adb shell "settings put --user 0 secure accessibility_enabled 1"

echo "==> Seeding fixture app data..."
SEED_OUT="$(broadcast_fixture "$FIXTURE_PKG.ACTION_SEED")"
echo "$SEED_OUT"
if [[ "$SEED_OUT" != *"result=-1"* ]]; then
  echo "Error: ACTION_SEED failed" >&2
  exit 1
fi
MANIFEST_B64="$(printf '%s\n' "$SEED_OUT" | sed -n 's/.*data="\([^"]*\)".*/\1/p' | tail -n 1)"
if [[ -z "$MANIFEST_B64" ]]; then
  echo "Error: failed to parse manifest_b64 from ACTION_SEED output" >&2
  exit 1
fi

STAGE1_EXTRA_ARGS=()
if [[ -z "$AVD_NAME" ]]; then
  STAGE1_EXTRA_ARGS+=(-e clear_after_stage1 true)
fi

run_instrumentation stage1_backupAndInPlaceRestore "$STAGE1_AUDIT_PATH" \
  -e manifest_b64 "$MANIFEST_B64" \
  ${STAGE1_EXTRA_ARGS[@]+"${STAGE1_EXTRA_ARGS[@]}"}

echo "==> Pulling restic repository and device-data manifest from VM #1..."
adb pull "$DEVICE_REPO_PATH" "$WORKDIR/repo" >/dev/null
adb pull "$DEVICE_MANIFEST_PATH" "$WORKDIR/device-manifest.json" >/dev/null
if [[ -n "$E2E_ARTIFACT_DIR" ]]; then
  mkdir -p "$E2E_ARTIFACT_DIR"
  cp "$WORKDIR/device-manifest.json" "$E2E_ARTIFACT_DIR/" || true
fi

# ── Stage 2: Fresh Wiped VM #2 — Clean-Flash Full Restore ────────────────────
if [[ -n "$AVD_NAME" ]]; then
  stop_emulator
  start_emulator -wipe-data
else
  echo "==> Simulating clean install on physical device (uninstalling fixture + Restoid)..."
  adb uninstall "$FIXTURE_PKG"
  adb uninstall "$RESTOID_PKG"
  adb uninstall "$RESTOID_TEST_PKG" >/dev/null 2>&1 || true
  adb shell "rm -rf $DEVICE_REPO_PATH"
fi

echo "==> Installing fresh Restoid and pushing restic repository on VM #2..."
adb install -r "$RESTOID_APK"
adb install -r "$RESTOID_TEST_APK"

setup_privilege_mode
grant_restoid_device_data_permissions

chmod -R u+rwX "$WORKDIR/repo"
adb push "$WORKDIR/repo" "$DEVICE_REPO_PATH" >/dev/null
adb push "$WORKDIR/device-manifest.json" "$DEVICE_MANIFEST_PATH" >/dev/null
adb shell "[ -f $DEVICE_REPO_PATH/config ]" || {
  echo "Error: expected $DEVICE_REPO_PATH/config after adb push" >&2
  exit 1
}

run_instrumentation stage2_cleanFlashRestore "$STAGE2_AUDIT_PATH" \
  -e manifest_b64 "$MANIFEST_B64" \
  -e expected_installer "$EXPECTED_INSTALLER"

# ── Stage 3: Reboot VM #2 & Verify Restored SSAID (root only) ────────────────
if [[ "$E2E_MODE" == "shizuku" ]]; then
  echo "==> E2E_MODE=shizuku; skipping post-reboot SSAID verification (SSAID is root-only)."
elif [[ "$SKIP_REBOOT" != "1" ]]; then
  echo "==> Rebooting VM #2 to verify restored SSAID..."
  PRE_REBOOT_BOOT_ID="$(read_boot_id)"
  if [[ -z "$PRE_REBOOT_BOOT_ID" ]]; then
    echo "Error: failed to read boot_id before reboot" >&2
    exit 1
  fi
  adb reboot
  wait_for_boot "$PRE_REBOOT_BOOT_ID"
  VERIFY_OUT="$(broadcast_fixture "$FIXTURE_PKG.ACTION_VERIFY" \
    --es manifest_b64 "$MANIFEST_B64" \
    --ez check_ssaid true)"
  echo "$VERIFY_OUT"
  if [[ "$VERIFY_OUT" != *"result=-1"* ]] || [[ "$VERIFY_OUT" != *'data="OK"'* ]]; then
    echo "Error: Post-reboot SSAID verification failed" >&2
    exit 1
  fi
  # adb root and the e2e-su-bridge server do not survive the reboot.
  setup_root_bridge
else
  echo "==> SKIP_REBOOT=1; skipping post-reboot SSAID verification."
fi

if [[ "$E2E_MODE" == "root" ]]; then
  echo "==> Running root-only work instrumentation tests..."
  run_test_class root-work-tests \
    "io.github.hddq.restoid.work.DirectCustomRestoreInstrumentationTest,io.github.hddq.restoid.work.FailedBackupRetentionInstrumentationTest" \
    2
fi

echo "==> All app backup & restore E2E checks passed!"
