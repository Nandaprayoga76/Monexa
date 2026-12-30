#!/bin/sh
# Skrip startup container backend: migrasi PostgreSQL, seed akun demo bila aktif, lalu Gunicorn.
set -eu

python /app/backend/manage.py migrate --noinput

if [ "${ENABLE_DEMO_ENDPOINTS:-false}" = "true" ]; then
    python /app/backend/manage.py seed_demo_users
fi

exec gunicorn config.wsgi:application \
    --chdir /app/backend \
    --bind "0.0.0.0:${PORT:-8000}" \
    --workers "${GUNICORN_WORKERS:-2}" \
    --threads "${GUNICORN_THREADS:-4}" \
    --timeout "${GUNICORN_TIMEOUT:-60}" \
    --access-logfile - \
    --error-logfile -
