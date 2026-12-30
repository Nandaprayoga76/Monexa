"""Pengujian unit router LLM 4-tier, adapter DeepSeek/Gemini, dan circuit breaker."""

from __future__ import annotations

import json
import sys
import unittest
from pathlib import Path
from types import SimpleNamespace
from typing import Any

import httpx

BACKEND_DIR = Path(__file__).resolve().parent.parent
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

from core.llm.circuit_breaker import CircuitBreaker  # noqa: E402
from core.llm.providers.gemini import GeminiProvider  # noqa: E402
from core.llm.providers.openai_compat import OpenAICompatibleProvider  # noqa: E402
from core.llm.registry import build_targets_from_env  # noqa: E402
from core.llm.router import LLMRouter  # noqa: E402
from core.llm.types import (  # noqa: E402
    PROVIDER_DEEPSEEK,
    PROVIDER_GEMINI,
    TIER_PRIMARY,
    TIER_SECONDARY,
    TIER_TERTIARY,
    AllProvidersUnavailableError,
    CanonicalMessage,
    LLMProviderError,
    LLMResponse,
    ModelTarget,
    ToolCall,
    ToolSpec,
)

SAMPLE_TOOL = ToolSpec(
    name="get_conflicts",
    description="Check cashflow conflicts.",
    parameters_schema={
        "type": "object",
        "properties": {"purchase_amount_rp": {"type": "integer"}},
        "required": ["purchase_amount_rp"],
    },
)


class _FakeClock:
    def __init__(self, start: float = 0.0) -> None:
        self.now = start

    def __call__(self) -> float:
        return self.now

    def advance(self, seconds: float) -> None:
        self.now += seconds


class _StubProvider:
    def __init__(self, outcomes: dict[str, list[LLMResponse | LLMProviderError]]) -> None:
        self._outcomes = {k: list(v) for k, v in outcomes.items()}
        self.calls: list[tuple[str, str, float]] = []

    def complete(
        self,
        target: ModelTarget,
        messages: Any,
        tools: Any,
        timeout_s: float,
        temperature: float = 0.1,
    ) -> LLMResponse:
        self.calls.append((target.provider, target.model, timeout_s))
        queue = self._outcomes.get(target.model)
        if not queue:
            raise LLMProviderError(
                "No stub outcome configured.",
                provider=target.provider,
                model=target.model,
                code="server_error",
                retryable=False,
            )
        item = queue.pop(0)
        if isinstance(item, LLMProviderError):
            raise item
        return item


class RegistryTests(unittest.TestCase):
    def test_default_targets_order_and_models(self) -> None:
        targets = build_targets_from_env({})
        self.assertEqual(len(targets), 3)
        self.assertEqual(
            [(t.provider, t.model, t.tier) for t in targets],
            [
                (PROVIDER_DEEPSEEK, "deepseek-flash", TIER_PRIMARY),
                (PROVIDER_GEMINI, "gemini-3.8-flash", TIER_SECONDARY),
                (PROVIDER_GEMINI, "gemini-3.1-flash", TIER_TERTIARY),
            ],
        )


