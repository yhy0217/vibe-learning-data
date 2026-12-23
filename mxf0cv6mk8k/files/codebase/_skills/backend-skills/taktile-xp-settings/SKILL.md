---
name: taktile-xp-settings
description: Creates the standard setting set for a new limit-increase-shaped Taktile XP (flow slug, XP experiment, SEND_CONTROL shadow toggle, USE live gate) from the "Who's included" and "Rollout & monitoring" sections of an approved Taktile XP doc, in TaktileLimitIncreaseSetting and its settingsValues module, with production off and staging on. Run only when a human names it, or when taktile-xp-build invokes it for the settings layer of a stack.
disable-model-invocation: true
metadata:
  id: fa9e2eff-81b1-486d-9d86-7d335923af1a
  version: 8
  product_area: NET_TERMS
---

# Taktile XP settings layer

Every limit-increase XP is steered by four settings: which Taktile flow to call, who is enrolled
and in which arm, whether Control retailers are also sent in shadow, and whether Treatment decisions
are actioned. This skill adds those four for one new XP, plus the optional per-XP kill switch.

Background lives in the feature guide:
`backend/backend-net-terms/.agents/skills/taktile-xps/references/settings-and-rollout.md`. This skill
owns the names and merge-time values for a new XP; the guide describes the settings that exist.
[faire-settings-backend](../faire-settings-backend/SKILL.md) (with
[fsl.md](../faire-settings-backend/references/fsl.md) and
[experiments.md](../faire-settings-backend/references/experiments.md)) is the backend framework reference.

## Constraints

Run it only when a human names it, or when `taktile-xp-build` hands it the settings layer.

MUST NOT run until the build gate in `.agents/skills/taktile-xp/references/xp-doc-contract.md`
passes for the "Rollout & monitoring" part.

MUST NOT invent a non-standard gate. The closed setting set below is the whole menu. A per-XP apply
kill switch is the only optional extra, and only when the approved Rollout & monitoring **Proposed
approach** includes it (see Step 1). Any other setting the doc asks for → **STOP**.

MUST NOT ship anything on in production. Production launches at 0% traffic, SEND_CONTROL off and the
USE gate off. Turning things on is `taktile-xp-go-live`'s job, one flip per PR, after the code is
deployed.

MUST NOT write setting `docs` text other than what the doc says or the standard sentences in Step 2. Take what the
Rollout & monitoring **Proposed approach** (or the Engineering notes) says each setting does and fix
grammar only; where it says nothing, use the standard sentence from Step 2. The
one fixed addition is the arm legend on the XP setting (`false = CONTROL, true = TREATMENT.`), which
every existing XP setting carries.

MUST NOT edit `getLimitIncreaseFlowSlugs`, `LimitIncreaseWorkflowType`, any handler, or any shared
LI setting (`ENABLE_TAKTILE_LIMIT_INCREASE_PHASE3_062226` included). Those belong to other layers.

MUST NOT ask Ops for Kotlin names, types or file paths. Derive them as below, and describe them to Ops only by what they do.

MUST NOT add code comments or `@Suppress`. MUST NOT write to Notion, except the one Change log row
for its own PR when run standalone (Step 5). Return the settings table to the caller.

## Step 1: Read the doc and check the gate

Tell Ops: "I'm reading the XP doc to get the names and values for the settings."

Read the doc by the shared contract, ignoring placeholders. From the properties take `XP Name`,
`Status`, `Taktile flow slug(s)` and `Target live date`. From the body read:

- **Who's included**, its 🙋 callout: the Treatment / Control split, and whether Control retailers
  are sent to Taktile too (in shadow)
- **Rollout & monitoring**: its **Reuse** cell in Summary's **Approach at a glance** table, and its
  **Proposed approach**: the settings, their launch values, and whether it includes a per-XP kill
  switch (row 5 below). Without one, the XP uses the shared kill switch
- the **Engineering notes** toggle, for any setting names or wording already written there

STOP, explain in one sentence, and change nothing if any of these hold:

- The shared build gate fails (skip when `taktile-xp-build` already ran it).
- `Taktile flow slug(s)` holds more than one slug. One XP has one slug in v1; split populations
  (as B&M Pop 1 / Pop 2 did) are Eng work.
- The approach asks for production traffic above 0%, SEND_CONTROL on in production, or the USE gate
  on in production at launch. Say these are go-live steps and point at `taktile-xp-go-live`.
