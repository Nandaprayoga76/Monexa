"""Konfigurasi Django 5.2 LTS berbasis PostgreSQL dan variabel lingkungan."""

from __future__ import annotations

import os
import sys
from pathlib import Path
from urllib.parse import parse_qs, quote, unquote, urlparse

BACKEND_DIR = Path(__file__).resolve().parent.parent
WORKSPACE_ROOT = BACKEND_DIR.parent
ENV_FILE_PATH = WORKSPACE_ROOT / ".env"

if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))


def _load_env_file(path: Path) -> None:
    if not path.is_file():
        return
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        key = key.strip()
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in ("'", '"'):
            value = value[1:-1]
        if key and key not in os.environ:
            os.environ[key] = value


_load_env_file(ENV_FILE_PATH)

APP_NAME = os.environ.get("APP_NAME", "Monexa").strip() or "Monexa"
APP_ENV = os.environ.get("APP_ENV", "development").strip().lower()
IS_PRODUCTION = APP_ENV == "production"

_demo_flag = os.environ.get("ENABLE_DEMO_ENDPOINTS")
if _demo_flag is None:
    ENABLE_DEMO_ENDPOINTS = not IS_PRODUCTION
else:
    ENABLE_DEMO_ENDPOINTS = _demo_flag.strip().lower() == "true"

SECRET_KEY = os.environ.get("DJANGO_SECRET_KEY", "").strip() or "dev-insecure-change-me"
JWT_SECRET_KEY = os.environ.get("JWT_SECRET_KEY", "").strip() or SECRET_KEY
JWT_ACCESS_TTL_MINUTES = int(os.environ.get("JWT_ACCESS_TTL_MINUTES", "30"))
JWT_REFRESH_TTL_DAYS = int(os.environ.get("JWT_REFRESH_TTL_DAYS", "14"))

_debug_flag = os.environ.get("DEBUG")
if _debug_flag is None:
    DEBUG = not IS_PRODUCTION
else:
    DEBUG = _debug_flag.strip().lower() == "true"

ALLOWED_HOSTS = [
    host.strip()
    for host in os.environ.get("ALLOWED_HOSTS", "localhost,127.0.0.1,testserver").split(",")
    if host.strip()
]

INSTALLED_APPS = [
    "django.contrib.admin",
    "django.contrib.auth",
    "django.contrib.contenttypes",
    "django.contrib.sessions",
    "django.contrib.messages",
    "django.contrib.staticfiles",
    "core",
]

MIDDLEWARE = [
    "django.middleware.security.SecurityMiddleware",
    "django.contrib.sessions.middleware.SessionMiddleware",
    "django.middleware.common.CommonMiddleware",
    "django.middleware.csrf.CsrfViewMiddleware",
    "django.contrib.auth.middleware.AuthenticationMiddleware",
    "django.contrib.messages.middleware.MessageMiddleware",
    "django.middleware.clickjacking.XFrameOptionsMiddleware",
]

ROOT_URLCONF = "config.urls"

TEMPLATES = [
    {
        "BACKEND": "django.template.backends.django.DjangoTemplates",
        "DIRS": [],
        "APP_DIRS": True,
        "OPTIONS": {
            "context_processors": [
                "django.template.context_processors.request",
                "django.contrib.auth.context_processors.auth",
                "django.contrib.messages.context_processors.messages",
            ],
        },
    },
]

WSGI_APPLICATION = "config.wsgi.application"
ASGI_APPLICATION = "config.asgi.application"


def _build_database_url(
    user: str,
    password: str,
    host: str,
    port: str,
    name: str,
    sslmode: str | None = None,
) -> str:
    encoded_user = quote(user, safe="")
    encoded_password = quote(password, safe="")
    credentials = f"{encoded_user}:{encoded_password}@" if encoded_password else f"{encoded_user}@"
    url = f"postgresql://{credentials}{host}:{port}/{quote(name, safe='')}"
    if sslmode:
        url = f"{url}?sslmode={quote(sslmode, safe='')}"
    return url


def _build_database_config() -> tuple[str, dict[str, object]]:
    database_url = os.environ.get("DATABASE_URL", "").strip()
    if database_url:
        parsed = urlparse(database_url)
        query_params = parse_qs(parsed.query)
        options = {key: vals[-1] for key, vals in query_params.items() if vals}
        config: dict[str, object] = {
            "ENGINE": "django.db.backends.postgresql",
            "NAME": unquote(parsed.path.lstrip("/")),
            "USER": unquote(parsed.username or ""),
            "PASSWORD": unquote(parsed.password or ""),
            "HOST": parsed.hostname or "127.0.0.1",
            "PORT": str(parsed.port or 5432),
        }
        if options:
            config["OPTIONS"] = options
        return database_url, config

    db_name = os.environ.get("DB_NAME", "").strip() or "postgres"
    db_user = os.environ.get("DB_USER", "").strip() or "postgres"
    db_password = (os.environ.get("DB_PASS") or os.environ.get("DB_PASSWORD") or "").strip()
    db_host = os.environ.get("DB_HOST", "127.0.0.1").strip() or "127.0.0.1"
    db_port = os.environ.get("DB_PORT", "5432").strip() or "5432"
    db_sslmode = os.environ.get("DB_SSLMODE", "").strip() or None

    constructed_url = _build_database_url(
        user=db_user,
        password=db_password,
        host=db_host,
        port=db_port,
        name=db_name,
        sslmode=db_sslmode,
    )
    config = {
        "ENGINE": "django.db.backends.postgresql",
        "NAME": db_name,
        "USER": db_user,
        "PASSWORD": db_password,
        "HOST": db_host,
        "PORT": db_port,
    }
    if db_sslmode:
        config["OPTIONS"] = {"sslmode": db_sslmode}
    return constructed_url, config


DATABASE_URL, _default_db_config = _build_database_config()

DATABASES = {
    "default": _default_db_config,
}

AUTH_USER_MODEL = "core.User"

AUTH_PASSWORD_VALIDATORS = [
    {"NAME": "django.contrib.auth.password_validation.UserAttributeSimilarityValidator"},
    {"NAME": "django.contrib.auth.password_validation.MinimumLengthValidator"},
    {"NAME": "django.contrib.auth.password_validation.CommonPasswordValidator"},
    {"NAME": "django.contrib.auth.password_validation.NumericPasswordValidator"},
]

LANGUAGE_CODE = "en-us"
# Seluruh cap waktu audit disimpan sebagai UTC (TIMESTAMPTZ).
TIME_ZONE = "UTC"
USE_I18N = True
USE_TZ = True

STATIC_URL = "static/"
DEFAULT_AUTO_FIELD = "django.db.models.BigAutoField"
