"""Autentikasi PyJWT kustom beserta rotasi dan pencabutan refresh token PostgreSQL."""

from __future__ import annotations

import uuid
from datetime import timedelta
from hashlib import sha256

import jwt
from django.conf import settings
from django.db import transaction
from django.http import HttpRequest
from ninja.security import HttpBearer

from core.errors import ApiError
from core.models import RefreshToken, User
from engine import utc_now

JWT_ALGORITHM = "HS256"
TOKEN_TYPE_ACCESS = "access"
TOKEN_TYPE_REFRESH = "refresh"


def hash_token(raw_token: str) -> str:
    return sha256(raw_token.encode("utf-8")).hexdigest()


def _encode_token(user: User, token_type: str, expires_at_ts: int) -> str:
    now_ts = int(utc_now().timestamp())
    payload = {
        "sub": str(user.id),
        "type": token_type,
        "jti": uuid.uuid4().hex,
        "iat": now_ts,
        "exp": expires_at_ts,
    }
    return jwt.encode(payload, settings.JWT_SECRET_KEY, algorithm=JWT_ALGORITHM)


def create_token_pair(user: User) -> dict[str, object]:
    now = utc_now()
    access_expires_at = now + timedelta(minutes=settings.JWT_ACCESS_TTL_MINUTES)
    refresh_expires_at = now + timedelta(days=settings.JWT_REFRESH_TTL_DAYS)

    access_token = _encode_token(user, TOKEN_TYPE_ACCESS, int(access_expires_at.timestamp()))
    refresh_token = _encode_token(user, TOKEN_TYPE_REFRESH, int(refresh_expires_at.timestamp()))

    RefreshToken.objects.create(
        user=user,
        token_hash=hash_token(refresh_token),
        expires_at=refresh_expires_at,
    )
    return {
        "access_token": access_token,
        "refresh_token": refresh_token,
        "token_type": "bearer",
        "expires_in": settings.JWT_ACCESS_TTL_MINUTES * 60,
    }


def _decode_token(raw_token: str, expected_type: str) -> dict[str, object]:
    try:
        payload = jwt.decode(
            raw_token,
            settings.JWT_SECRET_KEY,
            algorithms=[JWT_ALGORITHM],
        )
    except jwt.PyJWTError as exc:
        raise ApiError(401, "UNAUTHORIZED", "Invalid or expired token.") from exc

    if payload.get("type") != expected_type:
        raise ApiError(401, "UNAUTHORIZED", "Invalid token type.")
    if not payload.get("sub"):
        raise ApiError(401, "UNAUTHORIZED", "Invalid token subject.")
    return payload


def rotate_refresh_token(raw_refresh_token: str) -> tuple[User, dict[str, object]]:
    """Verifikasi refresh token, cabut token lama, dan terbitkan pasangan token baru secara atomik."""
    payload = _decode_token(raw_refresh_token, TOKEN_TYPE_REFRESH)
    token_hash = hash_token(raw_refresh_token)
    subject = str(payload["sub"])

    expired_error: ApiError | None = None
    with transaction.atomic():
        record = (
            RefreshToken.objects.select_for_update()
            .select_related("user")
            .filter(token_hash=token_hash)
            .first()
        )
        if record is None or record.revoked or str(record.user_id) != subject:
            raise ApiError(401, "UNAUTHORIZED", "Refresh token is invalid or revoked.")
        if record.expires_at <= utc_now():
            record.revoked = True
            record.save(update_fields=["revoked"])
            # Simpan pencabutan token kedaluwarsa sebelum melempar error agar tidak di-rollback.
            expired_error = ApiError(401, "UNAUTHORIZED", "Refresh token has expired.")
        else:
            if not record.user.is_active:
                raise ApiError(401, "UNAUTHORIZED", "User account is inactive.")

            record.revoked = True
            record.save(update_fields=["revoked"])
            tokens = create_token_pair(record.user)
            return record.user, tokens

    raise expired_error


def revoke_refresh_token(user: User, raw_refresh_token: str | None = None) -> None:
    if raw_refresh_token:
        RefreshToken.objects.filter(
            user=user,
            token_hash=hash_token(raw_refresh_token),
            revoked=False,
        ).update(revoked=True)
    else:
        RefreshToken.objects.filter(user=user, revoked=False).update(revoked=True)


class BearerAuth(HttpBearer):
    """Penjaga autentikasi Bearer JWT untuk endpoint Django Ninja terproteksi."""

    def authenticate(self, request: HttpRequest, token: str) -> User | None:
        try:
            payload = _decode_token(token, TOKEN_TYPE_ACCESS)
            user_id = uuid.UUID(str(payload["sub"]))
        except (ApiError, ValueError):
            return None

        user = User.objects.filter(id=user_id, is_active=True).first()
        if user is None:
            return None
        return user
