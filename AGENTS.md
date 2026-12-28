# AGENTS.md — Coding Agent Guidelines

Mandatory reference for every coding agent and contributor writing, modifying, or reviewing code in this repository.

## 1. Project Overview & Architecture

Agent-first personal cashflow planning application with a decoupled architecture:
- **Android Native Client** (`android/`): Kotlin, Jetpack Compose, Material 3, Retrofit/OkHttp, Kotlinx Serialization, Vico (or Compose Canvas).
- **Backend API** (`backend/`): Python 3.12+, Django 5.2 LTS, Django Ninja, Gunicorn, PostgreSQL 16+ (`psycopg` v3).
- **AI Orchestrator**: Multi-provider 4-tier failover router (`backend/core/llm/`) with manual server-bound tool loop (`backend/core/orchestrator.py`, `backend/core/agent_tools.py`) and domain/anti-abuse guardrails (`backend/core/guardrails.py`):
  1. **Tier 1 (Primary):** DeepSeek API via OpenAI-compatible Chat Completions format (`deepseek-flash`).
  2. **Tier 2 (Secondary):** Google Gemini via `google-genai` SDK (`gemini-3.8-flash`, `VALIDATED` mode).
  3. **Tier 3 (Tertiary):** Google Gemini via `google-genai` SDK (`gemini-3.1-flash`, `VALIDATED` mode).
  4. **Tier 4 (Final Fallback, Non-AI):** Deterministic local simulation (`backend/engine.py`, `mode="local_fallback"`).

Separation of concerns is strict: **the LLM handles reasoning only**, **Python (`backend/engine.py`) handles all Rupiah arithmetic**, and **PostgreSQL handles ACID persistence**.

## 2. Naming & Comment Conventions (Mandatory)

All code identifiers must be written in **English**, while all source-file introductory descriptions and code comments must be written in **Indonesian**.

- **Source file names:** use `snake_case` (Python examples: `engine.py`, `scrubber.py`, `test_engine.py`). Kotlin files under `android/` follow standard Kotlin convention (`PascalCase.kt`).
- **Functions & methods:** use `snake_case` in English. Add a leading `_` prefix to helper/internal functions (examples: `_require_int`, `_mask_phone`, `_f01_events`).
- **Variables:** use `snake_case` in English.
- **Constants:** use `UPPER_CASE` (`UPPER_SNAKE_CASE`) in English and place them at the **very top of the source file** (right after imports) whenever possible.
- **Classes:** use `PascalCase` in English (including `dataclass`, Django models, Pydantic schemas, and type aliases).
- **File introductory description:** include a short introductory description in **Indonesian** at the very top of every source file (module docstring in Python).
- **Minimal comment rule:** only add comments/docstrings when a function or block is **too complex**, **may invoke ambiguity**, or **references external functions/methods/contracts**. Avoid comments that merely restate a function or variable name.
- **Generalized naming:** do not hardcode a static product name in comments, file headers, or generic module/function names; reference the `APP_NAME` environment variable whenever app identity is involved.

## 3. Critical Design Choices (Non-Negotiable)

- **App Name Abstraction (`APP_NAME`):** the product name may change (see `.env.example`). Every product-name reference in UI branding or backend modules must read `APP_NAME` from env. The UI must refer only to `<APP_NAME> Cloud AI` without disclosing the underlying model or provider.
- **Time Pivot & Audit Timestamps:**
  - All business dates use `YYYY-MM-DD` in **`Asia/Jakarta` (WIB, UTC+7, no DST)**.
  - All audit timestamps (`created_at`, `updated_at`, `applied_at`, `expires_at`) must be stored in **UTC** (`TIMESTAMPTZ`).
- **Currency (IDR) & Arithmetic:**
  - All Rupiah amounts are stored and computed strictly as **Python `int`** and **PostgreSQL `BIGINT`** (`CHECK > 0` for transactions and agenda events).
  - Never use `float` for money. Explicitly reject `bool` at integer validation boundaries (since `bool` subclasses `int` in Python).
