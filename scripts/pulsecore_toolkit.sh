#!/usr/bin/env bash
# ==============================================================================
# PulseCore Android System Management & RAM Cleaner — Companion CLI Script
# Works over ADB (no root needed!) OR directly on-device via Termux / Root shell
# Repository: https://github.com/MNTGXO/Ram-clean-android
# License: Apache-2.0
# ==============================================================================
set -euo pipefail

if [[ -t 1 ]]; then
  CYAN=$'\033[0;36m'
  GREEN=$'\033[0;32m'
  YELLOW=$'\033[1;33m'
  RED=$'\033[0;31m'
  VIOLET=$'\033[0;35m'
  BOLD=$'\033[1m'
  RESET=$'\033[0m'
else
  CYAN='' GREEN='' YELLOW='' RED='' VIOLET='' BOLD='' RESET=''
fi

MODE="adb"
SERIAL=""
WHITELIST_DEFAULT="com.mntgxo.pulsecore com.android.systemui com.android.phone com.whatsapp org.telegram.messenger"

usage() {
  cat <<EOF
${BOLD}${CYAN}PulseCore Companion CLI Toolkit${RESET}

Usage:
  $0 [options] <command> [args]

Options:
  --local              Run directly on Android device (Termux / adb shell)
  --serial <id>        Target specific ADB device serial
  -h, --help           Show this help menu

Commands:
  status               Live device, RAM, Swap/zRAM, Battery, Storage & Thermal report
  top [N]              List top N RAM-consuming processes via dumpsys meminfo (default: 15)
  clean [gentle|deep]  Clean RAM & stop non-whitelisted background user apps (real MB delta)
  stop <pkg>           Force-stop a specific package safely
  restrict <pkg>       Prevent zombie background auto-restart via appops
  unrestrict <pkg>     Restore default background execution for package
  freeze <pkg>         Disable user app (pm disable-user --user 0)
  thaw <pkg>           Re-enable disabled app
  speed <scale>        Set window/transition/animator scales (0, 0.5, 1.0)
  doze <on|off>        Force or exit deep Android Doze mode
  drop-caches          Drop kernel page/dentry/inode caches (requires root su)
  zram                 Show zRAM compression ratio & vm.swappiness
  snapshot <file>      Save memory snapshot JSON/TSV for later diffing
  diff <f1> <f2>       Compare two saved memory snapshots and rank RAM growth
  watch-zombies <sec>  Watch stopped apps for silent background respawns
  grant-app            Grant PulseCore Usage Stats permission via ADB
  install <apk>        Install/update PulseCore APK cleanly

Examples:
  $0 status
  $0 top 20
  $0 clean deep
  $0 speed 0.5
  $0 restrict com.example.heavyapp
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --local) MODE="local"; shift ;;
    --serial) SERIAL="$2"; shift 2 ;;
    -h|--help) usage; exit 0 ;;
    *) break ;;
  esac
done

CMD="${1:-status}"
shift || true

validate_pkg() {
  local pkg="$1"
  if [[ ! "$pkg" =~ ^[a-zA-Z0-9._]{2,180}$ ]]; then
    echo -e "${RED}Error: Invalid package name '$pkg'${RESET}" >&2
    exit 1
  fi
}

run_sh() {
  if [[ "$MODE" == "local" ]]; then
    sh -c "$1"
  else
    if ! command -v adb >/dev/null 2>&1; then
      echo -e "${RED}Error: 'adb' not found on PATH. Use --local on-device or install Android platform-tools.${RESET}" >&2
      exit 1
    fi
    if [[ -n "$SERIAL" ]]; then
      adb -s "$SERIAL" shell "$1"
    else
      adb shell "$1"
    fi
  fi
}

get_avail_kb() {
  run_sh "awk '/^MemAvailable:/ {print \$2}' /proc/meminfo" | tr -d '\r[:space:]'
}

