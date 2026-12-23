# Setting Rollout Analysis

This skill produces a structured impact report for a Faire backend setting before it is rolled out (or further rolled out). The output is a markdown report with four sections — endpoints, database tables, external API calls, and log lines — each formatted as tables and grounded in `file:line` citations. When the gated path fires a vendor call, section 3 also tracks down every `ConfigKey` (secret or plain) the vendor client reads and reports its real active value — or reports plainly that it couldn't be confirmed.

The goal is to surface the blast radius so the person rolling out the flag can build a monitoring dashboard, brief stakeholders, and decide rollout cadence with eyes open.

## When to use

Trigger when the user provides a setting name and wants to understand its impact, regardless of how they phrase it. Examples:

- "I'd like to roll out `BUY_AND_CREATE_RETURN_SHIPMENTS_API_MODE_260506` — what does it touch?"
- "Check what `ENABLE_NEW_CHECKOUT_260130` impacts before I flip it"
- "Pre-rollout analysis for `MAX_CART_ITEMS_LIMIT`"
- "Is it safe to enable `DARK_READ_ORDERS_VIA_SHIPPING_260301`?"
- "What endpoints / tables / vendor calls are affected by `<setting>`?"

Do **not** trigger for questions about setting _creation_ (use [faire-settings-backend](../SKILL.md)), settings _incident analysis_ (use [prod-issue-settings-analysis.md](prod-issue-settings-analysis.md)), or generic "feature flag" questions with no specific setting named.

## Input

The user provides:

- **Required**: the setting name exactly as defined in code (e.g. `BUY_AND_CREATE_RETURN_SHIPMENTS_API_MODE_260506`). Do not guess — if they give a partial name, grep first and confirm before proceeding.

If the user wants only a subset of the four sections, honor that — but default to all four when they say "everything" / "all the rollout info" / "full analysis".

## Workflow

### Step 1 — Locate the setting and classify it

Run a repo-wide grep for the setting name across `.kt` files. Three buckets should appear:

1. **Definition** — a `*Setting.kt` file declaring it via `featureToggle { ... }`, `experiment { ... }`, `configuration { ... }`, etc. Read this site to learn:
   - The setting _type_ (FeatureToggle, Experiment, Configuration, Service).
   - The setting _value type_ — `Boolean`, a numeric value, a string, or a **custom proto/config object**.
2. **FSL configuration** — a `*SettingConfigurationModule.kt` file declaring current staging/production rollout state.
3. **Usage sites** — every other file references the setting at a _gate_ (an `if`, `when`, or `settings.get(...)` branch).

**Routing classification** (critical). Settings fall into three categories — pick one and state it in the report header:

1. **Single-service flag**: gated code runs in one service. Flipping the setting changes behavior within that service only. This is the common case for most feature toggles, experiments, and configuration settings.

2. **Cross-service routing flag**: the setting value selects which service handles the request (e.g. monolith vs. extracted service). Tell-tale signs: the value type is a proto/config object with a mode enum (`Mode.BACKEND_MONOLITH / Mode.RPC / Mode.DARK_READ`), or the usage site has a `when` over service modes that names another service, or flipping it causes RPC calls to fire from one service to another that weren't firing before. Apply the cross-service template — table out DB writes on _both_ sides, include gRPC transport counters in section 4.

3. **Hash-paired across services**: each service has its own setting, gated independently in that service's code, but the settings share a hash override (search the definition file for `SettingHashOverride.SameAsAnotherExperiment("<shared_hash>")` or similar). A brand/retailer assigned to treatment by the shared hash gets treatment in _both_ services, but each side rolls out independently. Treat the analysis as a single-service flag for _this_ setting, but in the report header explicitly name the sibling setting, where it lives, and warn that uncoordinated rollout can cause the same brand to see treatment on one side but control on the other.

To disambiguate: does flipping this setting cause code in a _different_ service to run that wasn't running before? If yes, it's (2). Otherwise, search the definition file for a sibling-hash reference (`SettingHashOverride.SameAsAnotherExperiment` or similar) — if one exists and each side is independently gated, it's (3); if not, it's (1).

**For cross-service routing flags, default to shared-DB framing.** If the affected tables' `Db*` entities live in a shared `*-migrating-persistence` module linked into both services, the two services share one physical DB during Phase 1 extraction — frame the analysis as "the **writer JVM** changes," not "writes move between DBs."

### Step 2 — Identify the alternate code path

For every usage site, identify both branches:

- The **current** behavior (what runs today at the current rollout %).
- The **target** behavior (what runs when the setting moves toward 100%).

