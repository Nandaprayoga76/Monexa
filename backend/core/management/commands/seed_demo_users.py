"""Perintah manajemen Django untuk membuat akun demo sintetis secara idempoten."""

from __future__ import annotations

import os

from django.core.management.base import BaseCommand

from core.models import AccountProfile, User
from core.services import reset_demo_f01

DEFAULT_DEMO_USERS: tuple[tuple[str, str], ...] = (
    ("demo_f01", "DEMO_F01_PASSWORD"),
    ("demo_b", "DEMO_B_PASSWORD"),
)


class Command(BaseCommand):
    help = "Create or update demo_f01 and demo_b accounts with canonical F01 data."

    def handle(self, *args: object, **options: object) -> None:
        for username, env_var in DEFAULT_DEMO_USERS:
            password = os.environ.get(env_var, "").strip() or f"{username}-local-dev"
            user, created = User.objects.get_or_create(
                username=username,
                defaults={"is_demo": True, "is_active": True},
            )
            if not user.is_demo:
                user.is_demo = True
            if created:
                user.set_password(password)
            user.save()
            AccountProfile.objects.get_or_create(user=user)
            if username == "demo_f01":
                reset_demo_f01(user)
            self.stdout.write(
                self.style.SUCCESS(f"{'Created' if created else 'Verified'} demo user: {username}")
            )
