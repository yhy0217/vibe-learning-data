# Plan a Faire setting rollout

1. **Confirm current state and promotion order.** Establish the exact setting,
   intended change, audience, promotion order, and present effective value using
   [exposure](exposure.md). Staging and prerelease **must** precede production
   and **must** match production upon rollout completion (never leave staging or
   prerelease off while production is enabled), and any new code constant
   (enum, proto value, or string variant) referenced by the rollout **must** be
   deployed in every service and client that reads the setting **before** that
   value is applied. Note override behavior and
   client refresh delays; if mobile clients consume or could consume the setting,
   also load [settings-mobile](settings-mobile.md).
2. **Trace blast radius across entry points.** Use [exposure](exposure.md)
   (code mapping Steps 1–5) and the affected repo's
   [platform skill](platform-skills.md) (`faire-settings-backend`,
   `faire-settings-frontend`, `faire-settings-android`, or
   `faire-settings-ios`) to map:
   - Entry points: HTTP/gRPC endpoints, async jobs, queue consumers, internal
     RPCs, and customer-facing routes (naming callers and roles).
   - Data and side effects: database reads/writes, external calls, downstream
     consumers, and any state that persists even after reverting the setting
     (for service-routing flags, cover both services).
   - Observable signals: key logs, counters, and user-facing guardrails tied to
     the services that actually emit them.
3. **Define stages, stop criteria, and rollback.** Record the initial value,
   audiences/environments, ordered ramp stages (explicitly including both
   staging and prerelease before production, and keeping them aligned with
   production through 100%), evidence required at each stage, an operator, and
   continue/hold/rollback thresholds grounded in observed baselines or agreed
   guardrails (do not invent arbitrary thresholds or percentages when baselines
   are unknown — mark them as TBD to measure first). Include the previous
   effective value, who can restore it, how quickly runtimes and clients observe
   reversal, and follow-up for irreversible side effects. Call out unknowns
   instead of treating missing telemetry as healthy.
4. **Build a Datadog notebook only when explicitly asked.** Use the impact
   report as the panel inventory (call rate, errors, p95 latency per entry
   point, plus downstream errors, key logs, fallback counters, and DB signals)
   with a short continue/hold/rollback rubric:
   - Resolve actual pod/service tags (for example `backend-web` vs
     `backend-worker` rather than assuming `service:backend`).
   - Verify metric names, tag keys/values, facets, and query matches against
     live data (or an active comparison environment when 0% in prod, annotating
     the limitation).
   - Use separate queries instead of comma lists that can evaluate as AND, and
     match error-rate numerators and denominators to the same entry point.
   - Annotate unverified or pre-ramp gaps beside panels rather than silently
     dropping them or substituting unrelated queries.

Do not apply a live setting change or create a Datadog notebook unless
explicitly requested.