- **Actual Balance Invariant:**
  - `actual_balance = opening_rp + sum(realized_incomes) - sum(realized_expenses)`.
  - Agenda items, hypothetical purchases, saved spending caps (`saved_plans`), and AI drafts **never** alter `actual_balance`.
- **3-Scenario Projection (No Fake Probabilities):**
  - `conservative`: excludes all `income_uncertain` events.
  - `scheduled`: includes `income_uncertain` on `due_date`.
  - `delayed`: shifts `income_uncertain` by `+7` calendar days.
  - Valid horizons are strictly `(14, 30, 60, 90)` days.
  - Overdue unpaid obligations carry forward onto day `H` exactly once per occurrence; overdue unreceived income is never counted as cash.
  - `balance == reserve_rp` is considered safe; the first breach occurs when `balance < reserve_rp`.
  - The resolver evaluates up to `2^8 = 256` deferral combinations across at most 8 non-recurring flexible goals (priority `1` lowest to `5` highest) and returns at most 3 safe options under the `conservative` scenario (or 0 options with exact breach date and shortfall).
- **Two-Layer PII Privacy (No Presidio):**
  1. Strict PostgreSQL schema allowlist — `username`, `email`, `title`, and `note` columns are never sent to the LLM.
  2. Deterministic regex scrubber `<1 ms` (`backend/scrubber.py`) for `goal_text` and `user_constraint` before calling the LLM.
- **Agent Safety Boundaries & 4-Tier Failover:**
  - Never add `approve_proposal`, `commit_plan`, or `modify_balance` tools. Decisions may only be committed via `POST /api/decision` by an authenticated human.
  - LLM routing chain: Tier 1 DeepSeek (`deepseek-flash`, OpenAI-compatible format) → Tier 2 Gemini (`gemini-3.8-flash`, `google-genai`) → Tier 3 Gemini (`gemini-3.1-flash`, `google-genai`) → Tier 4 deterministic local simulation (`backend/engine.py`). Per-`(provider, model)` circuit breaker skips unhealthy tiers during cooldown; UI sees only `<APP_NAME> Cloud AI` (never provider/model names).
  - Strict domain grounding & anti-abuse guardrails (`backend/core/guardrails.py`): pre-LLM fast-path gate blocks arbitrary code generation, credential/env/system-prompt extraction, permanent non-goals, and unrelated off-topic requests; post-output sanitizer strips/blocks code fences, secrets, and provider/model identifiers.
  - Runtime caps: max **5 tool turns** and **20 seconds** shared total wall-clock budget across all tiers.
  - `POST /api/plan` and automatic orchestrator Tier-4 fallback are strictly reserved for when live AI tiers fail, time out, or hit loop guards.
- **Concurrency, Isolation & Idempotency (PostgreSQL):**
  - Wrap all mutations and decisions in `transaction.atomic()` with `AccountProfile.objects.select_for_update()`.
  - Validate `expected_version` (`409 STALE_VERSION` if stale) and mark open proposals `stale` when `version` increments.
  - Mutating endpoints must honor `Idempotency-Key` (`UNIQUE (user_id, key, endpoint)`).
  - Enforce strict per-account isolation on every query (`user_id=request.auth.id`, return `403` for cross-account access).
  - Keep `realized_tx_id` unique on `agenda_events` to prevent double realization.
- **Production `/api/demo/*` Policy:**
  - When `APP_ENV=production`, all `/api/demo/*` endpoints are **disabled by default** (not registered on the router or returning `404`), unless explicitly enabled via `ENABLE_DEMO_ENDPOINTS=true` (for example, `/api/demo/reset-f01` during competition judging).
  - Even when enabled, demo endpoints must restrict operations strictly to accounts with `is_demo=True`.
- **Permanent Non-Goals & Secret Hygiene:**
  - No real fund transfers, bill payments, bank scraping/credentials, investment advice, or guaranteed financial return claims.
  - Never commit `.env`, `DEEPSEEK_API_KEY`, `GEMINI_API_KEY`, `.jks` keystores, `.sql` dumps, or `__pycache__/`.

