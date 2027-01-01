"""Model PostgreSQL untuk seluruh 13 tabel utama dengan isolasi ketat per user_id."""

from __future__ import annotations

import datetime
import uuid

from django.contrib.auth.base_user import AbstractBaseUser, BaseUserManager
from django.contrib.auth.models import PermissionsMixin
from django.db import models
from django.db.models import F, Q

TX_TYPE_CHOICES: tuple[tuple[str, str], ...] = (
    ("income", "Income"),
    ("expense", "Expense"),
)
EVENT_KIND_CHOICES: tuple[tuple[str, str], ...] = (
    ("bill", "Bill"),
    ("essential", "Essential"),
    ("income_fixed", "Fixed Income"),
    ("income_uncertain", "Uncertain Income"),
)
RUN_MODE_CHOICES: tuple[tuple[str, str], ...] = (
    ("live", "Live"),
    ("local_fallback", "Local Fallback"),
)
RUN_STATUS_CHOICES: tuple[tuple[str, str], ...] = (
    ("queued", "Queued"),
    ("running", "Running"),
    ("completed", "Completed"),
    ("failed", "Failed"),
)
PROPOSAL_TYPE_CHOICES: tuple[tuple[str, str], ...] = (
    ("plan", "Plan"),
    ("mutation_draft", "Mutation Draft"),
)
PROPOSAL_STATUS_CHOICES: tuple[tuple[str, str], ...] = (
    ("pending", "Pending"),
    ("approved", "Approved"),
    ("rejected", "Rejected"),
    ("stale", "Stale"),
    ("expired", "Expired"),
)
DECISION_CHOICES: tuple[tuple[str, str], ...] = (
    ("approve", "Approve"),
    ("reject", "Reject"),
)


def default_repeat_rule() -> dict[str, object]:
    return {"preset": "none"}


class UserManager(BaseUserManager["User"]):
    def create_user(
        self,
        username: str,
        password: str | None = None,
        **extra_fields: object,
    ) -> "User":
        if not username or not username.strip():
            raise ValueError("username must not be empty")
        normalized = username.strip()
        user = self.model(username=normalized, **extra_fields)
        user.set_password(password)
        user.save(using=self._db)
        return user

    def create_superuser(
        self,
        username: str,
        password: str | None = None,
        **extra_fields: object,
    ) -> "User":
        extra_fields.setdefault("is_staff", True)
        extra_fields.setdefault("is_superuser", True)
        extra_fields.setdefault("is_active", True)
        return self.create_user(username=username, password=password, **extra_fields)


class User(AbstractBaseUser, PermissionsMixin):
    """Akun pengguna dengan primary key UUID dan penanda isolasi demo."""

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    username = models.CharField(max_length=150, unique=True)
    display_name = models.CharField(max_length=150, blank=True, default="")
    email = models.EmailField(blank=True, default="")
    is_demo = models.BooleanField(default=False)
    is_active = models.BooleanField(default=True)
    is_staff = models.BooleanField(default=False)
    created_at = models.DateTimeField(auto_now_add=True)

    objects = UserManager()

    USERNAME_FIELD = "username"
    REQUIRED_FIELDS: list[str] = []

    class Meta:
        db_table = "users"

    def __str__(self) -> str:
        return self.username


class RefreshToken(models.Model):
    """Catatan hash refresh token untuk rotasi dan pencabutan PyJWT."""

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    user = models.ForeignKey(User, on_delete=models.CASCADE, related_name="refresh_tokens")
    token_hash = models.CharField(max_length=64, unique=True)
    revoked = models.BooleanField(default=False)
    expires_at = models.DateTimeField()
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        db_table = "refresh_tokens"
        indexes = [
            models.Index(fields=["user", "revoked", "expires_at"], name="idx_refresh_user_active"),
        ]


