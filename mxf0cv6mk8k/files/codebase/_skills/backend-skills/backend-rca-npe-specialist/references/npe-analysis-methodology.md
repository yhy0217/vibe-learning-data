# NPE analysis methodology (detailed)

Companion reference for [SKILL.md](../SKILL.md). Use this when executing each phase step-by-step.

## Phase 1: Self-selection — is this ticket NPE-related?

### Phase 1 — What to decide

Decide whether this ticket should be analyzed by the NPE specialist.

### Phase 1 — Steps

1. Fetch the ticket with `jira:fetch_jira_issue` (include comments).
2. Check for NPE indicators (case-insensitive), **any** of:
   - Summary contains "NullPointerException" or "NPE"
   - Description contains "NullPointerException", "NPE", or "java.lang.NullPointerException"
   - Stack trace shows `java.lang.NullPointerException`
   - Labels contain "npe" or "nullpointerexception"
   - Comments mention NPE or NullPointerException

### Phase 1 — Output

`is_relevant`: true if any indicator is found; false otherwise.

If not relevant, stop the NPE workflow and return a skip response (`skipped: true`, other fields null or empty per the agent schema).

---

## Phase 2: Extract NPE context from Jira

### Phase 2 — What to extract

Extract stack trace, throwing frame, and metadata for correlation.

### Phase 2 — Steps

1. Fetch `ticket_key` with comments via `jira:fetch_jira_issue`.
2. Use `slack:fetch_slack_thread` if linked threads add stack traces or context.

### Phase 2 — Stack trace handling

- Capture the full stack trace text when present.
- Identify the **throwing frame**: first relevant application frame where the NPE was thrown.
- If multiple stack traces exist, prefer the one tied to the incident described (latest incident context).
- Format `throwing_frame` as a string with the critical information (file:line, class, method).

### Phase 2 — Metadata fields

- `exception_hash` (if available)
- `service` (if available)
- `environment` (e.g. prod, staging)

### Phase 2 — Stop conditions

If there is no stack trace and no error excerpt, populate `missing_info` with what is needed to proceed.

---

## Phase 3: Analyze NPE in code

### Phase 3 — What to identify

Identify the exact failing expression, classify the null pattern, and trace null origin.

### Phase 3 — Inputs from Jira extraction

Use throwing frame and `stack_trace_raw` from Phase 2.

### Phase 3 — Evidence rules

- Do not claim what was null unless you can quote the exact failing expression from a code excerpt.
- If code cannot be retrieved, return `missing_info` and `confidence_hint`: "low".

### Phase 3 — Code analysis steps

1. Use `github-remote:search_github_code` to locate the failing file/line or class/method.
2. Identify the exact **failing expression** (the line that threw the NPE).
3. Fallback: if file/line is missing, search by `ClassName methodName` and distinctive stack substrings.

### Phase 3 — Common Kotlin NPE patterns

- `!!` (not-null assertion)
- `lateinit` (uninitialized)
- Java interop (platform types / nullability mismatch)
- `map[key]` then `.foo` (collection lookup then dereference)
- `as` (unsafe cast)
- DI/framework field (injection not set)

### Phase 3 — Classify null_type

One of: `not_null_assertion`, `lateinit_uninitialized`, `java_platform_type`, `nullable_receiver_or_property`, `collection_lookup_then_deref`, `unsafe_cast`, `di_framework_injection`, `parameter_contract_violation`, `unknown`.

### Phase 3 — Trace null_origin

- `source_kind`: `parameter`, `property`, `method_return`, `external_call`, `db_fetch`, `cache`, `message_payload`, `framework_injection`, or `unknown`
- `source_detail`: where the null likely came from
- `conditions`: 1–3 concrete trigger conditions

### Phase 3 — Stop conditions

If the failing expression cannot be identified, populate `missing_info`.

---

## Phase 4: Correlate NPE with Datadog logs

### Phase 4 — What to measure

Find first occurrence and quantify deduped customer impact from production logs.

### Phase 4 — Inputs from prior phases

Use exception hash, service, environment, throwing frame, and failing expression from prior phases.

### Phase 4 — Query strategy (try in order)

1. If `exception_hash` exists, query by hash.
2. Else query by stack signature (NPE + file:line OR class/method OR distinctive substring).
3. Else query by failing expression context / logger fields near class/method.

### Phase 4 — Filters

- Constrain environment to prod (or the ticket environment).
- If service is unknown, search broadly and report ambiguity.

### Phase 4 — Temporal analysis

- Start with the last 7 days, then expand to find the earliest matching signature.
- Record `first_occurrence`.

### Phase 4 — Impact

- `error_count`: raw total occurrences in the analyzed window.
- `deduped_retailers_count`: dedupe by (retailer, day) or (retailer, trace_id) when possible.
- `deduped_brands_count`: dedupe by (brand, day) or (brand, trace_id) when possible.
- If tokens are missing, use 0/null and add to `missing_info`.

### Phase 4 — Stop conditions

If the signature cannot be isolated, populate `missing_info` with what extra identifiers would help.

---

## Phase 5: Synthesize RCA report

### Phase 5 — What to deliver

Produce a concrete, evidence-backed RCA with fix, tests, and monitoring.

### Phase 5 — Inputs to synthesize

Combine outputs from Phases 2–4 (throwing frame, stack trace, failing expression, null classification, origin, first occurrence, counts).

### Phase 5 — Requirements

- Be specific, evidence-backed, and implementable.
- If prior phases left `missing_info`, lower confidence and merge those gaps.
- Use the canonical root cause sentence format (below).

### Phase 5 — Root cause sentence format

`NPE occurred because [EXPRESSION] was null when executing [CLASS.METHOD] under [TRIGGER CONDITIONS].`

### Phase 5 — Report content

- Executive summary (2–4 sentences)
- Root cause (canonical sentence + explanation)
- Trigger conditions (bullets)
- Supporting evidence (stack + code + logs summary)
- Proposed fix (BEFORE/AFTER style snippet)
- Tests (specific test names and scenarios)
- Rollout / mitigation (flags, guards, rollback)
- Monitoring (queries or monitor improvements)
- Risks (bullets)
- Ownership (suggested pod)

### Phase 5 — Confidence

- **high:** failing expression + code excerpt + log signature aligns with trigger
- **medium:** failing expression + code excerpt; logs partially align
- **low:** missing failing expression OR logs/stack cannot be aligned reliably

### Phase 5 — Self-selection

When this phase runs, set `skipped` to false (the specialist contributed findings).
