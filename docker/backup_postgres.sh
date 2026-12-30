#!/bin/sh
# Skrip cadangan PostgreSQL terkompresi gzip dengan retensi 14 hari.
set -eu

mkdir -p ./backups
TIMESTAMP="$(date -u +%Y%m%dT%H%M%SZ)"
DB_USER_VALUE="${DB_USER:-cashflow}"
DB_NAME_VALUE="${DB_NAME:-cashflow}"
OUTPUT_FILE="./backups/pg_${TIMESTAMP}.sql.gz"

docker compose exec -T postgres pg_dump -U "${DB_USER_VALUE}" "${DB_NAME_VALUE}" | gzip > "${OUTPUT_FILE}"
find ./backups -name "pg_*.sql.gz" -type f -mtime +14 -delete
echo "Backup saved to ${OUTPUT_FILE}"