class AccountProfile(models.Model):
    """Profil saldo awal, dana cadangan, preferensi agen, dan versi optimistik untuk row locking."""

    user = models.OneToOneField(
        User,
        primary_key=True,
        on_delete=models.CASCADE,
        related_name="profile",
    )
    opening_rp = models.BigIntegerField(default=0)
    reserve_rp = models.BigIntegerField(default=0)
    version = models.IntegerField(default=1)
    use_history = models.BooleanField(default=True)
    behavior_period_days = models.SmallIntegerField(default=14)
    ai_consent_granted = models.BooleanField(default=False)
    ai_consent_updated_at = models.DateTimeField(null=True, blank=True)
    updated_at = models.DateTimeField(auto_now=True)

    class Meta:
        db_table = "account_profiles"
        constraints = [
            models.CheckConstraint(condition=Q(reserve_rp__gte=0), name="chk_profile_reserve_nonneg"),
            models.CheckConstraint(condition=Q(version__gte=1), name="chk_profile_version_min"),
            models.CheckConstraint(
                condition=Q(behavior_period_days__in=[7, 14, 30]),
                name="chk_profile_behavior_period",
            ),
        ]


class SavingsGoal(models.Model):
    """Target tabungan kumulatif yang terpisah dari agenda tagihan/pemasukan berulang."""

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    user = models.ForeignKey(User, on_delete=models.CASCADE, related_name="savings_goals")
    title = models.CharField(max_length=200)
    target_rp = models.BigIntegerField()
    saved_rp = models.BigIntegerField(default=0)
    due_date = models.DateField()
    priority = models.SmallIntegerField(default=3)
    icon = models.CharField(max_length=32, default="target")
    deferred_until = models.DateField(null=True, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)
    updated_at = models.DateTimeField(auto_now=True)

    class Meta:
        db_table = "savings_goals"
        indexes = [
            models.Index(fields=["user", "due_date"], name="idx_goal_user_due"),
        ]
        constraints = [
            models.CheckConstraint(condition=Q(target_rp__gt=0), name="chk_goal_target_pos"),
            models.CheckConstraint(condition=Q(saved_rp__gte=0), name="chk_goal_saved_nonneg"),
            models.CheckConstraint(
                condition=Q(saved_rp__lte=F("target_rp")),
                name="chk_goal_saved_lte_target",
            ),
            models.CheckConstraint(
                condition=Q(priority__gte=1) & Q(priority__lte=5),
                name="chk_goal_priority_range",
            ),
        ]


class Transaction(models.Model):
    """Transaksi kas terealisasi; satu-satunya sumber perubahan actual_balance."""

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    user = models.ForeignKey(User, on_delete=models.CASCADE, related_name="transactions")
    tx_type = models.CharField(max_length=16, choices=TX_TYPE_CHOICES)
    title = models.CharField(max_length=200, blank=True, default="")
    amount_rp = models.BigIntegerField()
    category = models.CharField(max_length=64, default="general")
    tx_date = models.DateField()
    tx_time = models.TimeField(default=datetime.time(0, 0))
    note = models.TextField(blank=True, default="")
    goal = models.ForeignKey(
        SavingsGoal,
        null=True,
        blank=True,
        on_delete=models.SET_NULL,
        related_name="contribution_transactions",
    )
    dedup_hash = models.CharField(max_length=64)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        db_table = "transactions"
        indexes = [
            models.Index(fields=["user", "tx_date"], name="idx_tx_user_date"),
            models.Index(fields=["user", "dedup_hash"], name="idx_tx_user_dedup"),
        ]
        constraints = [
            models.CheckConstraint(condition=Q(amount_rp__gt=0), name="chk_tx_amount_pos"),
            models.CheckConstraint(
                condition=Q(tx_type__in=["income", "expense"]),
                name="chk_tx_type_valid",
            ),
        ]


