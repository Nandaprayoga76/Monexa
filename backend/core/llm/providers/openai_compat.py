"""Adapter HTTP untuk endpoint kompatibel OpenAI Chat Completions (termasuk DeepSeek)."""

from __future__ import annotations

import json
import time
from collections.abc import Sequence
from typing import Any

from core.llm.types import (
    CanonicalMessage,
    LLMProviderError,
    LLMResponse,
    ModelTarget,
    ToolCall,
    ToolSpec,
)

DEFAULT_CHAT_COMPLETIONS_PATH = "/chat/completions"


def _parse_retry_after(raw_value: str | None) -> float | None:
    if not raw_value:
        return None
    try:
        parsed = float(raw_value.strip())
    except ValueError:
        return None
    return parsed if parsed > 0 else None


def _to_openai_messages(messages: Sequence[CanonicalMessage]) -> list[dict[str, Any]]:
    converted: list[dict[str, Any]] = []
    for msg in messages:
        if msg.role in ("system", "user"):
            converted.append({"role": msg.role, "content": msg.text or ""})
        elif msg.role == "assistant":
            entry: dict[str, Any] = {"role": "assistant", "content": msg.text or ""}
            if msg.tool_calls:
                entry["tool_calls"] = [
                    {
                        "id": tc.call_id,
                        "type": "function",
                        "function": {
                            "name": tc.name,
                            "arguments": json.dumps(tc.arguments, ensure_ascii=False),
                        },
                    }
                    for tc in msg.tool_calls
                ]
            converted.append(entry)
        elif msg.role == "tool":
            content = (
                json.dumps(msg.tool_result, ensure_ascii=False)
                if msg.tool_result is not None
                else (msg.text or "{}")
            )
            converted.append(
                {
                    "role": "tool",
                    "tool_call_id": msg.tool_call_id or "",
                    "content": content,
                }
            )
    return converted


def _to_openai_tools(tools: Sequence[ToolSpec]) -> list[dict[str, Any]]:
    return [
        {
            "type": "function",
            "function": {
                "name": tool.name,
                "description": tool.description,
                "parameters": tool.parameters_schema,
            },
        }
        for tool in tools
    ]