- The approach asks for a setting outside the closed set in Step 3. Only row 5 can be added, and
  only when the approved approach includes it; anything else is Eng work.

## Step 2: Derive names and values

Standalone only, tell Ops: "These are the settings I'll create and what each one does. Please confirm."
Under `taktile-xp-build`, say nothing here (see the end of this step).

| Input           | Rule                                                                                                                                                                                                                  | Example (`sales-book-pli`, built 2026-10-16) |
| --------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------- |
| `<XP>`          | From `XP Name` via `<xp-short-name>`, by the shared contract's "Names derived from the doc". Must not already appear in `TaktileLimitIncreaseSetting.kt`.                                                             | `SALES_BOOK_PLI`                             |
| `<yymmdd>`      | The date the settings layer is created, as `yymmdd` (the guide's naming convention). Never `mmddyy` (`_062226` is the outlier). When called by `taktile-xp-build`, use the suffix the caller passes.                  | `261016`                                     |
| slug            | `Taktile flow slug(s)` property, verbatim. If it is empty, the derived slug (contract **Names**): say so in the hand-back so build records it, and tell Ops to create the Taktile flow under it before staging tests. | `sales-book-pli-xp`                          |
| `notifyAfter`   | Six months after `Target live date`, or after today when the date is empty. `YYYY-MM-DD`.                                                                                                                             | `2027-04-16`                                 |
| treatment ratio | Who's included 🙋 "Treatment / Control split". 50/50 needs no line. Anything else → `treatmentRatio = percent(<treatment %>)`.                                                                                        | 50/50                                        |
| `docs` text     | What the Rollout & monitoring approach says the setting does. If it says nothing, use the standard sentence below without asking.                                                                                     | —                                            |

Standard `docs` sentences, with `<XP Name>` as written in the doc:

1. Slug: "Taktile flow slug for the <XP Name> XP."
2. XP: "Enrols retailers in the <XP Name> XP."
3. SEND_CONTROL: "When on, Control retailers in the <XP Name> XP are also sent to Taktile, in shadow
   mode only."
4. USE: "When on, Treatment decisions from the <XP Name> XP are applied; when off, they are only
   recorded."
5. Kill switch: "When off, no <XP Name> decision is applied, including ones already made."

When `taktile-xp-build` runs this skill, don't show Ops anything and don't wait. These are new
settings derived from the approved doc, and they change nothing that's already live. Return the
caller table below for its PR description and **Engineering notes**. Standalone, show Ops the
Ops table and wait for an explicit OK.

- **Caller table** (build, PR description, Engineering notes): setting name, what flipping it does,
  staging value, production value.
- **Ops table** (standalone only): what flipping it does, staging value, production value. No setting
  names.

## Step 3: Closed change list

Edit exactly two files. Change nothing else.

- **Definitions:**
  `backend/backend-net-terms/backend-net-terms-settings/src/main/kotlin/com/faire/net_terms/TaktileLimitIncreaseSetting.kt`
- **Values:**
  `backend/backend-net-terms/backend-net-terms-settings/src/settingsValues/kotlin/com/faire/net_terms/TaktileLimitIncreaseSettingConfigurationModule.kt`

Nothing else references a setting until a later layer reads it, so there are no generated files and
no `BUILD.bazel` changes.

Place each definition directly after the last existing setting of the same kind (slug after the
last `*_WORKFLOW`, XP after the last `*_XP_*`, and so on), and each value block in the same relative
spot. Add no comments. Wrap lines over 120 characters the way the existing `*_POP_2_*` settings do.

| #   | Setting                                         | Kind / identifier                           | Staging                                                     | Production                        |
| --- | ----------------------------------------------- | ------------------------------------------- | ----------------------------------------------------------- | --------------------------------- |
| 1   | `TAKTILE_<XP>_WORKFLOW`                         | `configuration`, `NoIdentifier`, `String`   | `singleValue { "<slug>" }`                                  | `singleValue { "<slug>" }`        |
| 2   | `TAKTILE_<XP>_XP_<yymmdd>`                      | `experiment`, `RetailerToken`, `Boolean`    | `abTest` 100% traffic, 100% treatment, `ending` = concluded | `abTest` `traffic = ZERO_PERCENT` |
| 3   | `TAKTILE_<XP>_SEND_CONTROL_TO_TAKTILE_<yymmdd>` | `featureToggle`, `NoIdentifier`, `Boolean`  | `singleValue { true }`                                      | `singleValue { false }`           |
| 4   | `USE_TAKTILE_<XP>_DECISION_<yymmdd>`            | `featureToggle`, `RetailerToken`, `Boolean` | `segments` with two `testSegment`s, `default` true          | `singleValue { false }`           |
| 5   | _optional_ `ENABLE_TAKTILE_<XP>_APPLY_<yymmdd>` | `featureToggle`, `RetailerToken`, `Boolean` | same shape as row 4                                         | `singleValue { false }`           |

Rows 4 and 5 use segments in staging, never `singleValue`, so Ops can override one retailer to
`override-enabled` or `override-disabled` in Admin. The exact block is in
[references/value-shapes.md](references/value-shapes.md).

Row 5 exists only when the approved Rollout & monitoring **Proposed approach** includes a per-XP
kill switch. Otherwise the XP
uses the shared `ENABLE_TAKTILE_LIMIT_INCREASE_PHASE3_062226`, and this skill creates nothing for it.
When you add row 5, tell the caller that `taktile-xp-actions` must read it. Until something reads
it, it does nothing.

Every toggle and experiment uses `defaultValue = false`, `defaultTestValue = true` and the
`notifyAfter` from Step 2. Copy the identifier and type exactly from this table; do not re-derive
them.

### Definition shapes

```kotlin
val TAKTILE_<XP>_WORKFLOW: ConfigurationSetting<String, Unit> by configuration(
    identifierType = SettingIdentifierType.NoIdentifier,
    docs = "<table text>",
    defaultValue = "<slug>",
)

val TAKTILE_<XP>_XP_<yymmdd>: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
    identifierType = SettingIdentifierType.RetailerToken,
    docs = "<table text> false = CONTROL, true = TREATMENT.",
    defaultValue = false,
    defaultTestValue = true,
    notifyAfter = "<notifyAfter>",
)

val TAKTILE_<XP>_SEND_CONTROL_TO_TAKTILE_<yymmdd>: FeatureToggleSetting<Boolean, Unit>
    by featureToggle(
        identifierType = SettingIdentifierType.NoIdentifier,
        docs = "<table text>",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "<notifyAfter>",
    )

val USE_TAKTILE_<XP>_DECISION_<yymmdd>: FeatureToggleSetting<Boolean, Token<RETAILER>>
    by featureToggle(
        identifierType = SettingIdentifierType.RetailerToken,
        docs = "<table text>",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "<notifyAfter>",
    )
```

### Value shapes

Write the values exactly as [references/value-shapes.md](references/value-shapes.md) shows: the
staging value repeated in `staging`, `staging2` and `prerelease`, and the USE gate (and any per-XP
kill switch) as `testSegment`s in staging so Ops can override single retailers in Admin.

## Step 4: Verify

Tell Ops: "I'm checking that the settings compile and pass the settings validator."

Use the `run-bazel` skill to build the settings package. The build compiles both files, runs
detekt, and runs the module's FSL generator, which evaluates the DSL and catches most value errors:

```bash
bazel build //backend/backend-net-terms/backend-net-terms-settings/...
```

The aggregate settings validator (`settings_fsl_snapshot.bzl`) runs only in CI, so a passing local
build is necessary but not sufficient. Fix only failures in lines you added. If something outside
them fails, STOP and report it.

## Step 5: Hand back

Return the following to the caller, and nothing else. Standalone, give Ops the Ops table from Step 2
instead of the caller table, and keep the rest for the PR description:

- the caller table from Step 2, with final names
- the `<XP>` and `<yymmdd>` actually used, because every later layer must use the same ones
- whether a per-XP kill switch exists, and the reminder that `taktile-xp-actions` must read it
- the per-retailer override buckets for staging: `control` / `treatment` for the XP arm, and
  `override-enabled` / `override-disabled` for the USE gate (and the per-XP kill switch, if any)
- the diff's production line count (expect about 85 without the kill switch, about 100 with it)

If every setting already exists with these values, change nothing and report exactly
`no change needed`.

Standalone only: branch `<handle>/taktile-<xp-short-name>-01-settings` from `green` (shared contract),
commit, then push and open the PR per **Branches and PRs** in the shared contract, base `main`. The description gets a
short `### Why` paragraph linking the XP doc and the settings table. After a yes, record the PR in a
**Change log** row (today, "Settings for the XP, off in production", Rollout & monitoring, the PR,
**Reviewed by** left for Eng). Do not merge.
