"""Pengujian unit konfigurasi keamanan SECRET_KEY dan kebijakan default di settings.py."""

from __future__ import annotations

import os
import subprocess
import sys
import unittest
from pathlib import Path

BACKEND_DIR = Path(__file__).resolve().parent.parent
STRIPPED_ENV_KEYS: tuple[str, ...] = (
    "APP_ENV",
    "APP_NAME",
    "DEBUG",
    "ALLOWED_HOSTS",
    "SECURE_SSL_REDIRECT",
    "CSRF_TRUSTED_ORIGINS",
    "ENABLE_DEMO_ENDPOINTS",
    "DJANGO_SECRET_KEY",
    "JWT_SECRET_KEY",
    "DATABASE_URL",
    "DB_HOST",
    "DB_PORT",
    "DB_USER",
    "DB_PASS",
    "DB_PASSWORD",
    "DB_NAME",
    "DB_SSLMODE",
    "DJANGO_ENV_FILE",
    "DEEPSEEK_API_KEY",
    "DEEPSEEK_BASE_URL",
    "DEEPSEEK_MODEL",
    "GEMINI_API_KEY",
    "GEMINI_PRIMARY_MODEL",
    "GEMINI_SECONDARY_MODEL",
    "LLM_TOTAL_BUDGET_SECONDS",
    "LLM_CIRCUIT_COOLDOWN_SECONDS",
    "LLM_DEEPSEEK_TIMEOUT_SECONDS",
    "LLM_GEMINI_PRIMARY_TIMEOUT_SECONDS",
    "LLM_GEMINI_SECONDARY_TIMEOUT_SECONDS",
    "AGENT_MAX_TOOL_TURNS",
    "AGENT_RUN_ASYNC",
)
VALID_PROD_DJANGO_SECRET = "prod-django-secret-key-at-least-32-bytes-01"
VALID_PROD_JWT_SECRET = "prod-jwt-secret-key-at-least-32-bytes-02"
SHORT_31_BYTE_SECRET = "short-key-exact-31-bytes-123456"
EXACT_32_BYTE_SECRET = "exact-key-length-32-bytes-123456"
DEV_FALLBACK_SECRET = "dev-insecure-local-only-change-me-32b"


def _run_settings_import(
    env_overrides: dict[str, str],
    probe_code: str = "import config.settings",
) -> subprocess.CompletedProcess[str]:
    # Isolasi subprocess agar tidak membaca file .env lokal pengembang.
    env = os.environ.copy()
    for key in STRIPPED_ENV_KEYS:
        env.pop(key, None)

    existing_pythonpath = env.get("PYTHONPATH", "")
    env["PYTHONPATH"] = (
        f"{BACKEND_DIR}{os.pathsep}{existing_pythonpath}"
        if existing_pythonpath
        else str(BACKEND_DIR)
    )
    env["DJANGO_ENV_FILE"] = ""
    env.update(env_overrides)

    return subprocess.run(
        [sys.executable, "-c", probe_code],
        cwd=str(BACKEND_DIR),
        env=env,
        capture_output=True,
        text=True,
        check=False,
    )