class AgendaEvent(models.Model):
    """Agenda tagihan, kebutuhan, atau pemasukan terjadwal/tidak pasti dengan aturan pengulangan."""

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    user = models.ForeignKey(User, on_delete=models.CASCADE, related_name="agenda_events")
    kind = models.CharField(max_length=24, choices=EVENT_KIND_CHOICES)
    title = models.CharField(max_length=200)
    amount_rp = models.BigIntegerField()
    due_date = models.DateField()
    priority = models.SmallIntegerField(default=3)
    repeat_rule = models.JSONField(default=default_repeat_rule)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        db_table = "agenda_events"
        indexes = [
            models.Index(fields=["user", "due_date"], name="idx_agenda_user_due"),
        ]
        constraints = [
            models.CheckConstraint(condition=Q(amount_rp__gt=0), name="chk_agenda_amount_pos"),
            models.CheckConstraint(
                condition=Q(priority__gte=1) & Q(priority__lte=5),
                name="chk_agenda_priority_range",
            ),
            models.CheckConstraint(
                condition=Q(kind__in=["bill", "essential", "income_fixed", "income_uncertain"]),
                name="chk_agenda_kind_valid",
            ),
        ]


class AgendaOccurrenceRealization(models.Model):
    """Catatan realisasi per tanggal kemunculan agar siklus berulang berikutnya tidak ikut terkunci."""

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    user = models.ForeignKey(User, on_delete=models.CASCADE, related_name="agenda_realizations")
    agenda_event = models.ForeignKey(
        AgendaEvent,
        on_delete=models.CASCADE,
        related_name="realizations",
    )
    occurrence_date = models.DateField()
    # relasi OneToOne unik mencegah satu transaksi menandai dua kejadian agenda sekaligus.
    realized_tx = models.OneToOneField(
        Transaction,
        null=True,
        blank=True,
        on_delete=models.SET_NULL,
        related_name="realized_occurrence",
    )
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        db_table = "agenda_occurrence_realizations"
        indexes = [
            models.Index(fields=["user", "occurrence_date"], name="idx_agenda_real_user_date"),
        ]
        constraints = [
            models.UniqueConstraint(
                fields=["agenda_event", "occurrence_date"],
                name="uq_agenda_realization_event_date",
            ),
        ]


class AgentThread(models.Model):
    """Utas percakapan multi-putaran yang mengelompokkan eksekusi agen berurutan."""

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    user = models.ForeignKey(User, on_delete=models.CASCADE, related_name="agent_threads")
    title = models.CharField(max_length=120, blank=True, default="")
    is_active = models.BooleanField(default=True)
    created_at = models.DateTimeField(auto_now_add=True)
    updated_at = models.DateTimeField(auto_now=True)

    class Meta:
        db_table = "agent_threads"
        indexes = [
            models.Index(fields=["user", "is_active", "updated_at"], name="idx_thread_user_active"),
        ]


class AgentRun(models.Model):
    """Rekam jejak eksekusi orkestrator AI atau simulasi fallback lokal."""

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    user = models.ForeignKey(User, on_delete=models.CASCADE, related_name="agent_runs")
    thread = models.ForeignKey(
        AgentThread,
        null=True,
        blank=True,
        on_delete=models.SET_NULL,
        related_name="runs",
    )
    parent_run = models.ForeignKey(
        "self",
        null=True,
        blank=True,
        on_delete=models.SET_NULL,
        related_name="child_runs",
    )
    state_version = models.IntegerField()
    goal_text = models.TextField()
    user_constraint = models.TextField(null=True, blank=True)
    ui_context_json = models.JSONField(default=dict)
    mode = models.CharField(max_length=24, choices=RUN_MODE_CHOICES)
    status = models.CharField(max_length=24, choices=RUN_STATUS_CHOICES, default="queued")
    assistant_message = models.TextField(blank=True, default="")
    trace_json = models.JSONField(default=list)
    chart_json = models.JSONField(default=dict)
    latency_ms = models.IntegerField(default=0)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        db_table = "agent_runs"
        indexes = [
            models.Index(fields=["user", "created_at"], name="idx_agent_run_user_created"),
        ]
        constraints = [
            models.CheckConstraint(
                condition=Q(mode__in=["live", "local_fallback"]),
                name="chk_agent_run_mode_valid",
            ),
            models.CheckConstraint(
                condition=Q(status__in=["queued", "running", "completed", "failed"]),
                name="chk_agent_run_status_valid",
            ),
            models.CheckConstraint(condition=Q(latency_ms__gte=0), name="chk_agent_run_latency_nonneg"),
        ]