For non-routing settings (a simple feature toggle), the target path is the new code inside the `if` block. For routing settings, the target path may live in a different module _or a different service entirely_ — keep searching across services, not just the calling site.

If usage sites span a shared module (e.g. `shipping-migrating` is consumed by both the monolith and the shipping service), call this out — the same code can execute in two services depending on which gradle/bazel target was linked.

### Step 3 — Research the four sections

Each section is independent. **If you have an agent-spawning tool available** (`Agent` / `Task` in Claude Code), spawn one sub-agent per section in a single message so they run concurrently — use `Explore` for read-only investigations. Give each sub-agent the setting name, definition file path, the usage sites from Step 1, the routing classification from Step 2, and the section-specific prompt below. Ask for under ~500 words with `file:line` citations.

**If you do not have an agent-spawning tool**, execute the four sections sequentially using `Bash` / `grep` / `Read`. Same prompts, same output expectations. Don't pretend to spawn agents you can't actually spawn.

### Stopping rule for deep call trees

For settings gated at the level of a low-level fetcher, query class, or persistence helper, the upstream call tree can be huge — dozens of services reading the gated method across the monolith. Enumerating every transitive caller is neither tractable nor useful.

Apply this rule: if a single gated method has **more than ~10 direct callers**, list:

1. Entry points on critical user journeys (checkout, label purchase, PDP, brand view, order submission, payment) — be exhaustive on these.
2. Async jobs that emit emails, notifications, or money movements.
3. Endpoints with high traffic or admin endpoints handling financial / shipping data.

Bucket the long tail in the report's **Caveats** section with a note like "additional admin/internal callers exist for `X.method(...)` — not exhaustively enumerated." Better an honest partial list than a false-exhaustive one.

### Step 4 — Assemble the report

Format the output as a single markdown report using the template in the **Report Format** section. Every claim must be backed by a `file:line` citation. Use tables — the user has explicitly asked for table formatting; do not switch to bullet lists.

End the report with a **caveats** note describing any limitations of the analysis (shared modules emitting from multiple services, missing `platform-configs` verification for secrets when no multi-repo checkout was available, etc.).

## Section research prompts

These are the per-section instructions for the parallel research agents. Each is a template — fill in `{SETTING_NAME}`, `{DEFINITION_PATH}`, `{USAGE_SITES}`, and `{ROUTING_KIND}` before sending.

### Endpoints section

> Trace upstream callers of every usage site of `{SETTING_NAME}` until you reach an externally-triggered entry point: an HTTP `Api` class, a Misk `Action` / `WebAction`, a gRPC service method, a job/queue handler, a CRON, or an admin endpoint. For each, report class + `file:line`, the route or trigger (URL path, RPC method name, queue/topic, schedule), and a 1-line description of the user-facing flow. Group by category (HTTP / RPC / Job / Other).

### Database tables section

> List every database table read or written along the gated code path of `{SETTING_NAME}`. Cover **both branches** (current and target). Identify entities via their `Db*` class name (e.g. `DbShipment` → `shipments`). For routing settings, first check DB topology: if the affected `Db*` entities live in a shared `*-migrating-persistence` module, both services share one physical DB — group writes by **writer JVM** (today vs. after rollout), not by DB ownership, and skip cross-DB consistency framing. Split rows by "service A DB / service B DB" when there is positive evidence the DBs are physically separate.

### External API calls section

