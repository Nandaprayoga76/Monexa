"""Konfigurasi aplikasi Django untuk modul inti backend."""

from django.apps import AppConfig


class CoreConfig(AppConfig):
    default_auto_field = "django.db.models.BigAutoField"
    name = "core"
