#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

TASK="${1:-status}"
ARG1="${2:-}"
ARG2="${3:-}"
LOG_DIR="$HOME/.jojo_logs"
mkdir -p "$LOG_DIR"
LOG_FILE="$LOG_DIR/run_$(date +%Y%m%d_%H%M%S).log"

{
  echo "[$(date)] Jojo Auto Task: $TASK"
  case "$TASK" in
    status)
      uname -a
      id
      ;;
    netcheck)
      ip addr || ifconfig || true
      ;;
    geo)
      echo "Koordinat otomatis dari Jojo: lat=$ARG1 lon=$ARG2"
      echo "$ARG1,$ARG2" >> "$LOG_DIR/geo_history.csv"
      ;;
    *)
      echo "Task tidak dikenal: $TASK"
      ;;
  esac
  echo "[$(date)] Selesai."
} | tee -a "$LOG_FILE"