class SettingsSecurityTests(unittest.TestCase):
    def test_production_fails_fast_when_both_secrets_missing(self) -> None:
        result = _run_settings_import({"APP_ENV": "production"})
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("RuntimeError", result.stderr)
        self.assertIn("DJANGO_SECRET_KEY", result.stderr)
        self.assertIn("JWT_SECRET_KEY", result.stderr)

    def test_production_fails_fast_when_django_secret_empty(self) -> None:
        result = _run_settings_import(
            {
                "APP_ENV": "production",
                "DJANGO_SECRET_KEY": "  ",
                "JWT_SECRET_KEY": VALID_PROD_JWT_SECRET,
            }
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("RuntimeError", result.stderr)
        self.assertIn("DJANGO_SECRET_KEY", result.stderr)

    def test_production_fails_fast_when_jwt_secret_empty(self) -> None:
        result = _run_settings_import(
            {
                "APP_ENV": "production",
                "DJANGO_SECRET_KEY": VALID_PROD_DJANGO_SECRET,
                "JWT_SECRET_KEY": "",
            }
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("RuntimeError", result.stderr)
        self.assertIn("JWT_SECRET_KEY", result.stderr)

    def test_production_fails_fast_when_django_secret_too_short(self) -> None:
        self.assertEqual(len(SHORT_31_BYTE_SECRET.encode("utf-8")), 31)
        result = _run_settings_import(
            {
                "APP_ENV": "production",
                "DJANGO_SECRET_KEY": SHORT_31_BYTE_SECRET,
                "JWT_SECRET_KEY": VALID_PROD_JWT_SECRET,
            }
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("RuntimeError", result.stderr)
        self.assertIn("DJANGO_SECRET_KEY", result.stderr)
        self.assertIn("32 bytes", result.stderr)

    def test_production_fails_fast_when_jwt_secret_too_short(self) -> None:
        self.assertEqual(len(SHORT_31_BYTE_SECRET.encode("utf-8")), 31)
        result = _run_settings_import(
            {
                "APP_ENV": "production",
                "DJANGO_SECRET_KEY": VALID_PROD_DJANGO_SECRET,
                "JWT_SECRET_KEY": SHORT_31_BYTE_SECRET,
            }
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("RuntimeError", result.stderr)
        self.assertIn("JWT_SECRET_KEY", result.stderr)
        self.assertIn("32 bytes", result.stderr)

    def test_production_fails_fast_when_dev_fallback_secret_used(self) -> None:
        result = _run_settings_import(
            {
                "APP_ENV": "production",
                "DJANGO_SECRET_KEY": DEV_FALLBACK_SECRET,
                "JWT_SECRET_KEY": DEV_FALLBACK_SECRET,
            }
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("RuntimeError", result.stderr)

    def test_production_succeeds_with_32_byte_or_longer_secrets_and_disables_demo_by_default(self) -> None:
        self.assertEqual(len(EXACT_32_BYTE_SECRET.encode("utf-8")), 32)
        probe = (
            "from config import settings; "
            "assert settings.IS_PRODUCTION is True; "
            "assert settings.ENABLE_DEMO_ENDPOINTS is False; "
            f"assert settings.SECRET_KEY == {VALID_PROD_DJANGO_SECRET!r}; "
            f"assert settings.JWT_SECRET_KEY == {EXACT_32_BYTE_SECRET!r}; "
            "print('OK')"
        )
        result = _run_settings_import(
            {
                "APP_ENV": "production",
                "DJANGO_SECRET_KEY": VALID_PROD_DJANGO_SECRET,
                "JWT_SECRET_KEY": EXACT_32_BYTE_SECRET,
            },
            probe_code=probe,
        )
        self.assertEqual(result.returncode, 0, msg=result.stderr)
        self.assertEqual(result.stdout.strip(), "OK")

    def test_development_allows_dev_fallback_at_least_32_bytes(self) -> None:
        probe = (
            "from config import settings; "
            "assert settings.IS_PRODUCTION is False; "
            "assert settings.ENABLE_DEMO_ENDPOINTS is True; "
            f"assert settings.SECRET_KEY == {DEV_FALLBACK_SECRET!r}; "
            f"assert settings.JWT_SECRET_KEY == {DEV_FALLBACK_SECRET!r}; "
            "assert len(settings.JWT_SECRET_KEY.encode('utf-8')) >= 32; "
            "print('OK')"
        )
        result = _run_settings_import(
            {
                "APP_ENV": "development",
                "DJANGO_SECRET_KEY": "",
                "JWT_SECRET_KEY": "",
            },
            probe_code=probe,
        )
        self.assertEqual(result.returncode, 0, msg=result.stderr)
        self.assertEqual(result.stdout.strip(), "OK")

    def test_llm_tier_defaults_match_four_tier_policy(self) -> None:
        probe = (
            "from config import settings; "
            "assert settings.DEEPSEEK_MODEL == 'deepseek-flash'; "
            "assert settings.GEMINI_PRIMARY_MODEL == 'gemini-3.8-flash'; "
            "assert settings.GEMINI_SECONDARY_MODEL == 'gemini-3.1-flash'; "
            "assert settings.LLM_TOTAL_BUDGET_SECONDS == 20.0; "
            "assert settings.AGENT_MAX_TOOL_TURNS == 5; "
            "print('OK')"
        )
        result = _run_settings_import({"APP_ENV": "development"}, probe_code=probe)
        self.assertEqual(result.returncode, 0, msg=result.stderr)
        self.assertEqual(result.stdout.strip(), "OK")

    def test_production_enables_https_security_flags_and_csrf_origins(self) -> None:
        probe = (
            "from config import settings; "
            "assert settings.SECURE_SSL_REDIRECT is True; "
            "assert settings.SECURE_PROXY_SSL_HEADER == ('HTTP_X_FORWARDED_PROTO', 'https'); "
            "assert settings.SESSION_COOKIE_SECURE is True; "
            "assert settings.CSRF_COOKIE_SECURE is True; "
            "assert settings.SECURE_CONTENT_TYPE_NOSNIFF is True; "
            "assert r'^healthz/?$' in settings.SECURE_REDIRECT_EXEMPT; "
            "assert settings.CSRF_TRUSTED_ORIGINS == ['https://api.example.com']; "
            "print('OK')"
        )
        result = _run_settings_import(
            {
                "APP_ENV": "production",
                "DJANGO_SECRET_KEY": VALID_PROD_DJANGO_SECRET,
                "JWT_SECRET_KEY": VALID_PROD_JWT_SECRET,
                "CSRF_TRUSTED_ORIGINS": "https://api.example.com",
            },
            probe_code=probe,
        )
        self.assertEqual(result.returncode, 0, msg=result.stderr)
        self.assertEqual(result.stdout.strip(), "OK")

    def test_development_disables_https_redirect_and_secure_cookies(self) -> None:
        probe = (
            "from config import settings; "
            "assert settings.SECURE_SSL_REDIRECT is False; "
            "assert settings.SECURE_PROXY_SSL_HEADER is None; "
            "assert settings.SESSION_COOKIE_SECURE is False; "
            "assert settings.CSRF_COOKIE_SECURE is False; "
            "print('OK')"
        )
        result = _run_settings_import({"APP_ENV": "development"}, probe_code=probe)
        self.assertEqual(result.returncode, 0, msg=result.stderr)
        self.assertEqual(result.stdout.strip(), "OK")

    def test_healthz_endpoint_exempt_from_ssl_redirect(self) -> None:
        probe = (
            "import json, os, django; "
            "os.environ['DJANGO_SETTINGS_MODULE'] = 'config.settings'; "
            "django.setup(); "
            "from django.conf import settings; "
            "from django.http import JsonResponse; "
            "from django.middleware.security import SecurityMiddleware; "
            "from django.test import RequestFactory; "
            "mw = SecurityMiddleware(lambda req: JsonResponse({'status': 'ok', 'app_name': settings.APP_NAME})); "
            "req_health = RequestFactory().get('/healthz'); "
            "resp_health = mw(req_health); "
            "assert resp_health.status_code == 200, f'health_status={resp_health.status_code}'; "
            "assert json.loads(resp_health.content) == {'status': 'ok', 'app_name': 'Monexa'}; "
            "req_api = RequestFactory().get('/api/state'); "
            "resp_api = mw(req_api); "
            "assert resp_api.status_code == 301, f'api_status={resp_api.status_code}'; "
            "print('OK')"
        )
        result = _run_settings_import(
            {
                "APP_ENV": "production",
                "DJANGO_SECRET_KEY": VALID_PROD_DJANGO_SECRET,
                "JWT_SECRET_KEY": VALID_PROD_JWT_SECRET,
                "ALLOWED_HOSTS": "testserver,127.0.0.1,localhost",
            },
            probe_code=probe,
        )
        self.assertEqual(result.returncode, 0, msg=result.stderr)
        self.assertEqual(result.stdout.strip(), "OK")


if __name__ == "__main__":
    unittest.main()
