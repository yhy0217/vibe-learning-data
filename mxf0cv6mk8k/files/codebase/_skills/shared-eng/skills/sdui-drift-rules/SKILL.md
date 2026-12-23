---
name: sdui-drift-rules
description: >
  Shared rules and vocabulary for the SDUI drift skills. Read before using sdui-key-list,
  sdui-client-spec or sdui-drift-compare — it defines the roles, the step contracts and the
  coverage vocabulary they reference rather than restate.
user-invocable: false
metadata:
  product_area: AI_TOOLS
  id: bf7381e6-397a-428c-bf1a-3d0ac7d6c9e2
  version: 4
---

# SDUI Drift Rules

Three skills audit whether one SDUI component's clients implement its proto contract, and whether
the clients agree with each other. It works on any component, including undocumented ones.

Roles stay separate so source reading and judgment remain independently reviewable, and this
contract is defined once here so the skills reference rather than restate it.

## Steps

Run them in order. Steps 1 and 2 return their output to the caller; step 3 publishes the report.

| Step | Skill                | Role      | Consumes                      | Produces                             | State rule                            |
| ---- | -------------------- | --------- | ----------------------------- | ------------------------------------ | ------------------------------------- |
| 1    | `sdui-key-list`      | Enumerate | Component identifier          | One canonical key list               | Complete or abort                     |
| 2    | `sdui-client-spec`   | Describe  | Key list, client repo and SHA | One client spec                      | One per platform; no prior state      |
| 3    | `sdui-drift-compare` | Compare   | Key list and available specs  | Drift report and spec-quality report | Specs only; no sources or prior state |

| Role      | Responsibility                             | Must not                      |
| --------- | ------------------------------------------ | ----------------------------- |
| Enumerate | Translate the contract into canonical keys | Interpret purpose or coverage |
| Describe  | Report what one source contains            | Compare or judge              |
| Compare   | Report divergence between specs            | Read source implementations   |

To prevent churn:

- Only `sdui-key-list` defines key identity and order.
- `sdui-client-spec` preserves that identity and never compares.
- `sdui-drift-compare` reads specs only and never changes them.
- Change this contract first; update a skill only when its execution must change.

## Describe contract

`sdui-client-spec` produces the spec `sdui-drift-compare` reads, so this is the interface between
them. Source-specific execution belongs in the skill; shared shape belongs here.

- Consume the canonical key list plus one authoritative source.
- Preserve key identity, order and `Group`.
- Emit one row for every in-scope key; use `not established`, never blanks.
- Describe platform-neutral outcomes, not implementation symbols or measurements.
- Record evidence and uncertainty without comparing or judging.
- End with `Sources read` and `Not covered`, including exact source refs and keys checked over
  total keys.

## Laws

1. **Derive one key list once.** Every skill must use the same keys.
2. **Model fields, not values.** One field is one key; record its value space separately.
3. **Describe outcomes, not implementation.** Omit framework mechanisms and design-system
   measurements.
4. **Falsify absence.** For every `no`, run and record the literal query that should have found
   coverage and its hit count.
5. **Never leave blanks.** Use `not established` when evidence is incomplete.
6. **Require rendered evidence.** DTO presence is `model only`; only a view establishes coverage.
7. **Make the key list complete.** A missing spec is visible to the comparator, which names it; a
   truncated key list silently invalidates every denominator downstream.
8. **Stay stateless.** Each audit reports current results and never reads a previous one.

## Vocabulary

| Coverage          | Meaning                                                 |
| ----------------- | ------------------------------------------------------- |
| `yes`             | Rendered across the full value space                    |
| `partial`         | Rendered for only part of the value space; name the gap |
| `model only`      | Parsed but not found in a view; not coverage            |
| `no`              | Absent after a falsifying search                        |
| `n/a`             | The source has nothing to represent                     |
| `not established` | Not verified                                            |

| Finding        | Meaning                                                         |
| -------------- | --------------------------------------------------------------- |
| `Scope`        | Platform is not registered; emit once per platform, not per key |
| `Absent`       | A registered client lacks a declared field                      |
| `Narrowed`     | Coverage excludes part of the field's value space               |
| `Unrendered`   | Every registered client reports `model only`                    |
| `Disagreement` | Covered clients describe different outcomes                     |
| `Verify`       | Evidence is ambiguous or an absence was not falsified           |

Authority is not uniform. A contract-backed key is judged against the proto key list; an `envelope`
key belongs to each platform's shared SDUI framework, so never attribute its findings to the
component.

## Where the report goes

The drift report is not returned in conversation and not committed to a repository.
`sdui-drift-compare` creates one new page in the
[SDUI Drift Artifacts](https://app.notion.com/p/d09156ec9b354876be677e73b2f430e5) Notion database,
using the Notion MCP `create-pages` tool, with these properties:

| Property    | Value                                                                    |
| ----------- | ------------------------------------------------------------------------ |
| `Report`    | `Drift report · {component} · {YYYY-MM-DD}`                              |
| `Component` | The registry arm `sdui-key-list` resolved, verbatim                      |
| `Type`      | `Drift report`                                                           |
| `Date`      | The date the specs read their sources, not the date the page was created |
| `Layer`     | Every layer the audit covered; `4 · Client Rendering` at minimum         |

Spell `Component` exactly as `sdui-key-list` resolved it, because the database groups on that text
and a reworded arm starts a second group for the same component. Tag `Layer` with every layer
covered rather than the nearest one, so a reader filtering to the layer they own still sees the
page.

`Type` also offers `Key list` and `Client spec report`, for artifacts filed by hand. These skills
publish neither: steps 1 and 2 return their output to the caller.

The database is append-only. A page records what was true on a date, so create a new one and never
edit or delete an earlier one; a later audit supersedes it rather than rewriting it.

## Out of scope

These three steps answer whether the clients implement the contract and agree with each other. They
deliberately do not cover:

- **Design.** No source describes Figma, so the audit cannot report design divergence.
- **Enrichment.** Client state the contract does not explain is not compared. Do not report it as
  drift, and do not treat its absence from a spec as a finding.
- **Decisions.** Findings are reported, never triaged, ranked, assigned or recorded to a register.

Two further prohibitions:

- Do not infer production traffic; this pipeline cannot observe emitted values.
- Do not edit a skill mid-audit; report the defect and stop.
