#!/usr/bin/env bash
set -euo pipefail

DB_PATH="${DATABASE_PATH:-/opt/stock-engine/data/stock_engine.db}"
BACKUP_DIR="${BACKUP_DIR:-/opt/stock-engine/backups}"
RETENTION_DAYS="${RETENTION_DAYS:-30}"

mkdir -p "$BACKUP_DIR"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
OUT_FILE="${BACKUP_DIR}/stock_engine_${STAMP}.db"

sqlite3 "$DB_PATH" ".backup '${OUT_FILE}'"
gzip -f "$OUT_FILE"

find "$BACKUP_DIR" -name 'stock_engine_*.db.gz' -type f -mtime +"$RETENTION_DAYS" -delete
echo "Backup created: ${OUT_FILE}.gz"
