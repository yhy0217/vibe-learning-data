---
name: detekt-rule-placement
description: Decide where and how to write or configure a detekt rule — existing `detekt.yaml` / `faire.detekt.yaml` config, public `faire-detekt-rules`, or internal `detekt-rules/`. Use when enabling or configuring a rule, adding an import ban, starting a custom rule, configuring `includes`/`excludes` or `autoCorrect`, or reviewing a PR that changes detekt rules.
paths:
  - detekt.yaml
  - faire.detekt.yaml
  - detekt-rules/**
  - bazel/detekt/**
metadata:
  id: 268ffb0a-9a98-4b98-91a9-9076595b6b22
  version: 4
  product_area: CI_CD
---

# Detekt Rule Placement Skill

Use this skill when:

- You are enabling or configuring a rule in `detekt.yaml` or `faire.detekt.yaml`
- You are about to create a new custom detekt rule or path-scoped rule
- You need to decide between YAML configuration, the public library
  (`Faire/faire-detekt-rules`), and the internal module (`detekt-rules/`)
- You are configuring `includes`/`excludes`, `autoCorrect`, or baseline signatures on a rule
- You are reviewing a PR that adds or modifies a detekt rule

---

## Quick Reference: The Two Rule Locations

| Aspect          | Public library                                                                      | Internal module                                                              |
| --------------- | ----------------------------------------------------------------------------------- | ---------------------------------------------------------------------------- |
| **Repo**        | [`Faire/faire-detekt-rules`](https://github.com/Faire/faire-detekt-rules) on GitHub | `detekt-rules/` at backend monorepo root                                     |
| **RuleSet id**  | `FaireRuleSet`                                                                      | `faire`                                                                      |
| **Provider**    | `com.faire.detekt.FaireRulesProvider`                                               | `com.faire.detekt.internal.FaireDetektRulesProvider`                         |
| **Config file** | `detekt.yaml` under `FaireRuleSet:`                                                 | `faire.detekt.yaml` under `faire:`                                           |
| **Published**   | Maven Central (`com.faire:faire-detekt-rules`)                                      | Not published; built in-repo                                                 |
| **Wired by**    | `@maven//:com_faire_faire_detekt_rules` in `bazel/detekt/detekt_macros.bzl`         | `//detekt-rules:detekt_rules_plugin_jar` in `bazel/detekt/detekt_macros.bzl` |

---

## Before Adding or Enabling a Rule: Read the YAML Comments First

Before flipping an `active: false` rule on or writing a new custom rule, read the rule's
existing block and surrounding `#` comments in `detekt.yaml` and `faire.detekt.yaml`:

- **Replacement pointers above disabled rules:** Many `active: false` built-in rules have a
  comment right above them naming the active rule Faire uses instead (e.g.
  `# We use PreventBannedImports instead which has autocorrect.` above `ForbiddenImport`,
  `# Use MaxLineLength instead.` above `MaximumLineLength`, `# Use MatchingDeclarationName instead.`
  above `Filename`). Configure the replacement rule rather than enabling the disabled one.
- **Companion-file and rollout notes inside active rules:** Rule blocks document follow-up
  steps and constraints inline (for example, `PreventBannedImports` reminds you to add a
  `<name>` entry under `<excluded-names>` in `.idea/codeInsightSettings.xml`, and rules in
  `faire.detekt.yaml` explain why `autoCorrect: false` or specific `excludes` are set).

---

## Decision Tree

```text
Is the violation pattern based solely on Kotlin language / standard-library
knowledge — no Faire-specific types, naming conventions, or business logic?
│
├─ YES → Could any Kotlin project benefit from this rule?
│        │
│        ├─ YES → Place in PUBLIC LIBRARY (Faire/faire-detekt-rules)
│        │
│        └─ NO  → Place in INTERNAL MODULE (detekt-rules/)
│
└─ NO  → Place in INTERNAL MODULE (detekt-rules/)
```

When in doubt, **start internal**. It is easier to extract an internal rule
into the public library than to un-publish a public rule.

---

## Public Library — `Faire/faire-detekt-rules`

**Choose this when all of the following are true:**

1. The rule enforces Kotlin language semantics, stdlib best practices, or
   widely-accepted idiomatic Kotlin — not Faire-specific conventions.
2. Any Kotlin project could benefit from the rule.
3. The rule has zero dependency on Faire-internal types, annotations, or APIs.
4. The rule name and description are self-explanatory to developers outside Faire.

**Examples:**

| Rule                                        | Rationale                                |
| ------------------------------------------- | ---------------------------------------- |
| `GetOrDefaultShouldBeReplacedWithGetOrElse` | stdlib idiom                             |
| `NoNonPrivateGlobalVariables`               | general encapsulation                    |
| `UseEntriesInsteadOfValuesOnEnum`           | Kotlin 1.9+ language improvement         |
| `AlwaysUseIsTrueOrIsFalse`                  | test readability (any assertion library) |
| `PreferIgnoreCase`                          | stdlib string API                        |
| `PreventBannedImports`                      | import hygiene (configurable via YAML)   |

---

## Internal Module — `detekt-rules/`

**Choose this when any of the following is true:**

1. The rule enforces a Faire-specific convention (naming patterns, required
   annotations, banned internal APIs, framework constraints).
2. The rule depends on Faire-internal types, FQNs, protos, or generated code.
3. The rule encodes Faire business-domain knowledge (e.g. "do not call
   `DbUser.brand` directly", "actions must not cache mutable state").
4. The rule is experimental — ship internally first, extract to the public
   library later if it generalises.

**Examples:**

| Rule                              | Rationale                       |
| --------------------------------- | ------------------------------- |
| `AllQueriesAreObjects`            | Faire query-object convention   |
| `DoNotCallDbUserBrand`            | Faire entity deprecation        |
| `DoNotUseNativeQueries`           | Faire Hibernate/Yawn convention |
| `EndpointBodyShouldExtendMessage` | Faire endpoint convention       |

---

## Repo-Wide YAML Config vs. Path-Scoped Subclasses

Detekt YAML only allows one config block per rule ID, so all entries listed under a rule
in `detekt.yaml` share one global `includes`/`excludes` filter. Using `PreventBannedImports`
as an example:

- **Banned repo-wide:** add the import to `PreventBannedImports` in `detekt.yaml` (use
  `withAlternatives` **only** when the replacement is drop-in with zero call-site edits;
  use `withoutAlternatives` when call sites, methods, or annotations also change).
- **Banned only in specific paths** (for example Misk services, while still allowed in
  `backend/`): setting `excludes` on `PreventBannedImports` in `detekt.yaml` would exempt
  `backend/` from every other repo-wide import ban. Instead, subclass
  `com.faire.detekt.internal.rules.PreventBannedImports` in `detekt-rules/` under a
  distinct rule ID (like `EnforceMiskActionAnnotationsRule`) and set
  `includes`/`excludes` on that rule in `faire.detekt.yaml`, keeping `src/test` and
  `src/testFixtures` included unless intentionally exempted.

---

## Authoring & Configuration Pitfalls (Detekt 2 + Bazel)

### 1. Per-import baseline signatures (`Entity.from(importDirective)`)

Rules that report on a `KtImportDirective` **must** build their finding `Entity` with
`Entity.from(importDirective)`, and **never** `importDirective.toEntity()`, because
`toEntity()` collapses every import in a file to the same file-level baseline `<ID>` that
looks like `<Rule>:<File.kt>:<package>.<File.kt>`. This format silently suppresses any
additional banned imports added to that file later. However, `Entity.from(importDirective)`
yields an `<ID>` like `<Rule>:<File.kt>:import <fqn>`, which is much more informative.

Always assert `finding.entity.signature` (`"import <fqn>"`) in unit tests — including when
subclassing an existing internal helper (inspect
`com.faire.detekt.internal.rules.PreventBannedImports` first: while it still calls
`importDirective.toEntity()`, subclasses inherit file-level `<ID>`s unless the base rule
and its baselines are migrated to `Entity.from(importDirective)`).

### 2. Detekt 2 `PathFilters` in Bazel (`{.,./bazel-out/*/bin}/...`)

Detekt 2 evaluates `includes` and `excludes` with Java NIO `glob:` matchers against
working-directory-relative paths starting with `./`:

- Direct `srcs` and `./trunk check` pass `./<dir>/...`.
- Bazel `detekt` / `detekt_type_resolution` actions unpack source jars and filtered
  sources under `./bazel-out/<cfg>/bin/<dir>/...`.

A bare `"backend/**"` matches neither prefix, while `"**/backend/**"` over-matches
package segments like `.../com/faire/backend/...`. Anchor repo-root directory globs with
`"{.,./bazel-out/*/bin}/<dir>/**"` (matching `&tr_rollout_excludes` in `detekt.yaml` and
`faire.detekt.yaml`), and verify both `./trunk check` and `bazel build` on an included
and an excluded target.

### 3. `autoCorrect: true` still mutates baselined files on `./trunk fmt`

`faire:` in `faire.detekt.yaml` sets `autoCorrect: true` at the ruleset level, and
`PreventBannedImports` in `detekt.yaml` has `autoCorrect: true`. While Bazel baseline
generation (`scripts/detekt/regenerate_baselines.py`) runs with `DETEKT_FLAG_AUTO_CORRECT = False`,
`./trunk fmt` runs `faire-detekt-cli --auto-correct --baseline <baseline.xml>` on touched
files — and in Detekt 2, rules write `KtFile.modifiedText` during AST traversal **before**
`--baseline` filters reported findings. Even **after** a violation is recorded in
`detekt-baseline.xml`, flipping `autoCorrect: true` causes `./trunk fmt` to rewrite that
baselined violation the next time anyone edits the file:

- **Unsafe auto-fix on baselined sites** (call sites, visibility, or cross-module callers
  would break without manual edits — e.g. `InjectableConstructorShouldBeInternal`,
  `ProvidesMethodShouldBeInternal`): roll out with `autoCorrect: false` and baseline
  existing violations, burn down the baseline in follow-ups, and **only set
  `autoCorrect: true` once those baselined entries are eliminated** (or use
  `withoutAlternatives` instead of `withAlternatives` on `PreventBannedImports`).
- **100% drop-in auto-fix** (every replacement compiles in isolation and you only
  baselined to avoid a repo-wide diff): `autoCorrect: true` is safe if opportunistic
  boy-scout rewrites on touched files are desired.

---

## Edge Cases

### "It started internal but generalised"

If an internal rule has no Faire-specific dependencies and would benefit other
Kotlin projects, **extract it** to the public library:

1. Remove Faire-specific names from the rule, description, and KDoc.
2. Move it to `Faire/faire-detekt-rules` and publish a new version.
3. Add a `detekt.yaml` entry under `FaireRuleSet:` in the backend repo.
4. Remove the internal copy from `detekt-rules/` and its `faire.detekt.yaml` entry.
