#!/bin/sh
# Skrip cadangan PostgreSQL terkompresi gzip dengan validasi dump dan retensi 14 hari.
set -eu

mkdir -p ./backups
TIMESTAMP="$(date -u +%Y%m%dT%H%M%SZ)"
DB_USER_VALUE="${DB_USER:-cashflow}"
DB_NAME_VALUE="${DB_NAME:-cashflow}"
OUTPUT_FILE="./backups/pg_${TIMESTAMP}.sql.gz"
TMP_SQL="$(mktemp "./backups/.pg_${TIMESTAMP}.XXXXXX.sql")"
TMP_GZ="${OUTPUT_FILE}.tmp"

cleanup() {
    rm -f "${TMP_SQL}" "${TMP_GZ}"
}
trap cleanup EXIT INT TERM

if ! docker compose exec -T postgres pg_dump -U "${DB_USER_VALUE}" "${DB_NAME_VALUE}" > "${TMP_SQL}"; then
    echo "Backup failed: pg_dump returned non-zero status." >&2
    exit 1
fi

if [ ! -s "${TMP_SQL}" ]; then
    echo "Backup failed: pg_dump produced empty output." >&2
    exit 1
fi

gzip -c "${TMP_SQL}" > "${TMP_GZ}"
mv "${TMP_GZ}" "${OUTPUT_FILE}"
rm -f "${TMP_SQL}"

find ./backups -name "pg_*.sql.gz" -type f -mtime +14 -delete
echo "Backup saved to ${OUTPUT_FILE}"
