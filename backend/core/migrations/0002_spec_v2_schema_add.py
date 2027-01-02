"""Migrasi skema aditif Spec v2.0 (tabel baru, kolom opsional, indeks, dan constraint)."""

from __future__ import annotations

import datetime
import uuid

import core.models
import django.db.models.deletion
from django.conf import settings
from django.db import migrations, models


class Migration(migrations.Migration):

    dependencies = [
        ("core", "0001_initial"),
    ]

    operations = [
        migrations.CreateModel(
            name="SavingsGoal",
            fields=[
                ("id", models.UUIDField(default=uuid.uuid4, editable=False, primary_key=True, serialize=False)),
                ("title", models.CharField(max_length=200)),
                ("target_rp", models.BigIntegerField()),
                ("saved_rp", models.BigIntegerField(default=0)),
                ("due_date", models.DateField()),
                ("priority", models.SmallIntegerField(default=3)),
                ("icon", models.CharField(default="target", max_length=32)),
                ("deferred_until", models.DateField(blank=True, null=True)),
                ("created_at", models.DateTimeField(auto_now_add=True)),
                ("updated_at", models.DateTimeField(auto_now=True)),
                (
                    "user",
                    models.ForeignKey(
                        on_delete=django.db.models.deletion.CASCADE,
                        related_name="savings_goals",
                        to=settings.AUTH_USER_MODEL,
                    ),
                ),
            ],
            options={
                "db_table": "savings_goals",
            },
        ),
        migrations.AddIndex(
            model_name="savingsgoal",
            index=models.Index(fields=["user", "due_date"], name="idx_goal_user_due"),
        ),
        migrations.AddConstraint(
            model_name="savingsgoal",
            constraint=models.CheckConstraint(condition=models.Q(("target_rp__gt", 0)), name="chk_goal_target_pos"),
        ),
        migrations.AddConstraint(
            model_name="savingsgoal",
            constraint=models.CheckConstraint(condition=models.Q(("saved_rp__gte", 0)), name="chk_goal_saved_nonneg"),
        ),
        migrations.AddConstraint(
            model_name="savingsgoal",
            constraint=models.CheckConstraint(
                condition=models.Q(("saved_rp__lte", models.F("target_rp"))),
                name="chk_goal_saved_lte_target",
            ),
        ),
        migrations.AddConstraint(
            model_name="savingsgoal",
            constraint=models.CheckConstraint(
                condition=models.Q(("priority__gte", 1), ("priority__lte", 5)),
                name="chk_goal_priority_range",
            ),
        ),
        migrations.CreateModel(
            name="AgentThread",
            fields=[
                ("id", models.UUIDField(default=uuid.uuid4, editable=False, primary_key=True, serialize=False)),
                ("title", models.CharField(blank=True, default="", max_length=120)),
                ("is_active", models.BooleanField(default=True)),
                ("created_at", models.DateTimeField(auto_now_add=True)),
                ("updated_at", models.DateTimeField(auto_now=True)),
                (
                    "user",
                    models.ForeignKey(
                        on_delete=django.db.models.deletion.CASCADE,
                        related_name="agent_threads",
                        to=settings.AUTH_USER_MODEL,
                    ),
                ),
            ],
            options={
                "db_table": "agent_threads",
            },
        ),
        migrations.AddIndex(
            model_name="agentthread",
            index=models.Index(fields=["user", "is_active", "updated_at"], name="idx_thread_user_active"),
        ),
        migrations.AddField(
            model_name="user",
            name="display_name",
            field=models.CharField(blank=True, default="", max_length=150),
        ),
        migrations.AddField(
            model_name="accountprofile",
            name="ai_consent_granted",
            field=models.BooleanField(default=False),
        ),
        migrations.AddField(
            model_name="accountprofile",
            name="ai_consent_updated_at",
            field=models.DateTimeField(blank=True, null=True),
        ),
        migrations.AddField(
            model_name="accountprofile",
            name="behavior_period_days",
            field=models.SmallIntegerField(default=14),
        ),
        migrations.AddField(
            model_name="accountprofile",
            name="use_history",
            field=models.BooleanField(default=True),
        ),
        migrations.AddConstraint(
            model_name="accountprofile",
            constraint=models.CheckConstraint(
                condition=models.Q(("behavior_period_days__in", [7, 14, 30])),
                name="chk_profile_behavior_period",
            ),
        ),
        migrations.AddField(
            model_name="transaction",
            name="goal",
            field=models.ForeignKey(
                blank=True,
                null=True,
                on_delete=django.db.models.deletion.SET_NULL,
                related_name="contribution_transactions",
                to="core.savingsgoal",
            ),
        ),
        migrations.AddField(
            model_name="transaction",
            name="title",
            field=models.CharField(blank=True, default="", max_length=200),
        ),
        migrations.AddField(
            model_name="transaction",
            name="tx_time",
            field=models.TimeField(default=datetime.time(0, 0)),
        ),
        migrations.AddField(
            model_name="agendaevent",
            name="repeat_rule",
            field=models.JSONField(default=core.models.default_repeat_rule),
        ),
        migrations.CreateModel(
            name="AgendaOccurrenceRealization",
            fields=[
                ("id", models.UUIDField(default=uuid.uuid4, editable=False, primary_key=True, serialize=False)),
                ("occurrence_date", models.DateField()),
                ("created_at", models.DateTimeField(auto_now_add=True)),
                (
                    "agenda_event",
                    models.ForeignKey(
                        on_delete=django.db.models.deletion.CASCADE,
                        related_name="realizations",
                        to="core.agendaevent",
                    ),
                ),
                (
                    "realized_tx",
                    models.OneToOneField(
                        blank=True,
                        null=True,
                        on_delete=django.db.models.deletion.CASCADE,
                        related_name="realized_occurrence",
                        to="core.transaction",
                    ),
                ),
                (
                    "user",
                    models.ForeignKey(
                        on_delete=django.db.models.deletion.CASCADE,
                        related_name="agenda_realizations",
                        to=settings.AUTH_USER_MODEL,
                    ),
                ),
            ],
            options={
                "db_table": "agenda_occurrence_realizations",
            },
        ),
        migrations.AddIndex(
            model_name="agendaoccurrencerealization",
            index=models.Index(fields=["user", "occurrence_date"], name="idx_agenda_real_user_date"),
        ),
        migrations.AddConstraint(
            model_name="agendaoccurrencerealization",
            constraint=models.UniqueConstraint(
                fields=("agenda_event", "occurrence_date"),
                name="uq_agenda_realization_event_date",
            ),
        ),
        migrations.AddField(
            model_name="agentrun",
            name="thread",
            field=models.ForeignKey(
                blank=True,
                null=True,
                on_delete=django.db.models.deletion.SET_NULL,
                related_name="runs",
                to="core.agentthread",
            ),
        ),
        migrations.AddField(
            model_name="agentrun",
            name="ui_context_json",
            field=models.JSONField(default=dict),
        ),
        migrations.AddField(
            model_name="proposal",
            name="draft_payload_json",
            field=models.JSONField(blank=True, null=True),
        ),
        migrations.AddField(
            model_name="proposal",
            name="proposal_type",
            field=models.CharField(
                choices=[("plan", "Plan"), ("mutation_draft", "Mutation Draft")],
                default="plan",
                max_length=24,
            ),
        ),
        migrations.AddConstraint(
            model_name="proposal",
            constraint=models.CheckConstraint(
                condition=models.Q(("proposal_type__in", ["plan", "mutation_draft"])),
                name="chk_proposal_type_valid",
            ),
        ),
        migrations.AddField(
            model_name="savedplan",
            name="is_active",
            field=models.BooleanField(default=True),
        ),
    ]
