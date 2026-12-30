"""Konfigurasi rute URL tingkat proyek untuk panel admin, healthcheck, dan REST API."""

from django.conf import settings
from django.contrib import admin
from django.http import HttpRequest, JsonResponse
from django.urls import path

from core.api import api


def healthz_view(request: HttpRequest) -> JsonResponse:
    return JsonResponse({"status": "ok", "app_name": settings.APP_NAME})


urlpatterns = [
    path("healthz", healthz_view, name="healthz"),
    path("healthz/", healthz_view),
    path("admin/", admin.site.urls),
    path("api/", api.urls),
]
