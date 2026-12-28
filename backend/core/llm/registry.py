"""Pabrik registri target 4-tier LLM dari variabel lingkungan atau konfigurasi Django."""

from __future__ import annotations

import os
from collections.abc import Mapping

from core.llm.circuit_breaker import CircuitBreaker
from core.llm.providers.gemini import GeminiProvider
from core.llm.providers.openai_compat import OpenAICompatibleProvider
from core.llm.router import LLMRouter
from core.llm.types import (
    PROVIDER_DEEPSEEK,
    PROVIDER_GEMINI,
    TIER_PRIMARY,
    TIER_SECONDARY,
    TIER_TERTIARY,
    ModelTarget,
)

DEFAULT_DEEPSEEK_BASE_URL = "https://api.deepseek.com/v1"
DEFAULT_DEEPSEEK_MODEL = "deepseek-flash"
DEFAULT_GEMINI_PRIMARY_MODEL = "gemini-3.8-flash"
DEFAULT_GEMINI_SECONDARY_MODEL = "gemini-3.1-flash"

DEFAULT_TOTAL_BUDGET_SECONDS = 20.0
DEFAULT_CIRCUIT_COOLDOWN_SECONDS = 60.0
DEFAULT_DEEPSEEK_TIMEOUT_SECONDS = 7.0
DEFAULT_GEMINI_PRIMARY_TIMEOUT_SECONDS = 6.0
DEFAULT_GEMINI_SECONDARY_TIMEOUT_SECONDS = 5.0

_default_circuit_breaker = CircuitBreaker(cooldown_seconds=DEFAULT_CIRCUIT_COOLDOWN_SECONDS)


def _read_float(source: Mapping[str, str], key: str, default: float) -> float:
    raw = (source.get(key) or "").strip()
    if not raw:
        return default
    try:
        value = float(raw)
    except ValueError:
        return default
    return value if value > 0 else default


def build_targets_from_env(env: Mapping[str, str] | None = None) -> list[ModelTarget]:
    """Susun urutan tier: DeepSeek primary -> Gemini 3.8 Flash -> Gemini 3.1 Flash."""
    source = os.environ if env is None else env
    deepseek_key = (source.get("DEEPSEEK_API_KEY") or "").strip()
    deepseek_base = (
        (source.get("DEEPSEEK_BASE_URL") or DEFAULT_DEEPSEEK_BASE_URL).strip().rstrip("/")
        or DEFAULT_DEEPSEEK_BASE_URL
    )
    deepseek_model = (source.get("DEEPSEEK_MODEL") or DEFAULT_DEEPSEEK_MODEL).strip() or DEFAULT_DEEPSEEK_MODEL

    gemini_key = (source.get("GEMINI_API_KEY") or "").strip()
    gemini_primary_model = (
        (source.get("GEMINI_PRIMARY_MODEL") or DEFAULT_GEMINI_PRIMARY_MODEL).strip()
        or DEFAULT_GEMINI_PRIMARY_MODEL
    )
    gemini_secondary_model = (
        (source.get("GEMINI_SECONDARY_MODEL") or DEFAULT_GEMINI_SECONDARY_MODEL).strip()
        or DEFAULT_GEMINI_SECONDARY_MODEL
    )

    return [
        ModelTarget(
            provider=PROVIDER_DEEPSEEK,
            model=deepseek_model,
            tier=TIER_PRIMARY,
            max_turn_timeout_s=_read_float(
                source, "LLM_DEEPSEEK_TIMEOUT_SECONDS", DEFAULT_DEEPSEEK_TIMEOUT_SECONDS
            ),
            api_key=deepseek_key,
            base_url=deepseek_base,
        ),
        ModelTarget(
            provider=PROVIDER_GEMINI,
            model=gemini_primary_model,
            tier=TIER_SECONDARY,
            max_turn_timeout_s=_read_float(
                source, "LLM_GEMINI_PRIMARY_TIMEOUT_SECONDS", DEFAULT_GEMINI_PRIMARY_TIMEOUT_SECONDS
            ),
            api_key=gemini_key,
        ),
        ModelTarget(
            provider=PROVIDER_GEMINI,
            model=gemini_secondary_model,
            tier=TIER_TERTIARY,
            max_turn_timeout_s=_read_float(
                source, "LLM_GEMINI_SECONDARY_TIMEOUT_SECONDS", DEFAULT_GEMINI_SECONDARY_TIMEOUT_SECONDS
            ),
            api_key=gemini_key,
        ),
    ]


def build_default_providers() -> dict[str, object]:
    return {
        PROVIDER_DEEPSEEK: OpenAICompatibleProvider(),
        PROVIDER_GEMINI: GeminiProvider(),
    }


def build_router_from_env(
    env: Mapping[str, str] | None = None,
    *,
    circuit_breaker: CircuitBreaker | None = None,
) -> LLMRouter:
    source = os.environ if env is None else env
    cooldown = _read_float(source, "LLM_CIRCUIT_COOLDOWN_SECONDS", DEFAULT_CIRCUIT_COOLDOWN_SECONDS)
    total_budget = _read_float(source, "LLM_TOTAL_BUDGET_SECONDS", DEFAULT_TOTAL_BUDGET_SECONDS)
    cb = circuit_breaker if circuit_breaker is not None else CircuitBreaker(cooldown_seconds=cooldown)
    return LLMRouter(
        targets=build_targets_from_env(source),
        providers=build_default_providers(),  # type: ignore[arg-type]
        circuit_breaker=cb,
        total_budget_seconds=total_budget,
    )


def get_default_router() -> LLMRouter:
    """Bangun router dari konfigurasi Django settings dengan circuit breaker bersama."""
    from django.conf import settings

    targets = [
        ModelTarget(
            provider=PROVIDER_DEEPSEEK,
            model=settings.DEEPSEEK_MODEL,
            tier=TIER_PRIMARY,
            max_turn_timeout_s=settings.LLM_DEEPSEEK_TIMEOUT_SECONDS,
            api_key=settings.DEEPSEEK_API_KEY,
            base_url=settings.DEEPSEEK_BASE_URL,
        ),
        ModelTarget(
            provider=PROVIDER_GEMINI,
            model=settings.GEMINI_PRIMARY_MODEL,
            tier=TIER_SECONDARY,
            max_turn_timeout_s=settings.LLM_GEMINI_PRIMARY_TIMEOUT_SECONDS,
            api_key=settings.GEMINI_API_KEY,
        ),
        ModelTarget(
            provider=PROVIDER_GEMINI,
            model=settings.GEMINI_SECONDARY_MODEL,
            tier=TIER_TERTIARY,
            max_turn_timeout_s=settings.LLM_GEMINI_SECONDARY_TIMEOUT_SECONDS,
            api_key=settings.GEMINI_API_KEY,
        ),
    ]
    return LLMRouter(
        targets=targets,
        providers=build_default_providers(),  # type: ignore[arg-type]
        circuit_breaker=_default_circuit_breaker,
        total_budget_seconds=settings.LLM_TOTAL_BUDGET_SECONDS,
    )


def reset_default_circuit_breaker() -> None:
    _default_circuit_breaker.reset()
