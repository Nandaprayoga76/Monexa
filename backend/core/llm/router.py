"""Router failover LLM terpadu dengan anggaran waktu bersama dan circuit breaker."""

from __future__ import annotations

import logging
import time
from collections.abc import Callable, Mapping, Sequence

from core.llm.circuit_breaker import CircuitBreaker
from core.llm.providers.base import LLMProvider
from core.llm.types import (
    MIN_USABLE_TURN_SECONDS,
    AllProvidersUnavailableError,
    CanonicalMessage,
    LLMProviderError,
    LLMResponse,
    ModelTarget,
    RoutingAttempt,
    ToolSpec,
)

DEFAULT_TOTAL_BUDGET_SECONDS = 20.0
DEFAULT_MAX_TRANSIENT_RETRIES = 1
DEFAULT_RETRY_BACKOFF_SECONDS = 0.2
IMMEDIATE_TRIP_CODES = frozenset({"auth_error", "model_not_found", "rate_limit"})

logger = logging.getLogger("core.llm")


class LLMRouter:
    """Mencoba daftar target model berurutan dalam satu batas waktu total."""

    def __init__(
        self,
        targets: Sequence[ModelTarget],
        providers: Mapping[str, LLMProvider],
        *,
        circuit_breaker: CircuitBreaker | None = None,
        total_budget_seconds: float = DEFAULT_TOTAL_BUDGET_SECONDS,
        max_transient_retries_per_target: int = DEFAULT_MAX_TRANSIENT_RETRIES,
        retry_backoff_seconds: float = DEFAULT_RETRY_BACKOFF_SECONDS,
        clock: Callable[[], float] = time.monotonic,
        sleeper: Callable[[float], None] = time.sleep,
    ) -> None:
        self._targets = tuple(targets)
        self._providers = dict(providers)
        self._circuit_breaker = circuit_breaker or CircuitBreaker(clock=clock)
        self._total_budget_seconds = float(total_budget_seconds)
        self._max_transient_retries = max(0, int(max_transient_retries_per_target))
        self._retry_backoff_seconds = max(0.0, float(retry_backoff_seconds))
        self._clock = clock
        self._sleeper = sleeper

    @property
    def targets(self) -> tuple[ModelTarget, ...]:
        return self._targets

    def complete(
        self,
        messages: Sequence[CanonicalMessage],
        tools: Sequence[ToolSpec] = (),
        *,
        deadline: float | None = None,
        temperature: float = 0.1,
    ) -> tuple[LLMResponse, list[RoutingAttempt]]:
        effective_deadline = (
            deadline if deadline is not None else self._clock() + self._total_budget_seconds
        )
        attempts: list[RoutingAttempt] = []

        for target in self._targets:
            if not target.api_key:
                attempts.append(
                    RoutingAttempt(
                        provider=target.provider,
                        model=target.model,
                        tier=target.tier,
                        status="skipped_no_key",
                    )
                )
                continue

            if self._circuit_breaker.is_open(target.provider, target.model):
                attempts.append(
                    RoutingAttempt(
                        provider=target.provider,
                        model=target.model,
                        tier=target.tier,
                        status="skipped_circuit_open",
                    )
                )
                continue

            provider = self._providers.get(target.provider)
            if provider is None:
                attempts.append(
                    RoutingAttempt(
                        provider=target.provider,
                        model=target.model,
                        tier=target.tier,
                        status="skipped_no_provider",
                    )
                )
                continue

            retries = 0
            while True:
                remaining = effective_deadline - self._clock()
                if remaining < MIN_USABLE_TURN_SECONDS:
                    attempts.append(
                        RoutingAttempt(
                            provider=target.provider,
                            model=target.model,
                            tier=target.tier,
                            status="budget_exhausted",
                        )
                    )
                    raise AllProvidersUnavailableError(
                        "Shared LLM wall-clock budget exhausted.",
                        attempts=tuple(attempts),
                    )

                timeout_s = min(target.max_turn_timeout_s, remaining)
                started = self._clock()
                try:
                    response = provider.complete(
                        target=target,
                        messages=messages,
                        tools=tools,
                        timeout_s=timeout_s,
                        temperature=temperature,
                    )
                except LLMProviderError as exc:
                    elapsed_ms = max(0, int((self._clock() - started) * 1000))
                    attempts.append(
                        RoutingAttempt(
                            provider=target.provider,
                            model=target.model,
                            tier=target.tier,
                            status="error",
                            error_code=exc.code,
                            latency_ms=elapsed_ms,
                        )
                    )
                    logger.warning(
                        "llm_attempt_failed provider=%s model=%s tier=%s code=%s latency_ms=%d",
                        target.provider,
                        target.model,
                        target.tier,
                        exc.code,
                        elapsed_ms,
                    )
                    remaining_after = effective_deadline - self._clock()
                    can_retry = (
                        exc.retryable
                        and retries < self._max_transient_retries
                        and remaining_after > MIN_USABLE_TURN_SECONDS + self._retry_backoff_seconds
                    )
                    if can_retry:
                        retries += 1
                        self._sleeper(self._retry_backoff_seconds)
                        continue

                    self._circuit_breaker.record_failure(
                        target.provider,
                        target.model,
                        trip_immediately=exc.code in IMMEDIATE_TRIP_CODES,
                        retry_after_s=exc.retry_after_s,
                    )
                    if not exc.failover_eligible:
                        raise AllProvidersUnavailableError(
                            f"Non-failover error from {target.provider}/{target.model}: {exc.code}",
                            attempts=tuple(attempts),
                        ) from exc
                    break

                self._circuit_breaker.record_success(target.provider, target.model)
                attempts.append(
                    RoutingAttempt(
                        provider=target.provider,
                        model=target.model,
                        tier=target.tier,
                        status="ok",
                        latency_ms=response.latency_ms,
                    )
                )
                logger.info(
                    "llm_attempt_ok provider=%s model=%s tier=%s latency_ms=%d",
                    target.provider,
                    target.model,
                    target.tier,
                    response.latency_ms,
                )
                return response, attempts

        raise AllProvidersUnavailableError(
            "All configured LLM providers are unavailable.",
            attempts=tuple(attempts),
        )
