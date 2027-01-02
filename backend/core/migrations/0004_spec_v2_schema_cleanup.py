"""Pembersihan kolom dan constraint v1.2 setelah migrasi data Spec v2.0 selesai di-commit."""

from __future__ import annotations

from django.db import migrations, models


class Migration(migrations.Migration):

    dependencies = [
        ("core", "0003_spec_v2_data_migration"),
    ]

    operations = [
        migrations.RemoveConstraint(
            model_name="agendaevent",
            name="chk_agenda_recurrence_valid",
        ),
        migrations.RemoveConstraint(
            model_name="agendaevent",
            name="chk_agenda_kind_valid",
        ),
        migrations.RemoveField(
            model_name="agendaevent",
            name="recurrence",
        ),
        migrations.RemoveField(
            model_name="agendaevent",
            name="realized_tx",
        ),
        migrations.AlterField(
            model_name="agendaevent",
            name="kind",
            field=models.CharField(
                choices=[
                    ("bill", "Bill"),
                    ("essential", "Essential"),
                    ("income_fixed", "Fixed Income"),
                    ("income_uncertain", "Uncertain Income"),
                ],
                max_length=24,
            ),
        ),
        migrations.AddConstraint(
            model_name="agendaevent",
            constraint=models.CheckConstraint(
                condition=models.Q(("kind__in", ["bill", "essential", "income_fixed", "income_uncertain"])),
                name="chk_agenda_kind_valid",
            ),
        ),
    ]
