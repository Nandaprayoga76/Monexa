"""Protokol antarmuka bersama untuk seluruh adapter penyedia LLM."""

from __future__ import annotations

from collections.abc import Sequence
from typing import Protocol

from core.llm.types import CanonicalMessage, LLMResponse, ModelTarget, ToolSpec


class LLMProvider(Protocol):
    def complete(
        self,
        target: ModelTarget,
        messages: Sequence[CanonicalMessage],
        tools: Sequence[ToolSpec],
        timeout_s: float,
        temperature: float = 0.1,
    ) -> LLMResponse: ...