> First, determine which sub-case applies:
>
> **(a) New or changed vendor call.** The gated path _adds_, _removes_, or _swaps_ a third-party API call (EasyPost, Stripe, Avalara, SendGrid, etc. — non-Faire). Use the **Direct call table** + **Vendor client configuration table** in the report template.
>
> **(b) Data shape change feeding existing vendor calls.** No new vendor call fires, but the gated code resolves different _input data_ (addresses, prices, tax IDs, etc.) that is then passed to vendor calls downstream. Use the **Downstream consumers table** in the report template — same vendor call, but the data flowing in has changed.
>
> **(c) No vendor impact at all.** The gated path is purely internal. Replace section 3 with a single sentence: "No external API calls are affected by this setting." Do not pad with empty tables.
>
> For case (a), report each call: vendor, HTTP method + path or SDK method, mutation vs read, timeout, retry/idempotency behavior, `file:line`. Then track down **every** `ConfigKey` the vendor client reads — trace the Guice/Misk module binding to find every key it resolves via `configVars.getString(...)` / `getSecret(...)`. Don't stop at the first key found; a client is frequently backed by a base-URL key _and_ one or more credential keys.
>
> For each key, get its **actual active value** for the target service/environment — not just what it looks like in code:
>
> 1. **Secret keys** (`*SecretConfigKey.kt` — no code default, only `getTestValue()` for tests/dev): if `platform-configs` is checked out, grep `infra/terraform/<pillar>/<service>/configs/<env>/secret-config-vars.yaml` (and the per-region variant `.../<env>/<region>/secret-config-vars.yaml`). Found → cite the file. Not found, or no checkout available → report it plainly as **unconfirmed**, and note the `SecretConfigVarsGetSecretMetric{SECRET_CONFIG_KEY=…, service=…, WAS_FOUND=true}` Datadog check as the fallback signal.
> 2. **Plain keys** (`*ConfigKey.kt` — has `getDefaultValue()`): if `platform-configs` is checked out, grep the raw key name (e.g. `UPS_API_URL`) anywhere under `infra/terraform/<pillar>/<service>/` for the target environment. Found an override → cite it as the active value. Not found → the code default is the active value; report that value verbatim. Do not judge whether the default "looks safe" — just report what it is and whether an override exists, and let the implementor decide.
> 3. If no `platform-configs` checkout is available at all, don't infer anything from indirect signals for plain keys — report every plain key as **unconfirmed** too, exactly as loudly as an unconfirmed secret.
>
> For case (b), report each downstream vendor consumer: vendor, the call site that consumes the gated data, the field(s) flowing in, and what could go wrong if the gated data resolves to different values (e.g. EasyPost rejects malformed address, Stripe charges wrong amount, Avalara returns wrong tax rate). No config-key audit is needed for case (b) since the vendor wiring is unchanged.

### Log lines section

> List `logger.info`, `logger.warn`, and `logger.error` lines that an operator should monitor in Datadog during the rollout. Prioritize warn/error; include info lines only when they mark important state transitions or traffic-split sanity checks. For each: severity, message template (with `{}` placeholders), `file:line`, and one sentence on what it signals.
>
> For routing settings, also include the relevant gRPC transport counters (`GrpcCallSuccessCounter` and `GrpcCallFallbackCounter` filtered on the specific `RPC_METHOD`). If a log line lives in a shared module that is linked into multiple services, note that the line will fire from _both_ services and must be filtered by `service:` in Datadog to attribute traffic correctly.

## Report Format

Always use this exact structure. Tables are non-negotiable — the user prefers them strongly over bulleted lists.

```markdown
# Rollout Impact: `{SETTING_NAME}`

**Setting definition:** `{path/to/SettingFile.kt:line}`
**Setting type:** {FeatureToggle | Experiment | Configuration | Service} ({value type})
**Routing kind:** {Single-service flag | **Cross-service routing flag**: <serviceA> ↔ <serviceB> | **Hash-paired with `<SIBLING_SETTING>` in `<service>`** — coordinate rollout}
**Current FSL state:** {one-line summary, e.g. "staging = 100% treatment; production = 50% treatment / 100% traffic. See `{path/to/ConfigurationModule.kt:line}`"}
**What changes when rolled out:** {one-sentence summary of the target behavior}

> ⚠️ Include this callout block **only** when the setting routes between services. State which services run code today vs. after rollout, and which DB writes shift.

---

## 1. Impacted endpoints

### HTTP endpoints

| Method + Path | Class : line | Flow |
| ------------- | ------------ | ---- |
| ...           | ...          | ...  |

### Async jobs / consumers

| Trigger | Handler : line | Flow |
| ------- | -------------- | ---- |
| ...     | ...            | ...  |

### Internal RPC / other entry points

| Entry point | Class : line | Flow |
| ----------- | ------------ | ---- |
| ...         | ...          | ...  |

(Omit any subsection that has no entries — do not pad with N/A rows.)

---

## 2. Database tables hit when rolled out

### {Service A} DB writes

| Table | R/W | Purpose | Citation |
| ----- | --- | ------- | -------- |

### {Service B} DB writes (only for routing flags)

| Table | R/W | Purpose | Citation |
| ----- | --- | ------- | -------- |

**Net effect:** {one paragraph on how writes shift; flag any cross-DB consistency considerations}

---

## 3. External API calls

Pick ONE of the three sub-formats below based on the sub-case identified by the research:

**Sub-case (a) — New / changed vendor call:**

### Direct call table

| Vendor | Call | Type (read/mutation) | Timeout | Citation |
| ------ | ---- | -------------------- | ------- | -------- |

### Vendor client configuration

One row per key **per environment** — never collapse `staging` and `production` into a single row, since a key can have different overrides (or no override) in each.

| Config key | Environment | Secret? | Confirmed active value? | Active value / evidence | Citation                                             |
| ---------- | ----------- | ------- | ----------------------- | ----------------------- | ---------------------------------------------------- |
| ...        | staging     | Yes/No  | Yes / No (unconfirmed)  | ...                     | `platform-configs:file:line` or `*ConfigKey.kt:line` |
| ...        | production  | Yes/No  | Yes / No (unconfirmed)  | ...                     | `platform-configs:file:line` or `*ConfigKey.kt:line` |

Every row must be **Yes** (the real active value was found) or **No (unconfirmed)** — there is no third "probably fine" state. A "No (unconfirmed)" row is a plain fact, not a caveat to soften: don't round it up to "probably fine" or down to "definitely broken," that judgment belongs to the implementor.

(Omit this table entirely only for sub-case (c).)

**Verification steps** (run these in a multi-repo session with `platform-configs` checked out alongside `backend`):

> 1. Identify the target service's Terraform directory: `infra/terraform/<pillar>/<service>/` in `platform-configs`. If unsure of the pillar name, search `infra/terraform/*/<service>/`.
> 2. For each **secret** key, grep `configs/<env>/secret-config-vars.yaml` (and any `configs/<env>/<region>/secret-config-vars.yaml` region override) under that service directory, for every environment relevant to rollout (at minimum `staging` and `production`).
> 3. For each **plain** key, grep the raw key name across the whole service directory for the target environment.
> 4. Record **Yes**/**No (unconfirmed)** per key per environment. If no `platform-configs` checkout was available this session, every key is **No (unconfirmed)** — say so plainly rather than inferring from indirect signals.
> 5. For secrets, also check `SecretConfigVarsGetSecretMetric{SECRET_CONFIG_KEY=…, service=…, WAS_FOUND=true}` in Datadog as a runtime cross-check — the file being present doesn't guarantee the running service picked it up (e.g. stale deploy). There is no equivalent metric for plain keys, so the `platform-configs` grep is the only direct signal available for those.

