"""Adapter google-genai SDK dengan FunctionCallingConfig mode VALIDATED."""

from __future__ import annotations

import time
import uuid
from collections.abc import Callable, Sequence
from typing import Any

from core.llm.types import (
    CanonicalMessage,
    LLMProviderError,
    LLMResponse,
    ModelTarget,
    ToolCall,
    ToolSpec,
)

MIN_TIMEOUT_MS = 1000


def _build_gemini_contents(
    types_mod: Any,
    messages: Sequence[CanonicalMessage],
) -> tuple[str | None, list[Any]]:
    system_parts: list[str] = []
    contents: list[Any] = []
    pending_tool_parts: list[Any] = []

    def _flush_tool_parts() -> None:
        if pending_tool_parts:
            # Gabungkan hasil tool berurutan ke satu Content role='user' agar pergantian role valid.
            contents.append(types_mod.Content(role="user", parts=list(pending_tool_parts)))
            pending_tool_parts.clear()

    for msg in messages:
        if msg.role == "system":
            if msg.text:
                system_parts.append(msg.text)
            continue

        if msg.role == "tool":
            response_payload = msg.tool_result if msg.tool_result is not None else {"text": msg.text or ""}
            pending_tool_parts.append(
                types_mod.Part.from_function_response(
                    name=msg.tool_name or "unknown_tool",
                    response=response_payload,
                    id=msg.tool_call_id,
                )
            )
            continue

        _flush_tool_parts()
        if msg.role == "user":
            contents.append(
                types_mod.Content(
                    role="user",
                    parts=[types_mod.Part.from_text(text=msg.text or "")],
                )
            )
        elif msg.role == "assistant":
            parts: list[Any] = []
            if msg.text:
                parts.append(types_mod.Part.from_text(text=msg.text))
            for tc in msg.tool_calls:
                parts.append(
                    types_mod.Part(
                        function_call=types_mod.FunctionCall(
                            id=tc.call_id,
                            name=tc.name,
                            args=tc.arguments,
                        )
                    )
                )
            if parts:
                contents.append(types_mod.Content(role="model", parts=parts))

    _flush_tool_parts()
    system_instruction = "\n\n".join(system_parts) if system_parts else None
    return system_instruction, contents


def _normalize_sdk_error(target: ModelTarget, exc: Exception) -> LLMProviderError:
    raw_code = getattr(exc, "code", None)
    status_code = raw_code if isinstance(raw_code, int) else None
    if status_code in (401, 403):
        return LLMProviderError(
            f"Provider returned HTTP {status_code}.",
            provider=target.provider,
            model=target.model,
            code="auth_error",
            status_code=status_code,
            retryable=False,
        )
    if status_code == 404:
        return LLMProviderError(
            "Requested model was not found.",
            provider=target.provider,
            model=target.model,
            code="model_not_found",
            status_code=status_code,
            retryable=False,
        )
    if status_code == 429:
        return LLMProviderError(
            "Provider rate limit exceeded.",
            provider=target.provider,
            model=target.model,
            code="rate_limit",
            status_code=status_code,
            retryable=True,
        )
    if status_code is not None and status_code >= 500:
        return LLMProviderError(
            f"Provider server error HTTP {status_code}.",
            provider=target.provider,
            model=target.model,
            code="server_error",
            status_code=status_code,
            retryable=True,
        )
    if isinstance(exc, TimeoutError) or "timeout" in type(exc).__name__.lower():
        return LLMProviderError(
            "Provider request timed out.",
            provider=target.provider,
            model=target.model,
            code="timeout",
            retryable=False,
        )
    if isinstance(exc, OSError):
        return LLMProviderError(
            f"Provider network error: {type(exc).__name__}.",
            provider=target.provider,
            model=target.model,
            code="network_error",
            retryable=False,
        )
    return LLMProviderError(
        f"Provider error: {type(exc).__name__}.",
        provider=target.provider,
        model=target.model,
        code="provider_error",
        status_code=status_code,
        retryable=False,
    )


