---
name: settings-environment-map
description: >
  Map Faire settings/FSL values to the environment and the users they actually
  reach. Use this skill whenever a setting, feature flag, or experiment is a
  suspected cause of any defect: a production bug, an RCA, or an E2E,
  smoke-test, sandbox, prerelease, or culprit-finder failure. Covers which FSL
  environment a runtime reads, and how to state a setting's real exposure
  (per-environment rollout, test segments, bucket overrides) before naming it
  as the root cause, even if the prompt only mentions Samurai mode, a generic
  "environment" value, or a flag name.
metadata:
  product_area: e2e_infrastructure
  id: 3ff0f05b-270f-4259-b434-26545f29879c
  version: 3
---

# Settings Environment Map

Use this reference when analyzing a setting or FSL value as a possible cause of
a defect. For E2E, smoke-test, sandbox, prerelease, staging2, tools2, or
culprit-finder failures, the setting environment is determined by the runtime
environment that serves the test, not by the display label or Samurai execution
mode alone. For any defect, including production bugs and RCAs, state who the
setting actually reaches before naming it as the cause (see "Exposure: who the
setting reaches").

To trace the setting from its FSL definition to the code that reads it, use
[setting-code-mapping](../setting-code-mapping/SKILL.md) (for a production
defect, skip only its E2E segment check; see checklist step 7).

## Environment resolution

- **Sandbox / main E2E:** use **STAGING** FSL values. If the setting has no
  seeded STAGING value, fall back to the setting default.
- **Prerelease / smoke tests:** use the explicit **PRERELEASE** FSL value when
  one exists. Otherwise use **PRODUCTION**, then the setting default if no
  production value is seeded.
- **staging2:** inherits **STAGING** FSL values.
- **tools2:** inherits **PRODUCTION** FSL values.

## Samurai mode caution

Do not treat `Samurai mode: production` as the settings environment. It is an
execution-mode label, not proof that the test read PRODUCTION FSL values. Map
the test to its actual runtime environment first, then apply the environment
resolution rules above.

## Commit-level environment scope

A settings or feature-flag commit is culprit evidence only when the segment
it changes actually governs the environment e2e/sandbox runs use:

- Main E2E and sandbox traffic read the **staging/prerelease** segment, not
  production. A production-only percentage ramp will not be observed by e2e
  and is not the boundary the test hit.
- Read the setting's own history in the suspect range. If an earlier commit
  already set the same effective value for staging, prerelease, or the
  sandbox default, treat that earlier commit as the candidate instead.
- Reverting a production-only change will not alter e2e/sandbox behavior.
  Do not recommend that revert for an e2e failure.

## Exposure: who the setting reaches

A setting that is on only for an override is not a customer-facing cause.
Before naming a setting, flag, or experiment as the root cause, establish who
reads the defective value in each environment:

1. **FSL file, cited at a commit.** Read the setting's
   `*SettingsConfigurationModule.kt` under `src/settingsValues` in
   `Faire/backend`, or its `*.fsl.ts` in `Faire/frontend`. Record the block
   seeded for STAGING, PRERELEASE, and PRODUCTION. For an unseeded
   environment, state the framework fallback: PRERELEASE uses the PRODUCTION
   block, then the default; STAGING and PRODUCTION use the default. Do not apply
   the test-runtime mapping in "Environment resolution" here.
2. **Test segments match no one.** A backend `testSegment(...)` is inactive
   (`SettingDsl.kt` sets `active = false`), as is a frontend segment with
   `active: false`. Only identifiers given a bucket override land in it.
3. **Production overrides (Snowflake).**
   `analytics.production.setting_overrides` mirrors production bucket
   overrides only. Count the overrides per bucket, then check the reporter's
   token of the setting's identifier type (`identifierType` in its `*Settings.kt`
   definition: user, retailer, brand, session, …). When the type is unclear,
   check every token the reporter has. No row for the matching type means no
   override.

   ```sql
   SELECT override_bucket_name, COUNT(*) AS overrides
   FROM analytics.production.setting_overrides
   WHERE setting_name = '<NAME>'
   GROUP BY 1;

   SELECT override_bucket_name
   FROM analytics.production.setting_overrides
   WHERE setting_name = '<NAME>' AND identifier = '<TOKEN>';
   ```

4. **Assignments are history, not exposure.**
   `analytics.kinesis.setting_assignments` records who was bucketed, not who
   reads the value now: rows stay after a ramp-down or audience change, and
   identifiers on the default path have none. Logging can also be skipped,
   queued, or dropped, so the table is neither a ceiling nor a floor on who was
   bucketed. Size exposure from steps 1–3. Cite an assignment row only as
   evidence that a specific identifier was bucketed at some point. For
   assignment gaps, use
   [experiment-assignment-triage](../experiment-assignment-triage/SKILL.md).

> **Limitation:** Snowflake shows production overrides and assignments only.
> Record staging and prerelease overrides, and the rollout history, as not
> established; do not infer them.

Size the impact by whoever reads the defective value under step 1's production
block. If that block serves it through a percentage, an active segment, or the
default, that audience is exposed. Size it by step 3's override counts only
when the value is reachable solely through test segments.

State the exposure in the conclusion. For the override-only case, for example:
"Off by default in production; on only for the `<N>` retailers overridden into
the `treatment` test segment there. Staging and prerelease overrides are not
established."

Example (fictional): `ENABLE_EXAMPLE_REDESIGN_YYMMDD` in
`ExampleSettingsConfigurationModule.kt` configures:

```kotlin
staging { singleValue { false } }
production {
    segments {
        testSegment("treatment") { directValue { true } }
        default { directValue { false } }
    }
}
```

There is no prerelease block, so prerelease uses the production block. In
production the redesign reaches only identifiers overridden into `treatment`
(step 3 counts them), so a production defect seen only through those overrides
is not customer facing. Staging and prerelease overrides are not established.

## Investigation checklist

Steps 1–5 apply to test failures. For a production defect or RCA, go to step 6:
the production segments are what served users.

1. Identify the suite or runtime environment: sandbox/main E2E, prerelease/smoke,
   staging2, or tools2.
2. Resolve the FSL environment with the table above.
3. Compare the value that environment would read against the observed behavior.
4. Confirm the candidate commit actually changed that same environment
   segment — not a production-only ramp — using "Commit-level environment
   scope" above.
5. If a value is unseeded, include the default-value fallback in the conclusion.
6. State the setting's exposure using "Exposure: who the setting reaches".
7. If the setting is still a candidate cause, trace it to the code that reads
   it and confirm whether its behavior explains the defect. For a test failure,
   use [setting-code-mapping](../setting-code-mapping/SKILL.md). For a
   production defect or RCA, run all of its steps 1–5 on the production value,
   skipping only step 1's check of the segment E2E or sandbox reads.
