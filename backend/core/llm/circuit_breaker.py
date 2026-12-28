"""Pemutus sirkuit (circuit breaker) per pasangan (provider, model) berbasis cooldown."""

from __future__ import annotations

import threading
import time
from collections.abc import Callable
from dataclasses import dataclass

DEFAULT_COOLDOWN_SECONDS = 60.0
DEFAULT_FAILURE_THRESHOLD = 2


@dataclass
class _CircuitState:
    consecutive_failures: int = 0
    open_until: float = 0.0


class CircuitBreaker:
    """Melacak kesehatan tiap target model secara thread-safe agar target bermasalah dilewati cepat."""

    def __init__(
        self,
        *,
        cooldown_seconds: float = DEFAULT_COOLDOWN_SECONDS,
        failure_threshold: int = DEFAULT_FAILURE_THRESHOLD,
        clock: Callable[[], float] = time.monotonic,
    ) -> None:
        self._cooldown_seconds = max(0.0, float(cooldown_seconds))
        self._failure_threshold = max(1, int(failure_threshold))
        self._clock = clock
        self._lock = threading.Lock()
        self._states: dict[tuple[str, str], _CircuitState] = {}

    def is_open(self, provider: str, model: str) -> bool:
        key = (provider, model)
        now = self._clock()
        with self._lock:
            state = self._states.get(key)
            if state is None:
                return False
            if state.open_until <= now:
                # Setelah cooldown selesai, izinkan satu percobaan ulang (half-open).
                state.open_until = 0.0
                return False
            return True

    def record_success(self, provider: str, model: str) -> None:
        key = (provider, model)
        with self._lock:
            self._states.pop(key, None)

    def record_failure(
        self,
        provider: str,
        model: str,
        *,
        trip_immediately: bool = False,
        retry_after_s: float | None = None,
    ) -> None:
        key = (provider, model)
        now = self._clock()
        with self._lock:
            state = self._states.setdefault(key, _CircuitState())
            state.consecutive_failures += 1
            if trip_immediately or state.consecutive_failures >= self._failure_threshold:
                cooldown = self._cooldown_seconds
                if retry_after_s is not None and retry_after_s > 0:
                    cooldown = max(cooldown, float(retry_after_s))
                state.open_until = now + cooldown
                state.consecutive_failures = 0

    def reset(self) -> None:
        with self._lock:
            self._states.clear()
