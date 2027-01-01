"""Perintah manajemen Django untuk membuat akun demo sintetis secara idempoten."""

from __future__ import annotations

import os

from django.conf import settings
from django.core.management.base import BaseCommand, CommandError

from core.models import AccountProfile, User
from core.services import reset_demo_f01

DEFAULT_DEMO_USERS: tuple[tuple[str, str, str], ...] = (
    ("demo_f01", "DEMO_F01_PASSWORD", "Demo F01"),
    ("demo_b", "DEMO_B_PASSWORD", "Demo B"),
)


class Command(BaseCommand):
    help = "Create or update demo_f01 and demo_b accounts with canonical F01 data."

    def handle(self, *args: object, **options: object) -> None:
        for username, env_var, default_display_name in DEFAULT_DEMO_USERS:
            env_password = os.environ.get(env_var, "").strip()
            default_dev_password = f"{username}-local-dev"
            if settings.IS_PRODUCTION and (not env_password or env_password == default_dev_password):
                raise CommandError(
                    f"{env_var} must be set to a non-default password when APP_ENV=production."
                )
            password = env_password or default_dev_password
            user, created = User.objects.get_or_create(
                username=username,
                defaults={
                    "display_name": default_display_name,
                    "is_demo": True,
                    "is_active": True,
                },
            )
            if not user.display_name:
                user.display_name = default_display_name
            if not user.is_demo:
                user.is_demo = True
            if created or (env_password and not user.check_password(password)):
                user.set_password(password)
            user.save()
            AccountProfile.objects.get_or_create(user=user)
            if username == "demo_f01":
                reset_demo_f01(user)
            self.stdout.write(
                self.style.SUCCESS(f"{'Created' if created else 'Verified'} demo user: {username}")
            )
