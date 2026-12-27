"""Definisi pengecualian API terstruktur beserta handler respons untuk Django Ninja."""

from __future__ import annotations

from typing import Any

from django.http import HttpRequest, HttpResponse
from ninja import NinjaAPI


class ApiError(Exception):
    """Pengecualian domain dengan kode status HTTP dan kode error mesin yang stabil."""

    def __init__(
        self,
        status_code: int,
        code: str,
        detail: str,
        extra: dict[str, Any] | None = None,
    ) -> None:
        super().__init__(detail)
        self.status_code = status_code
        self.code = code
        self.detail = detail
        self.extra = extra or {}


def register_exception_handlers(api: NinjaAPI) -> None:
    @api.exception_handler(ApiError)
    def _handle_api_error(request: HttpRequest, exc: ApiError) -> HttpResponse:
        payload: dict[str, Any] = {
            "code": exc.code,
            "detail": exc.detail,
            **exc.extra,
        }
        return api.create_response(request, payload, status=exc.status_code)