class GeminiProvider:
    """Adapter resmi google-genai untuk tier model Gemini."""

    def __init__(self, client_factory: Callable[[str], Any] | None = None) -> None:
        self._client_factory = client_factory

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

        try:
            from google import genai
            from google.genai import errors as genai_errors
            from google.genai import types
        except ImportError as exc:
            raise LLMProviderError(
                "google-genai dependency is not installed.",
                provider=target.provider,
                model=target.model,
                code="dependency_missing",
                retryable=False,
            ) from exc

        client = (
            self._client_factory(target.api_key)
            if self._client_factory is not None
            else genai.Client(api_key=target.api_key)
        )
        system_instruction, contents = _build_gemini_contents(types, messages)
        # Kontrak google-genai: HttpOptions.timeout menggunakan satuan milidetik (int).
        timeout_ms = max(MIN_TIMEOUT_MS, int(timeout_s * 1000))
        config_kwargs: dict[str, Any] = {
            "temperature": temperature,
            "http_options": types.HttpOptions(timeout=timeout_ms),
        }
        if system_instruction:
            config_kwargs["system_instruction"] = system_instruction
        if tools:
            declarations = [
                types.FunctionDeclaration(
                    name=tool.name,
                    description=tool.description,
                    parameters_json_schema=tool.parameters_schema,
                )
                for tool in tools
            ]
            config_kwargs["tools"] = [types.Tool(function_declarations=declarations)]
            config_kwargs["tool_config"] = types.ToolConfig(
                function_calling_config=types.FunctionCallingConfig(
                    mode=types.FunctionCallingConfigMode.VALIDATED,
                )
            )

        config = types.GenerateContentConfig(**config_kwargs)
        started = time.perf_counter()
        try:
            response = client.models.generate_content(
                model=target.model,
                contents=contents,
                config=config,
            )
        except genai_errors.APIError as exc:
            raise _normalize_sdk_error(target, exc) from exc
        except Exception as exc:
            raise _normalize_sdk_error(target, exc) from exc

        latency_ms = max(0, int((time.perf_counter() - started) * 1000))
        text, tool_calls = self._parse_response(target, response)
        return LLMResponse(
            text=text,
            tool_calls=tool_calls,
            provider=target.provider,
            model=target.model,
            tier=target.tier,
            latency_ms=latency_ms,
        )

    def _parse_response(
        self,
        target: ModelTarget,
        response: Any,
    ) -> tuple[str | None, tuple[ToolCall, ...]]:
        candidates = getattr(response, "candidates", None) or []
        if not candidates:
            raise LLMProviderError(
                "Provider response contained no candidates.",
                provider=target.provider,
                model=target.model,
                code="malformed_response",
                retryable=False,
            )
        content = getattr(candidates[0], "content", None)
        parts = getattr(content, "parts", None) or []

        text_chunks: list[str] = []
        tool_calls: list[ToolCall] = []
        for idx, part in enumerate(parts):
            part_text = getattr(part, "text", None)
            if isinstance(part_text, str) and part_text:
                text_chunks.append(part_text)
            fc = getattr(part, "function_call", None)
            if fc is not None:
                name = getattr(fc, "name", None)
                if not isinstance(name, str) or not name.strip():
                    raise LLMProviderError(
                        "Function call missing name.",
                        provider=target.provider,
                        model=target.model,
                        code="malformed_response",
                        retryable=False,
                    )
                raw_args = getattr(fc, "args", None)
                if raw_args is None:
                    args_dict: dict[str, Any] = {}
                elif isinstance(raw_args, dict):
                    args_dict = dict(raw_args)
                else:
                    raise LLMProviderError(
                        "Function call args must be a mapping.",
                        provider=target.provider,
                        model=target.model,
                        code="malformed_response",
                        retryable=False,
                    )
                raw_id = getattr(fc, "id", None)
                call_id = (
                    raw_id.strip()
                    if isinstance(raw_id, str) and raw_id.strip()
                    else f"gem_{idx}_{uuid.uuid4().hex[:8]}"
                )
                tool_calls.append(ToolCall(call_id=call_id, name=name.strip(), arguments=args_dict))

        combined_text = "\n".join(text_chunks).strip() if text_chunks else None
        return combined_text, tuple(tool_calls)