**Sub-case (b) — Data shape change feeding existing vendor calls:**

### Downstream consumers of the gated data

| Vendor | Consumer call site | Gated field(s) flowing in | What could go wrong |
| ------ | ------------------ | ------------------------- | ------------------- |

(No config-key audit needed — vendor wiring is unchanged.)

**Sub-case (c) — No vendor impact:** replace this section with a single sentence: _"No external API calls are affected by this setting."_

---

## 4. Key log lines to monitor

### {Service A} side

| Severity | Message | File : line | Why watch |
| -------- | ------- | ----------- | --------- |

### {Service B} side (only when relevant)

| Severity | Message | File : line | Why watch |
| -------- | ------- | ----------- | --------- |

### gRPC transport (only for routing flags)

- `GrpcCallSuccessCounter{RPC_METHOD=...}` — expected to climb with rollout %
- `GrpcCallFallbackCounter{RPC_METHOD=..., EXCEPTION_SOURCE=RPC_EXCEPTION}` — any sustained rise → stop rollout

---

## Caveats

- {Any shared-module log lines that will appear from multiple services}
- {List every config key marked "No (unconfirmed)" in the "Vendor client configuration" table — secret or plain, no distinction — so the implementor double-checks each one manually before ramping}
- {Any setting-specific limitations of the analysis}
```

## Common pitfalls

**Don't assume the setting is a feature toggle.** Read the definition site first. ConfigurationSettings have numeric or string values where "rollout" means changing the value, not flipping on/off. ExperimentSettings have control/treatment variants that may not map cleanly to old/new code paths. Adjust the report wording accordingly — for a ConfigurationSetting do not write "when enabled" anywhere.

**Don't assume the setting only gates one branch.** Some settings are checked at multiple call sites that follow different code paths. List each distinct path.

**Don't conflate code modules with services.** A `shipping-migrating-*` module is consumed by both the monolith and the shipping service. The same logger line emits from both targets. The presence of code in a module does not tell you which service runs it — the gradle/bazel target that links the module does.

**Don't infer a config key's safety from what it looks like.** There are exactly two states for any key the vendor client reads: confirmed (you found its real active value in `platform-configs`) or unconfirmed (you didn't, so say so loudly). Don't apply heuristics to a code default, and don't let "the default doesn't look risky" stand in for actually checking `platform-configs`.

**Don't skip the post-RPC consume step.** For cross-service routing flags, the calling service often still runs orchestration code _after_ the RPC returns (e.g. linking shipment associations, advancing order state). Database tables touched in that consume step belong in the report under the calling service, even after the flag is fully enabled.

**Don't pad tables.** If a section has no entries (e.g. no async jobs), omit the subsection entirely rather than printing "No entries" or N/A rows.
