"""Registrasi model inti ke antarmuka admin Django untuk inspeksi operasional."""

from django.contrib import admin

from core.models import (
    AccountProfile,
    AgendaEvent,
    AgendaOccurrenceRealization,
    AgentRun,
    AgentThread,
    FeedbackLog,
    IdempotencyRecord,
    Proposal,
    RefreshToken,
    SavedPlan,
    SavingsGoal,
    Transaction,
    User,
)

admin.site.register(User)
admin.site.register(RefreshToken)
admin.site.register(AccountProfile)
admin.site.register(SavingsGoal)
admin.site.register(Transaction)
admin.site.register(AgendaEvent)
admin.site.register(AgendaOccurrenceRealization)
admin.site.register(AgentThread)
admin.site.register(AgentRun)
admin.site.register(Proposal)
admin.site.register(SavedPlan)
admin.site.register(FeedbackLog)
admin.site.register(IdempotencyRecord)
