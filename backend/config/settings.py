"""Konfigurasi Django 5.2 LTS berbasis PostgreSQL dan variabel lingkungan."""

from __future__ import annotations

import os
import sys
from pathlib import Path
from urllib.parse import parse_qs, quote, unquote, urlparse

BACKEND_DIR = Path(__file__).resolve().parent.parent
WORKSPACE_ROOT = BACKEND_DIR.parent
MIN_SECRET_KEY_BYTES = 32
DEV_INSECURE_SECRET_FALLBACK = "dev-insecure-local-only-change-me-32b"

if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))


def _resolve_env_file_path() -> Path | None:
    raw_path = os.environ.get("DJANGO_ENV_FILE")
    if raw_path is None:
        return WORKSPACE_ROOT / ".env"
    cleaned = raw_path.strip()
    return Path(cleaned) if cleaned else None


ENV_FILE_PATH = _resolve_env_file_path()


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


if ENV_FILE_PATH is not None:
    _load_env_file(ENV_FILE_PATH)

APP_NAME = os.environ.get("APP_NAME", "Monexa").strip() or "Monexa"
APP_ENV = os.environ.get("APP_ENV", "development").strip().lower()
IS_PRODUCTION = APP_ENV == "production"


def _read_bool(name: str, default: bool) -> bool:
    raw = os.environ.get(name)
    if raw is None:
        return default
    return raw.strip().lower() == "true"


# Kebijakan endpoint demo (/api/demo/* otomatis nonaktif di production kecuali diset true)
ENABLE_DEMO_ENDPOINTS = _read_bool("ENABLE_DEMO_ENDPOINTS", default=not IS_PRODUCTION)

# Konfigurasi rantai failover LLM 4-tier server-side (kunci API tidak pernah dikirim ke klien).
DEEPSEEK_API_KEY = os.environ.get("DEEPSEEK_API_KEY", "").strip()
DEEPSEEK_BASE_URL = (
    os.environ.get("DEEPSEEK_BASE_URL", "https://api.deepseek.com/v1").strip().rstrip("/")
    or "https://api.deepseek.com/v1"
)
DEEPSEEK_MODEL = os.environ.get("DEEPSEEK_MODEL", "deepseek-flash").strip() or "deepseek-flash"

GEMINI_API_KEY = os.environ.get("GEMINI_API_KEY", "").strip()
GEMINI_PRIMARY_MODEL = (
    os.environ.get("GEMINI_PRIMARY_MODEL", "gemini-3.8-flash").strip() or "gemini-3.8-flash"
)
GEMINI_SECONDARY_MODEL = (
    os.environ.get("GEMINI_SECONDARY_MODEL", "gemini-3.1-flash").strip() or "gemini-3.1-flash"
)

LLM_TOTAL_BUDGET_SECONDS = float(os.environ.get("LLM_TOTAL_BUDGET_SECONDS", "20"))
LLM_CIRCUIT_COOLDOWN_SECONDS = float(os.environ.get("LLM_CIRCUIT_COOLDOWN_SECONDS", "60"))
LLM_DEEPSEEK_TIMEOUT_SECONDS = float(os.environ.get("LLM_DEEPSEEK_TIMEOUT_SECONDS", "7"))
LLM_GEMINI_PRIMARY_TIMEOUT_SECONDS = float(os.environ.get("LLM_GEMINI_PRIMARY_TIMEOUT_SECONDS", "6"))
LLM_GEMINI_SECONDARY_TIMEOUT_SECONDS = float(os.environ.get("LLM_GEMINI_SECONDARY_TIMEOUT_SECONDS", "5"))

AGENT_MAX_TOOL_TURNS = int(os.environ.get("AGENT_MAX_TOOL_TURNS", "5"))
AGENT_RUN_ASYNC = _read_bool("AGENT_RUN_ASYNC", default=True)

def _resolve_security_secrets(
    is_production: bool,
    django_secret_key: str | None,
    jwt_secret_key: str | None,
) -> tuple[str, str]:
    """Wajibkan DJANGO_SECRET_KEY dan JWT_SECRET_KEY >= 32 byte non-default saat APP_ENV=production."""
    raw_django = (django_secret_key or "").strip()
    raw_jwt = (jwt_secret_key or "").strip()

    if is_production:
        invalid: list[str] = []
        if (
            not raw_django
            or raw_django == DEV_INSECURE_SECRET_FALLBACK
            or len(raw_django.encode("utf-8")) < MIN_SECRET_KEY_BYTES
        ):
            invalid.append("DJANGO_SECRET_KEY")
        if (
            not raw_jwt
            or raw_jwt == DEV_INSECURE_SECRET_FALLBACK
            or len(raw_jwt.encode("utf-8")) < MIN_SECRET_KEY_BYTES
        ):
            invalid.append("JWT_SECRET_KEY")
        if invalid:
            joined = ", ".join(invalid)
            raise RuntimeError(
                f"Missing, too short (<{MIN_SECRET_KEY_BYTES} bytes), or insecure production "
                f"secret(s): {joined}. Set strong random values (>= {MIN_SECRET_KEY_BYTES} bytes) "
                "when APP_ENV=production."
            )
        return raw_django, raw_jwt

    secret_key = raw_django or DEV_INSECURE_SECRET_FALLBACK
    jwt_secret = raw_jwt or secret_key
    return secret_key, jwt_secret


SECRET_KEY, JWT_SECRET_KEY = _resolve_security_secrets(
    is_production=IS_PRODUCTION,
    django_secret_key=os.environ.get("DJANGO_SECRET_KEY"),
    jwt_secret_key=os.environ.get("JWT_SECRET_KEY"),
)
JWT_ACCESS_TTL_MINUTES = int(os.environ.get("JWT_ACCESS_TTL_MINUTES", "30"))
JWT_REFRESH_TTL_DAYS = int(os.environ.get("JWT_REFRESH_TTL_DAYS", "14"))

DEBUG = _read_bool("DEBUG", default=not IS_PRODUCTION)

ALLOWED_HOSTS = [
    host.strip()
    for host in os.environ.get("ALLOWED_HOSTS", "localhost,127.0.0.1,testserver").split(",")
    if host.strip()
]

# Penjaga HTTPS dan reverse proxy (aktif otomatis saat APP_ENV=production).
SECURE_PROXY_SSL_HEADER = ("HTTP_X_FORWARDED_PROTO", "https") if IS_PRODUCTION else None
SECURE_SSL_REDIRECT = _read_bool("SECURE_SSL_REDIRECT", default=IS_PRODUCTION)
# Kecualikan /healthz agar healthcheck lokal Docker/orchestrator tidak terkena redirect 301.
SECURE_REDIRECT_EXEMPT = [r"^healthz/?$"]
SESSION_COOKIE_SECURE = IS_PRODUCTION
CSRF_COOKIE_SECURE = IS_PRODUCTION
SECURE_CONTENT_TYPE_NOSNIFF = True
CSRF_TRUSTED_ORIGINS = [
    origin.strip()
    for origin in os.environ.get("CSRF_TRUSTED_ORIGINS", "").split(",")
    if origin.strip()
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
