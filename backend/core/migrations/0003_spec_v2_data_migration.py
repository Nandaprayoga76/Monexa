"""Migrasi data Spec v1.2 ke v2.0 dalam transaksi terpisah untuk mencegah ObjectInUse PostgreSQL."""

from __future__ import annotations

from django.db import migrations

DEFAULT_TX_TITLE = "Transaksi"
MAX_TITLE_LEN = 200


def _migrate_v1_to_v2(apps, schema_editor) -> None:
    transaction_model = apps.get_model("core", "Transaction")
    agenda_event_model = apps.get_model("core", "AgendaEvent")
    savings_goal_model = apps.get_model("core", "SavingsGoal")
    realization_model = apps.get_model("core", "AgendaOccurrenceRealization")

    # Backfill judul dari category/default saja agar isi kolom note privat tidak pernah bocor.
    for tx in transaction_model.objects.all().iterator():
        if not tx.title:
            raw_title = (tx.category or "").strip() or DEFAULT_TX_TITLE
            tx.title = raw_title[:MAX_TITLE_LEN]
            tx.save(update_fields=["title"])

    # Pertahankan ev.id pada SavingsGoal agar referensi SavedPlan.deferred_goals_json tetap utuh.
    for ev in list(agenda_event_model.objects.all()):
        if ev.kind == "goal":
            savings_goal_model.objects.create(
                id=ev.id,
                user_id=ev.user_id,
                title=ev.title,
                target_rp=ev.amount_rp,
                saved_rp=ev.amount_rp if ev.realized_tx_id else 0,
                due_date=ev.due_date,
                priority=ev.priority,
                icon="target",
            )
            if ev.realized_tx_id is not None:
                transaction_model.objects.filter(
                    id=ev.realized_tx_id,
                    user_id=ev.user_id,
                ).update(goal_id=ev.id)
            ev.delete()
            continue

        ev.repeat_rule = {"preset": ev.recurrence or "none"}
        ev.save(update_fields=["repeat_rule"])

        if ev.realized_tx_id is not None:
            realization_model.objects.create(
                user_id=ev.user_id,
                agenda_event_id=ev.id,
                occurrence_date=ev.due_date,
                realized_tx_id=ev.realized_tx_id,
            )


class Migration(migrations.Migration):

    dependencies = [
        ("core", "0002_spec_v2_schema_add"),
    ]

    operations = [
        migrations.RunPython(_migrate_v1_to_v2, migrations.RunPython.noop),
    ]
