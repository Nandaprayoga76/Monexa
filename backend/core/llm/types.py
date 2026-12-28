"""Tipe kanonis dan pengecualian untuk router LLM multi-penyedia."""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any, Literal

PROVIDER_DEEPSEEK = "deepseek"
PROVIDER_GEMINI = "gemini"

TIER_PRIMARY = "primary"
TIER_SECONDARY = "secondary"
TIER_TERTIARY = "tertiary"

MIN_USABLE_TURN_SECONDS = 1.5

MessageRole = Literal["system", "user", "assistant", "tool"]


@dataclass(frozen=True)
class ModelTarget:
    """Konfigurasi satu target model dalam rantai failover LLM."""

    provider: str
    model: str
    tier: str
    max_turn_timeout_s: float
    api_key: str = field(default="", repr=False)
    base_url: str | None = None

    @property
    def key(self) -> tuple[str, str]:
        return (self.provider, self.model)


@dataclass(frozen=True)
class ToolSpec:
    """Definisi tool kanonis berbasis JSON Schema yang netral terhadap penyedia."""

    name: str
    description: str
    parameters_schema: dict[str, Any]


@dataclass(frozen=True)
class ToolCall:
    call_id: str
    name: str
    arguments: dict[str, Any]


@dataclass(frozen=True)
class CanonicalMessage:
    role: MessageRole
    text: str | None = None
    tool_calls: tuple[ToolCall, ...] = ()
    tool_call_id: str | None = None
    tool_name: str | None = None
    tool_result: dict[str, Any] | None = None


@dataclass(frozen=True)
class LLMResponse:
    text: str | None
    tool_calls: tuple[ToolCall, ...]
    provider: str
    model: str
    tier: str
    latency_ms: int


@dataclass(frozen=True)
class RoutingAttempt:
    provider: str
    model: str
    tier: str
    status: str
    error_code: str | None = None
    latency_ms: int = 0


class LLMProviderError(Exception):
    """Error ternormalisasi dari adapter penyedia LLM untuk keputusan retry/failover."""

    def __init__(
        self,
        message: str,
        *,
        provider: str,
        model: str,
        code: str,
        status_code: int | None = None,
        retryable: bool = False,
        failover_eligible: bool = True,
        retry_after_s: float | None = None,
    ) -> None:
        super().__init__(message)
        self.provider = provider
        self.model = model
        self.code = code
        self.status_code = status_code
        self.retryable = retryable
        self.failover_eligible = failover_eligible
        self.retry_after_s = retry_after_s


class AllProvidersUnavailableError(Exception):
    """Dilempar saat seluruh tier LLM gagal, tidak terkonfigurasi, atau kehabisan anggaran waktu."""

    def __init__(self, reason: str, attempts: tuple[RoutingAttempt, ...] = ()) -> None:
        super().__init__(reason)
        self.reason = reason
        self.attempts = attempts