class OpenAICompatibleProvider:
    """Klien ringan berbasis httpx untuk penyedia Chat Completions berformat OpenAI."""

    def __init__(self, transport: Any | None = None) -> None:
        self._transport = transport

    def complete(
        self,
        target: ModelTarget,
        messages: Sequence[CanonicalMessage],
        tools: Sequence[ToolSpec],
        timeout_s: float,
        temperature: float = 0.1,
    ) -> LLMResponse:
        if not target.api_key:
            raise LLMProviderError(
                "API key is missing.",
                provider=target.provider,
                model=target.model,
                code="auth_error",
                retryable=False,
            )
        if not target.base_url:
            raise LLMProviderError(
                "Base URL is missing.",
                provider=target.provider,
                model=target.model,
                code="auth_error",
                retryable=False,
            )

        try:
            import httpx
        except ImportError as exc:
            raise LLMProviderError(
                "httpx dependency is not installed.",
                provider=target.provider,
                model=target.model,
                code="dependency_missing",
                retryable=False,
            ) from exc

        url = f"{target.base_url.rstrip('/')}{DEFAULT_CHAT_COMPLETIONS_PATH}"
        payload: dict[str, Any] = {
            "model": target.model,
            "messages": _to_openai_messages(messages),
            "temperature": temperature,
        }
        if tools:
            payload["tools"] = _to_openai_tools(tools)
            payload["tool_choice"] = "auto"

        headers = {
            "Authorization": f"Bearer {target.api_key}",
            "Content-Type": "application/json",
        }
        started = time.perf_counter()
        try:
            with httpx.Client(timeout=timeout_s, transport=self._transport) as client:
                response = client.post(url, json=payload, headers=headers)
        except httpx.TimeoutException as exc:
            raise LLMProviderError(
                "Provider request timed out.",
                provider=target.provider,
                model=target.model,
                code="timeout",
                retryable=False,
            ) from exc
        except httpx.HTTPError as exc:
            raise LLMProviderError(
                f"Provider network error: {type(exc).__name__}.",
                provider=target.provider,
                model=target.model,
                code="network_error",
                retryable=False,
            ) from exc

        latency_ms = max(0, int((time.perf_counter() - started) * 1000))
        self._raise_for_status(target, response)

        try:
            body = response.json()
        except ValueError as exc:
            raise LLMProviderError(
                "Provider returned invalid JSON.",
                provider=target.provider,
                model=target.model,
                code="malformed_response",
                retryable=False,
            ) from exc

        text, tool_calls = self._parse_choice(target, body)
        return LLMResponse(
            text=text,
            tool_calls=tool_calls,
            provider=target.provider,
            model=target.model,
            tier=target.tier,
            latency_ms=latency_ms,
        )

    def _raise_for_status(self, target: ModelTarget, response: Any) -> None:
        status = int(response.status_code)
        if 200 <= status < 300:
            return
        retry_after = _parse_retry_after(response.headers.get("Retry-After"))
        if status in (401, 403):
            code, retryable = "auth_error", False
        elif status == 404:
            code, retryable = "model_not_found", False
        elif status == 429:
            code, retryable = "rate_limit", True
        elif status >= 500:
            code, retryable = "server_error", True
        else:
            code, retryable = "http_error", False
        raise LLMProviderError(
            f"Provider returned HTTP {status}.",
            provider=target.provider,
            model=target.model,
            code=code,
            status_code=status,
            retryable=retryable,
            retry_after_s=retry_after,
        )

    def _parse_choice(
        self,
        target: ModelTarget,
        body: Any,
    ) -> tuple[str | None, tuple[ToolCall, ...]]:
        if not isinstance(body, dict):
            raise LLMProviderError(
                "Provider payload must be a JSON object.",
                provider=target.provider,
                model=target.model,
                code="malformed_response",
                retryable=False,
            )
        choices = body.get("choices")
        if not isinstance(choices, list) or not choices or not isinstance(choices[0], dict):
            raise LLMProviderError(
                "Provider payload missing choices.",
                provider=target.provider,
                model=target.model,
                code="malformed_response",
                retryable=False,
            )
        message = choices[0].get("message")
        if not isinstance(message, dict):
            raise LLMProviderError(
                "Provider choice missing message object.",
                provider=target.provider,
                model=target.model,
                code="malformed_response",
                retryable=False,
            )

        raw_content = message.get("content")
        text = raw_content if isinstance(raw_content, str) else None
        raw_calls = message.get("tool_calls") or []
        if not isinstance(raw_calls, list):
            raise LLMProviderError(
                "Provider tool_calls must be a list.",
                provider=target.provider,
                model=target.model,
                code="malformed_response",
                retryable=False,
            )

        parsed_calls: list[ToolCall] = []
        for idx, item in enumerate(raw_calls):
            if not isinstance(item, dict):
                raise LLMProviderError(
                    "Invalid tool call item.",
                    provider=target.provider,
                    model=target.model,
                    code="malformed_response",
                    retryable=False,
                )
            fn = item.get("function")
            if not isinstance(fn, dict) or not isinstance(fn.get("name"), str) or not fn["name"].strip():
                raise LLMProviderError(
                    "Tool call missing function name.",
                    provider=target.provider,
                    model=target.model,
                    code="malformed_response",
                    retryable=False,
                )
            raw_args = fn.get("arguments", "{}")
            if isinstance(raw_args, dict):
                args_dict = raw_args
            elif isinstance(raw_args, str):
                try:
                    decoded = json.loads(raw_args or "{}")
                except ValueError as exc:
                    raise LLMProviderError(
                        "Tool call arguments are not valid JSON.",
                        provider=target.provider,
                        model=target.model,
                        code="malformed_response",
                        retryable=False,
                    ) from exc
                if not isinstance(decoded, dict):
                    raise LLMProviderError(
                        "Tool call arguments must decode to an object.",
                        provider=target.provider,
                        model=target.model,
                        code="malformed_response",
                        retryable=False,
                    )
                args_dict = decoded
            else:
                raise LLMProviderError(
                    "Tool call arguments must be a JSON string or object.",
                    provider=target.provider,
                    model=target.model,
                    code="malformed_response",
                    retryable=False,
                )
            raw_id = item.get("id")
            call_id = raw_id.strip() if isinstance(raw_id, str) and raw_id.strip() else f"call_{idx}"
            parsed_calls.append(ToolCall(call_id=call_id, name=fn["name"].strip(), arguments=args_dict))

        return text, tuple(parsed_calls)
