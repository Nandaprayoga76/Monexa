"""Konfigurasi rute URL tingkat proyek untuk panel admin dan REST API."""

from django.contrib import admin
from django.urls import path

from core.api import api

urlpatterns = [
    path("admin/", admin.site.urls),
    path("api/", api.urls),
]
