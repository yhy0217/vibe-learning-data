---
name: product-experimentation
description: >
  Understand, create, test, review, and launch Product Listing Quality (PLQ) experiments
  (HIS, FOCUS, Description, Title, image replacement, PIE, PDP sections).
  Use when the user asks to:
  - launch a new PLQ model version (data scientist launch PR: setting, FSL, map, proto, image replacement behaviour, field registry)
  - add a new PLQ experiment to a surface (HIS, FOCUS, description, title, image replacement, PIE, PDP sections)
  - write or generate integration tests for product experimentation on a surface
  - review a PR that changes experiment settings, suggestion logic, or decorators
  - understand how the product listing quality experimentation system works
paths:
  - core/core-product-listing-quality/**
  - "**/*ProductExperimentation*"
  - "**/*SuggestionFetcher*"
  - "**/product_listing_quality/suggestion/**"
  - protos/src/main/proto/faire/listing_quality/**
metadata:
  id: d693e393-075d-47e9-99e6-e519a31b587e
  version: 6
  product_area: PRODUCT_LISTING_QUALITY
allowed-tools:
  - AskUserQuestion
---

# Product Experimentation

Product Listing Quality (PLQ) runs A/B experiments on product content — hero images, focus crops, descriptions, titles, and higher-res image replacements — shown to retailers across different surfaces (search, brand page, PDP, carts, orders, etc.).

The system is built around three concepts:

- **Suggestion** — pre-computed alternative content (images, crops, descriptions) for a product, tagged with a model version. This is product-level data independent of any retailer.
- **Experimentation** — settings that bucket retailers into experiments, mapping each setting to a model version. This is retailer-level data that determines which suggestions are active.
- **Decoration** — the layer that combines suggestions with a retailer's experiment status to produce the final product content at display time.

## Step 1: Determine Intent

If the user's intent is not already clear from their message, use the `AskUserQuestion` tool with these options:

- **Understand** — Learn how the PLQ experimentation system works (architecture, data flow, key classes)
- **Create** — Add a new experiment or wire experimentation into a new surface
- **Launch (DS)** — Open the launch PRs for a new model version (setting, FSL at 0%, map line, proto enum, image replacement behaviour line, datascience field registry line)
- **Test** — Write or generate integration tests for product experimentation on a surface
- **Review** — Review a PR for correctness against PLQ experiment patterns

Use **Understand** when the user asks how the system works or wants an architecture explanation. Use **Test** when the user asks to write or generate integration tests (surface name may still need to be collected). Use **Review** when the user pastes a diff or asks to review a PR. Use **Launch (DS)** for a new model version launch PR on an existing field. Use **Create** only when wiring experimentation into a new surface or decorator, not for launch PRs. After a Launch (DS) PR is drafted, tell the user: ramp and conclusion steps are handled by [rollout-analysis.md](../faire-settings-backend/references/rollout-analysis.md), and post-experiment cleanup by [faire-settings-backend](../faire-settings-backend/SKILL.md) (and `faire-settings` for cross-client cleanup). Do not attempt those steps in this skill.

## Step 2: Execute Task

### Route: Understand

1. Read [references/overview.md](references/overview.md) for the end-to-end flow and architecture diagram
2. For deeper detail on a specific concept, read the corresponding reference:
   - [references/experimentation.md](references/experimentation.md) — settings, experiment-to-model-version maps, assignment mechanisms
   - [references/suggestion.md](references/suggestion.md) — suggestion pipeline, data model, fetcher
   - [references/decoration.md](references/decoration.md) — decorator pattern, surface implementations, business rules
3. Summarize the relevant architecture, calling out the key classes and their responsibilities

### Route: Create

1. Read [references/experimentation.md](references/experimentation.md) for the full workflow
2. Determine the experiment type from the nine maps in [references/experimentation.md](references/experimentation.md) (HIS, FOCUS hero, non-hero FOCUS, description, description replacement, title, image replacement, PIE/enriched images, PDP sections)
3. Define the experiment setting following the template in experimentation.md (setting name, identifier type, model version)
4. Register the setting-to-model-version mapping in `ListingQualityProductExperimentation`
5. Verify the suggestion pipeline produces suggestions tagged with the new model version
6. If wiring a new surface: read [references/decoration.md](references/decoration.md) and implement a `ProductExperimentationDecorator` following the existing pattern
7. Validate: build compiles, experiment setting is correctly mapped, decorator applies suggestions

If the user asked to launch a new model version rather than wire a surface, switch to Launch (DS).

### Route: Launch (DS)

1. Collect all five inputs — field, model version, owner, audience, and writer DAG id — before writing any files. If any are missing from the user's message, use a single `AskUserQuestion` call listing all missing items together. Do not infer owner or audience from context; always confirm them explicitly.
2. Read [references/launch-ds.md](references/launch-ds.md) for the setting template, FSL at 0%, audience notes, map/proto steps, the behaviour line, and the field registry
3. Read [references/experimentation.md](references/experimentation.md) for the nine maps and the FSL module path
4. Write one backend launch PR that includes:
   - The setting in `CoreProductListingQualitySettings.kt`
   - Its FSL block at 0% traffic in `CoreProductListingQualitySettingsConfigurationModule.kt`
   - The map line in `ListingQualityProductExperimentation`
   - The model version's proto enum value in `product_listing_quality_recommendation.proto` if it is new
   - For image replacement only, a line in `ImageReplacementPriority.BEHAVIORS` that picks `PINCER`, `COLOR_LIGHTING` or `UPSCALE`, at the same position as the map line. If none fits, stop and ask for a Listing Quality backend engineer.
5. The draft PR must include `defaultTestValue`, `exposeToPages`, `recordAccessInActionMetadata`, and an FSL `abTest` with `traffic = ZERO_PERCENT`
6. Write the datascience half: the version and its writer DAG id in `field_registry.py` (see [references/launch-ds.md](references/launch-ds.md))
7. Do not ramp traffic or conclude the experiment in this PR. After the PR is drafted, tell the user: ramp and conclusion steps are handled by [rollout-analysis.md](../faire-settings-backend/references/rollout-analysis.md), and post-experiment cleanup by [faire-settings-backend](../faire-settings-backend/SKILL.md) (and `faire-settings` for cross-client cleanup). Do not attempt those steps in this skill.

### Route: Test

1. If the surface name is not already clear from the user's message, use `AskUserQuestion` to ask which surface the tests are for (for example search, brand page, orders, PDP, or carts)
2. Read [references/test-guideline.md](references/test-guideline.md) for scenarios, templates, and key test classes
3. Identify the surface and its assignment type (client-side vs server-side) from the Reference Implementations table
4. Determine which scenarios apply:
   - Scenarios 1-4 (ImageExperimentationTest) — always required
   - Scenarios 5-7 (client-side) or 5s-7s (server-side) — based on assignment type
   - Scenario 7/7s (logged-out) — only if the surface returns products for anonymous users
5. Generate one flat `{Surface}ProductExperimentationTest` class (no nested/inner test classes).
   Group scenario families with section comments (for example `// Image experimentation scenarios`
   and `// Assignment scenarios`) instead of extra classes.
6. Validate: test compiles, covers all applicable scenarios, follows the Review Rules checklist at the end of test-guideline.md

### Route: Review

1. If the PR diff or changed files have not been provided, use `AskUserQuestion` to ask the user to paste the relevant changed files, a PR URL, or a short description of the changes
2. Identify which area(s) the change touches (settings, suggestions, decorators, tests)
3. Read the reference for each area being changed:
   - Settings or experiment config → [references/experimentation.md](references/experimentation.md)
   - A DS launch PR (new setting + FSL + map) → [references/launch-ds.md](references/launch-ds.md)
   - Suggestion pipeline → [references/suggestion.md](references/suggestion.md)
   - Decorators or surface wiring → [references/decoration.md](references/decoration.md)
   - Tests → [references/test-guideline.md](references/test-guideline.md)
4. Check the Review Rules section at the end of each relevant reference
5. Verify backward compatibility: assignment must fire for both treatment and control groups
6. Report findings with specific line references and suggested fixes
