#!/usr/bin/env bash
# scripts/backup_sgsra.sh - respaldo diario de sgsra_db (A.6.2)
set -euo pipefail
BACKUP_DIR="${BACKUP_DIR:-/var/backups/sgsra}"
RETENCION_DIAS="${RETENCION_DIAS:-7}"
FECHA=$(date +%Y%m%d_%H%M)
mkdir -p "$BACKUP_DIR"
pg_dump "$DATABASE_URL" -Fc -f "$BACKUP_DIR/sgsra_db_$FECHA.dump"
pg_restore --list "$BACKUP_DIR/sgsra_db_$FECHA.dump" > /dev/null
find "$BACKUP_DIR" -name 'sgsra_db_*.dump' -mtime +"$RETENCION_DIAS" -delete
echo "$(date '+%F %T') INFO respaldo sgsra_db_$FECHA.dump OK" >> "$BACKUP_DIR/backup.log"

# Programación con cron (crontab -e): todos los días a las 2:00 a. m.
# 0 2 * * * /opt/sgsra/scripts/backup_sgsra.sh >> /var/log/sgsra_backup.log 2>&1