cmd_status() {
  echo -e "${BOLD}${CYAN}══════════════════════════════════════════════════════${RESET}"
  echo -e "${BOLD}${CYAN}  PULSECORE TELEMETRY REPORT${RESET}"
  echo -e "${BOLD}${CYAN}══════════════════════════════════════════════════════${RESET}"
  local model android sdk patch uptime_s
  model="$(run_sh 'getprop ro.product.manufacturer && echo -n " " && getprop ro.product.model' | tr '\r\n' ' ')"
  android="$(run_sh 'getprop ro.build.version.release' | tr -d '\r')"
  sdk="$(run_sh 'getprop ro.build.version.sdk' | tr -d '\r')"
  patch="$(run_sh 'getprop ro.build.version.security_patch' | tr -d '\r')"
  uptime_s="$(run_sh 'uptime' | tr -d '\r')"

  echo -e "  ${BOLD}Device:${RESET}   $model"
  echo -e "  ${BOLD}Android:${RESET}  $android (API $sdk) • Patch $patch"
  echo -e "  ${BOLD}Uptime:${RESET}  $uptime_s"
  echo ""
  echo -e "${BOLD}${VIOLET}── Memory (/proc/meminfo) ──${RESET}"
  run_sh "awk '/^(MemTotal|MemFree|MemAvailable|Buffers|Cached|SwapTotal|SwapFree|Active|SReclaimable):/ {printf \"  %-16s %8.1f MB\n\", \$1, \$2/1024}' /proc/meminfo"
  echo ""
  echo -e "${BOLD}${GREEN}── Storage (/data) ──${RESET}"
  run_sh "df -h /data"
  echo ""
  echo -e "${BOLD}${YELLOW}── Battery & Thermals ──${RESET}"
  run_sh "dumpsys battery | grep -E 'level|status|health|temperature|voltage|AC powered|USB powered'"
}

cmd_top() {
  local count="${1:-15}"
  echo -e "${BOLD}${CYAN}Top ${count} RAM Consumers (Total PSS):${RESET}"
  run_sh "dumpsys meminfo | sed -n '/Total PSS by process:/,/Total PSS by OOM adjustment:/p' | grep -E '^[[:space:]]*[0-9,]+[Kk]:' | head -n ${count}"
}

cmd_clean() {
  local level="${1:-deep}"
  local before_kb after_kb delta_mb
  before_kb="$(get_avail_kb)"
  echo -e "${CYAN}[PulseCore] Starting ${BOLD}${level}${RESET}${CYAN} clean... Baseline free: $((before_kb / 1024)) MB${RESET}"

  if [[ "$level" == "gentle" ]]; then
    run_sh "am kill-all"
  else
    local pkgs
    pkgs="$(run_sh 'pm list packages -3' | tr -d '\r' | sed 's/^package://')"
    local count=0
    while IFS= read -r pkg; do
      [[ -z "$pkg" ]] && continue
      if [[ " $WHITELIST_DEFAULT " == *" $pkg "* ]]; then
        continue
      fi
      run_sh "am force-stop $pkg" || true
      count=$((count + 1))
    done <<< "$pkgs"
    run_sh "am kill-all && pm trim-caches 999999999999" || true
    echo -e "${GREEN}  • Processed ${count} third-party packages + trimmed caches${RESET}"
  fi

  # Drop kernel caches automatically if root is accessible
  if run_sh "su -c 'id' 2>/dev/null | grep -q 'uid=0'"; then
    run_sh "su -c 'sync && echo 3 > /proc/sys/vm/drop_caches'" || true
    echo -e "${GREEN}  • Root detected: kernel page/dentry/inode caches dropped${RESET}"
  fi

  sleep 1
  after_kb="$(get_avail_kb)"
  delta_mb="$(awk "BEGIN {printf \"%.1f\", ($after_kb - $before_kb)/1024.0}")"
  echo -e "${BOLD}${GREEN}[PulseCore] Done! Free RAM: $((before_kb / 1024)) MB -> $((after_kb / 1024)) MB (Delta: ${delta_mb} MB)${RESET}"
}

cmd_snapshot() {
  local out_file="${1:-pulse_snap_$(date +%Y%m%d_%H%M%S).tsv}"
  run_sh "dumpsys meminfo | sed -n '/Total PSS by process:/,/Total PSS by OOM adjustment:/p' | grep -E '^[[:space:]]*[0-9,]+[Kk]:'" \
    | tr -d '\r' \
    | awk '{gsub(/[,Kk:]/, "", $1); print $2 "\t" $1}' \
    | awk '{sum[$1]+=$2} END {for (k in sum) print k "\t" sum[k]}' \
    | sort -k2 -nr > "$out_file"
  echo -e "${GREEN}Saved snapshot ($(wc -l < "$out_file") entries) -> ${out_file}${RESET}"
}

cmd_diff() {
  local f1="${1:?Provide baseline snapshot file}"
  local f2="${2:?Provide target snapshot file}"
  echo -e "${BOLD}${VIOLET}Memory Snapshot Diff: ${f1} -> ${f2} (Top growth in MB)${RESET}"
  awk -F'\t' '
    NR==FNR { base[$1]=$2; next }
    { cur[$1]=$2; seen[$1]=1 }
    END {
      for (k in seen) {
        d = (cur[k] - base[k]) / 1024.0
        if (d > 1.0 || d < -1.0) printf "%+8.1f MB  %-45s (%.1f -> %.1f MB)\n", d, k, base[k]/1024.0, cur[k]/1024.0
      }
      for (k in base) {
        if (!(k in seen) && base[k] > 1024) printf "%+8.1f MB  %-45s (STOPPED)\n", -base[k]/1024.0, k
      }
    }
  ' "$f1" "$f2" | sort -rn | head -n 25
}