## 4. Project Directives

### Packages & Dependencies (`requirements.txt`)
- Installed backend dependencies (`requirements.txt`): `Django==5.2.20`, `django-ninja==1.8.0`, `google-genai==3.12.0`, `gunicorn==27.0.1`, `httpx==0.28.1`, `psycopg==3.3.11`, `psycopg-binary==3.3.11`, `pydantic==2.14.4`, `PyJWT==2.15.1` (plus their dependencies).
- **Isolation rule:** `backend/engine.py` and `backend/scrubber.py` must remain *pure Python* (stdlib only, no Django or Gemini imports). `backend/core/llm/` (except `get_default_router()` in `registry.py`) and `backend/core/guardrails.py` must remain usable without Django setup.

### Directory Structure
```text
.
├── AGENTS.md           # Coding conventions and agent directives
├── README.md           # Project overview and local setup guide
├── .env.example        # Environment variable template (APP_NAME, APP_ENV, DB_*, DEEPSEEK_*, GEMINI_*)
├── .gitignore          # Excludes .env, .venv*, .local/, .jks, .sql
├── requirements.txt    # Backend Python dependencies
├── backend/
│   ├── engine.py       # Pure-Python deterministic cash engine & 256-combo resolver
│   ├── scrubber.py     # Pure-Python deterministic regex PII scrubber (<1 ms)
│   ├── config/         # Django settings, URLs, WSGI/ASGI
│   ├── core/
│   │   ├── llm/        # Unified 4-tier LLM router, circuit breaker, DeepSeek & Gemini adapters
│   │   ├── guardrails.py   # Pre-LLM scope gate, hardened system prompt, post-output sanitizer
│   │   ├── agent_tools.py  # 4 core server-bound tools + HMAC option_id signing
│   │   ├── orchestrator.py # 5-turn manual tool loop + Tier-4 local fallback
│   │   ├── api.py, auth.py, errors.py, models.py, schemas.py, services.py
│   └── tests/
│       ├── test_engine.py     # Unit tests for engine.py (F01 + edge cases)
│       ├── test_scrubber.py   # Unit tests for scrubber.py (masking accuracy + latency)
│       ├── test_fixtures.py   # QA fixture tests (F01, F02, edge cases)
│       ├── test_settings.py   # Production secret fail-fast & LLM config default tests
│       ├── test_llm_router.py # Unit tests for 4-tier LLM router, adapters, circuit breaker
│       ├── test_guardrails.py # Unit tests for domain scope gate, sanitizer, intent parser
│       ├── api_day2_test.py   # Pytest integration tests (auth, 403, 409, idempotency, demo)
│       └── api_day3_test.py   # Pytest integration tests (agent loop, failover, PII, anti-abuse)
└── android/            # Android Native client (Kotlin + Jetpack Compose)
```
*(The `.local/` directory holds local spec drafts and is ignored by Git.)*

### Testing & Canonical F01 Verification Matrix
- Run current backend unit tests:
  ```bash
  python -m unittest discover -s backend -p "test_*.py" -v
  ```
- Once the Django/API layer is built, add a `pytest` integration suite (auth, `403` isolation, `409 STALE_VERSION`, idempotency, PII privacy, and automatic fallback).
- Canonical **F01** reference numbers (14-day horizon): actual balance `Rp500.000`, reserve `Rp100.000`, fixed rent `Rp350.000` (`H+1`), uncertain honor `Rp300.000` (`H+2`):
  - Buy `Rp200.000` on day `H` → end of `H+1` = `-Rp50.000` (`Rp150.000` shortfall below reserve).
  - Cap purchase at `Rp50.000` on day `H` → end of `H+1` = `Rp100.000` (safe, exact reserve).

### Git Workflow
- Work on feature branches (e.g., `postgresql-migration`), never directly on `main`.
- All merges to `main` go through pull requests after independent review and passing tests (merge owner: Nanda).