class Proposal(models.Model):
    """Draf rencana atau mutasi data yang harus disetujui secara eksplisit oleh manusia."""

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    run = models.ForeignKey(AgentRun, on_delete=models.CASCADE, related_name="proposals")
    user = models.ForeignKey(User, on_delete=models.CASCADE, related_name="proposals")
    state_version = models.IntegerField()
    proposal_type = models.CharField(
        max_length=24,
        choices=PROPOSAL_TYPE_CHOICES,
        default="plan",
    )
    options_json = models.JSONField(default=list)
    draft_payload_json = models.JSONField(null=True, blank=True)
    status = models.CharField(max_length=16, choices=PROPOSAL_STATUS_CHOICES, default="pending")
    expires_at = models.DateTimeField()
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        db_table = "proposals"
        indexes = [
            models.Index(fields=["user", "status"], name="idx_proposal_user_status"),
            models.Index(fields=["user", "state_version"], name="idx_proposal_user_version"),
        ]
        constraints = [
            models.CheckConstraint(
                condition=Q(proposal_type__in=["plan", "mutation_draft"]),
                name="chk_proposal_type_valid",
            ),
            models.CheckConstraint(
                condition=Q(status__in=["pending", "approved", "rejected", "stale", "expired"]),
                name="chk_proposal_status_valid",
            ),
        ]


class SavedPlan(models.Model):
    """Batas belanja atau penundaan target yang disetujui; tidak mengubah saldo aktual."""

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    user = models.ForeignKey(User, on_delete=models.CASCADE, related_name="saved_plans")
    proposal = models.OneToOneField(Proposal, on_delete=models.CASCADE, related_name="saved_plan")
    option_id = models.CharField(max_length=64)
    action_type = models.CharField(max_length=24)
    cap_rp = models.BigIntegerField(null=True, blank=True)
    target_date = models.DateField()
    deferred_goals_json = models.JSONField(default=list)
    is_active = models.BooleanField(default=True)
    applied_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        db_table = "saved_plans"
        indexes = [
            models.Index(fields=["user", "applied_at"], name="idx_saved_plan_user_applied"),
        ]
        constraints = [
            models.CheckConstraint(
                condition=Q(cap_rp__isnull=True) | Q(cap_rp__gte=0),
                name="chk_saved_plan_cap_nonneg",
            ),
        ]


class FeedbackLog(models.Model):
    """Riwayat keputusan manusia untuk penalti heuristik strategi adaptif."""

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    user = models.ForeignKey(User, on_delete=models.CASCADE, related_name="feedback_logs")
    proposal = models.ForeignKey(Proposal, on_delete=models.CASCADE, related_name="feedback_logs")
    strategy_type = models.CharField(max_length=32)
    decision = models.CharField(max_length=16, choices=DECISION_CHOICES)
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        db_table = "feedback_logs"
        indexes = [
            models.Index(fields=["user", "strategy_type", "decision"], name="idx_feedback_user_strategy"),
        ]
        constraints = [
            models.CheckConstraint(
                condition=Q(decision__in=["approve", "reject"]),
                name="chk_feedback_decision_valid",
            ),
        ]


class IdempotencyRecord(models.Model):
    """Cache respons mutasi dan keputusan agar percobaan ulang hanya dieksekusi sekali."""

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    key = models.CharField(max_length=128)
    user = models.ForeignKey(User, on_delete=models.CASCADE, related_name="idempotency_records")
    endpoint = models.CharField(max_length=128)
    status_code = models.IntegerField()
    response_json = models.JSONField()
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        db_table = "idempotency_records"
        constraints = [
            models.UniqueConstraint(
                fields=["user", "key", "endpoint"],
                name="uq_idempotency_user_key_endpoint",
            ),
        ]