cmd_watch_zombies() {
  local wait_sec="${1:-60}"
  echo -e "${YELLOW}Force-stopping non-whitelisted user apps, then checking respawns after ${wait_sec}s...${RESET}"
  local tmp_stopped
  tmp_stopped="$(mktemp)"
  trap 'rm -f "$tmp_stopped"' EXIT
  run_sh 'pm list packages -3' | tr -d '\r' | sed 's/^package://' | while IFS= read -r pkg; do
    [[ -z "$pkg" ]] && continue
    [[ " $WHITELIST_DEFAULT " == *" $pkg "* ]] && continue
    run_sh "am force-stop $pkg" || true
    echo "$pkg" >> "$tmp_stopped"
  done
  sleep "$wait_sec"
  echo -e "${BOLD}${RED}Zombie Apps That Auto-Restarted Within ${wait_sec}s:${RESET}"
  local running
  running="$(run_sh 'ps -A -o NAME' | tr -d '\r')"
  while IFS= read -r pkg; do
    if echo "$running" | grep -qx "$pkg"; then
      echo -e "  ${RED}↻ $pkg${RESET}  (fix: $0 restrict $pkg)"
    fi
  done < "$tmp_stopped"
}

case "$CMD" in
  status) cmd_status ;;
  top) cmd_top "${1:-15}" ;;
  clean) cmd_clean "${1:-deep}" ;;
  stop)
    validate_pkg "${1:?Package required}"
    run_sh "am force-stop $1"
    echo -e "${GREEN}Force-stopped $1${RESET}"
    ;;
  restrict)
    validate_pkg "${1:?Package required}"
    run_sh "cmd appops set $1 RUN_IN_BACKGROUND ignore && cmd appops set $1 RUN_ANY_IN_BACKGROUND ignore"
    echo -e "${GREEN}Restricted background resurrection for $1${RESET}"
    ;;
  unrestrict)
    validate_pkg "${1:?Package required}"
    run_sh "cmd appops set $1 RUN_IN_BACKGROUND allow && cmd appops set $1 RUN_ANY_IN_BACKGROUND allow"
    echo -e "${GREEN}Restored background execution for $1${RESET}"
    ;;
  freeze)
    validate_pkg "${1:?Package required}"
    run_sh "pm disable-user --user 0 $1"
    echo -e "${YELLOW}Frozen $1${RESET}"
    ;;
  thaw)
    validate_pkg "${1:?Package required}"
    run_sh "pm enable $1"
    echo -e "${GREEN}Re-enabled $1${RESET}"
    ;;
  speed)
    SCALE="${1:-0.5}"
    run_sh "settings put global window_animation_scale $SCALE && settings put global transition_animation_scale $SCALE && settings put global animator_duration_scale $SCALE"
    echo -e "${GREEN}Animation scales set to ${SCALE}x${RESET}"
    ;;
  doze)
    if [[ "${1:-on}" == "on" ]]; then
      run_sh "dumpsys deviceidle force-idle"
    else
      run_sh "dumpsys deviceidle unforce"
    fi
    ;;
  drop-caches)
    run_sh "su -c 'sync && echo 3 > /proc/sys/vm/drop_caches'"
    echo -e "${GREEN}Kernel caches dropped (level 3)${RESET}"
    ;;
  zram)
    run_sh "echo -n 'swappiness: '; cat /proc/sys/vm/swappiness 2>/dev/null || echo restricted; echo -n 'mm_stat: '; cat /sys/block/zram0/mm_stat 2>/dev/null || echo restricted"
    ;;
  snapshot) cmd_snapshot "${1:-}" ;;
  diff) cmd_diff "${1:-}" "${2:-}" ;;
  watch-zombies) cmd_watch_zombies "${1:-60}" ;;
  grant-app)
    run_sh "appops set com.mntgxo.pulsecore android:get_usage_stats allow" || true
    run_sh "appops set com.mntgxo.pulsecore.debug android:get_usage_stats allow" || true
    echo -e "${GREEN}Granted PACKAGE_USAGE_STATS to PulseCore${RESET}"
    ;;
  install)
    APK="${1:?Path to APK required}"
    adb ${SERIAL:+-s "$SERIAL"} install -r "$APK"
    ;;
  *)
    echo -e "${RED}Unknown command: $CMD${RESET}"
    usage
    exit 1
    ;;
esac