class OpenAICompatibleProviderTests(unittest.TestCase):
    def test_parses_tool_calls_and_sends_openai_format(self) -> None:
        captured: dict[str, Any] = {}

        def _handler(request: httpx.Request) -> httpx.Response:
            captured["url"] = str(request.url)
            captured["auth"] = request.headers.get("authorization")
            captured["body"] = json.loads(request.content.decode("utf-8"))
            return httpx.Response(
                200,
                json={
                    "choices": [
                        {
                            "message": {
                                "role": "assistant",
                                "content": "",
                                "tool_calls": [
                                    {
                                        "id": "call_abc",
                                        "type": "function",
                                        "function": {
                                            "name": "get_conflicts",
                                            "arguments": json.dumps({"purchase_amount_rp": 200000}),
                                        },
                                    }
                                ],
                            }
                        }
                    ]
                },
            )

        target = ModelTarget(
            provider=PROVIDER_DEEPSEEK,
            model="deepseek-flash",
            tier=TIER_PRIMARY,
            max_turn_timeout_s=7.0,
            api_key="ds-test-key",
            base_url="https://api.deepseek.com/v1",
        )
        provider = OpenAICompatibleProvider(transport=httpx.MockTransport(_handler))
        messages = [
            CanonicalMessage(role="system", text="System rule."),
            CanonicalMessage(role="user", text="Check Rp200.000"),
            CanonicalMessage(
                role="assistant",
                tool_calls=(ToolCall("call_0", "get_conflicts", {"purchase_amount_rp": 200000}),),
            ),
            CanonicalMessage(
                role="tool",
                tool_call_id="call_0",
                tool_name="get_conflicts",
                tool_result={"is_safe": False},
            ),
        ]
        response = provider.complete(target, messages, [SAMPLE_TOOL], timeout_s=5.0)
        self.assertEqual(captured["url"], "https://api.deepseek.com/v1/chat/completions")
        self.assertEqual(captured["auth"], "Bearer ds-test-key")
        self.assertEqual(captured["body"]["model"], "deepseek-flash")
        self.assertEqual(captured["body"]["tool_choice"], "auto")
        self.assertEqual(response.tool_calls[0].name, "get_conflicts")
        self.assertEqual(response.tool_calls[0].arguments, {"purchase_amount_rp": 200000})

    def test_normalizes_http_errors_and_retry_after(self) -> None:
        def _handler(_request: httpx.Request) -> httpx.Response:
            return httpx.Response(429, headers={"Retry-After": "12"}, json={"error": "rate limit"})

        target = ModelTarget(
            provider=PROVIDER_DEEPSEEK,
            model="deepseek-flash",
            tier=TIER_PRIMARY,
            max_turn_timeout_s=7.0,
            api_key="ds-test-key",
            base_url="https://api.deepseek.com/v1",
        )
        provider = OpenAICompatibleProvider(transport=httpx.MockTransport(_handler))
        with self.assertRaises(LLMProviderError) as ctx:
            provider.complete(target, [CanonicalMessage(role="user", text="hi")], [], timeout_s=5.0)
        self.assertEqual(ctx.exception.code, "rate_limit")
        self.assertTrue(ctx.exception.retryable)
        self.assertEqual(ctx.exception.retry_after_s, 12.0)


class GeminiProviderTests(unittest.TestCase):
    def test_validated_mode_timeout_ms_and_tool_grouping(self) -> None:
        captured: dict[str, Any] = {}

        class _FakeModels:
            def generate_content(self, *, model: str, contents: Any, config: Any) -> Any:
                captured["model"] = model
                captured["contents"] = contents
                captured["config"] = config
                return SimpleNamespace(
                    candidates=[
                        SimpleNamespace(
                            content=SimpleNamespace(
                                parts=[
                                    SimpleNamespace(
                                        text='{"status":"proposal_ready","message":"Safe cap Rp50.000."}',
                                        function_call=None,
                                    )
                                ]
                            )
                        )
                    ]
                )

        def _factory(_api_key: str) -> Any:
            return SimpleNamespace(models=_FakeModels())

        target = ModelTarget(
            provider=PROVIDER_GEMINI,
            model="gemini-3.8-flash",
            tier=TIER_SECONDARY,
            max_turn_timeout_s=6.0,
            api_key="gem-test-key",
        )
        provider = GeminiProvider(client_factory=_factory)
        messages = [
            CanonicalMessage(role="system", text="System prompt."),
            CanonicalMessage(role="user", text="Check purchase."),
            CanonicalMessage(
                role="assistant",
                tool_calls=(
                    ToolCall("c1", "get_conflicts", {"purchase_amount_rp": 200000}),
                    ToolCall("c2", "get_behavior", {}),
                ),
            ),
            CanonicalMessage(
                role="tool",
                tool_call_id="c1",
                tool_name="get_conflicts",
                tool_result={"breach": True},
            ),
            CanonicalMessage(
                role="tool",
                tool_call_id="c2",
                tool_name="get_behavior",
                tool_result={"expense_7d_rp": 0},
            ),
        ]
        response = provider.complete(target, messages, [SAMPLE_TOOL], timeout_s=4.5)
        self.assertEqual(captured["model"], "gemini-3.8-flash")
        self.assertEqual(captured["config"].http_options.timeout, 4500)
        self.assertEqual(
            captured["config"].tool_config.function_calling_config.mode.value,
            "VALIDATED",
        )
        # Dua pesan tool berurutan wajib digabung ke satu Content role='user'.
        self.assertEqual(len(captured["contents"]), 3)
        self.assertEqual(captured["contents"][2].role, "user")
        self.assertEqual(len(captured["contents"][2].parts), 2)
        self.assertIn("Safe cap Rp50.000", response.text or "")


class LLMRouterTests(unittest.TestCase):
    def _targets(self) -> list[ModelTarget]:
        return [
            ModelTarget(PROVIDER_DEEPSEEK, "deepseek-flash", TIER_PRIMARY, 7.0, api_key="k1", base_url="https://x"),
            ModelTarget(PROVIDER_GEMINI, "gemini-3.8-flash", TIER_SECONDARY, 6.0, api_key="k2"),
            ModelTarget(PROVIDER_GEMINI, "gemini-3.1-flash", TIER_TERTIARY, 5.0, api_key="k2"),
        ]

    def test_cascades_across_all_three_tiers_and_respects_budget(self) -> None:
        clock = _FakeClock()
        ds = _StubProvider(
            {
                "deepseek-flash": [
                    LLMProviderError("429", provider=PROVIDER_DEEPSEEK, model="deepseek-flash", code="rate_limit", retryable=True),
                    LLMProviderError("429", provider=PROVIDER_DEEPSEEK, model="deepseek-flash", code="rate_limit", retryable=True),
                ]
            }
        )
        gem = _StubProvider(
            {
                "gemini-3.8-flash": [
                    LLMProviderError("timeout", provider=PROVIDER_GEMINI, model="gemini-3.8-flash", code="timeout", retryable=False),
                ],
                "gemini-3.1-flash": [
                    LLMResponse("ok tier 3", (), PROVIDER_GEMINI, "gemini-3.1-flash", TIER_TERTIARY, 120),
                ],
            }
        )
        cb = CircuitBreaker(cooldown_seconds=60.0, clock=clock)
        router = LLMRouter(
            self._targets(),
            {PROVIDER_DEEPSEEK: ds, PROVIDER_GEMINI: gem},
            circuit_breaker=cb,
            total_budget_seconds=20.0,
            clock=clock,
            sleeper=lambda _s: None,
        )
        resp, attempts = router.complete([CanonicalMessage(role="user", text="hi")])
        self.assertEqual(resp.model, "gemini-3.1-flash")
        self.assertEqual(resp.tier, TIER_TERTIARY)
        self.assertEqual(attempts[-1].status, "ok")

        # Circuit breaker wajib melewati deepseek-flash pada request berikutnya.
        self.assertTrue(cb.is_open(PROVIDER_DEEPSEEK, "deepseek-flash"))
        ds_calls_before = len(ds.calls)
        gem._outcomes["gemini-3.8-flash"] = [
            LLMResponse("ok tier 2", (), PROVIDER_GEMINI, "gemini-3.8-flash", TIER_SECONDARY, 80)
        ]
        resp2, attempts2 = router.complete([CanonicalMessage(role="user", text="hi")])
        self.assertEqual(len(ds.calls), ds_calls_before)
        self.assertEqual(resp2.model, "gemini-3.8-flash")
        self.assertEqual(attempts2[0].status, "skipped_circuit_open")

        # Setelah cooldown habis, tier 1 boleh dicoba kembali (half-open).
        clock.advance(61.0)
        self.assertFalse(cb.is_open(PROVIDER_DEEPSEEK, "deepseek-flash"))

    def test_raises_when_all_tiers_unavailable_or_budget_exhausted(self) -> None:
        clock = _FakeClock()
        ds = _StubProvider(
            {
                "deepseek-flash": [
                    LLMProviderError("down", provider=PROVIDER_DEEPSEEK, model="deepseek-flash", code="server_error", retryable=False),
                ]
            }
        )
        gem = _StubProvider(
            {
                "gemini-3.8-flash": [
                    LLMProviderError("down", provider=PROVIDER_GEMINI, model="gemini-3.8-flash", code="server_error", retryable=False),
                ],
                "gemini-3.1-flash": [
                    LLMProviderError("down", provider=PROVIDER_GEMINI, model="gemini-3.1-flash", code="server_error", retryable=False),
                ],
            }
        )
        router = LLMRouter(
            self._targets(),
            {PROVIDER_DEEPSEEK: ds, PROVIDER_GEMINI: gem},
            total_budget_seconds=20.0,
            clock=clock,
            sleeper=lambda _s: None,
        )
        with self.assertRaises(AllProvidersUnavailableError):
            router.complete([CanonicalMessage(role="user", text="hi")])

        # Jika anggaran tersisa < MIN_USABLE_TURN_SECONDS, langsung berhenti.
        with self.assertRaises(AllProvidersUnavailableError) as ctx:
            router.complete([CanonicalMessage(role="user", text="hi")], deadline=clock() + 0.5)
        self.assertEqual(ctx.exception.attempts[0].status, "budget_exhausted")


if __name__ == "__main__":
    unittest.main()
