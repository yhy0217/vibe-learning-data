# Project Handoff: Product Replication to Shipping

> **Purpose:** Complete, single-source-of-truth handoff from the design & alignment phase for the **Product Replication to Shipping** Cursor Project Coordinator (`Faire/backend`).
> **Last updated:** 2026-12-02 (incorporates final `#service-catalogs` alignment with Kevin Brightwell, Emily Despas, and Erick Dransch).

---

## 0. Coordinator First-Run Checklist (No Code Edits Yet)

When you receive this file as the new Project Coordinator:
1. Persist Section 7 (**Standing Rules**) into `/cursor/stores/self/preferences.md`.
2. Persist Sections 1–6 into `/cursor/stores/self/notes.md` (and optionally split ADRs into `/cursor/stores/self/docs/decisions.md`).
3. **Mandatory Read-Only Reference Ingestion (DO NOT write/post/edit/react anywhere):**
   - Read the **Notion Design Doc**: https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c
   - Read the **`#service-catalogs` alignment thread**: https://faire-wholesale.slack.com/archives/C045GHN7CSV/p1796064851592079 (`C045GHN7CSV`, `thread_ts: 1796064851.592079`)
   - Read the **`#eng-shipbob-integration` design review thread**: https://faire-wholesale.slack.com/archives/C09MLEHLERH/p1795099202745339 (`C09MLEHLERH`, `thread_ts: 1795099202.745339`)
   - Verify read access to Linear project `P-FBF-4377`.
   - **STRICT RULE:** Treat the Design Doc and both Slack threads as **mandatory read-only references**. NEVER send, reply to, edit, delete, or add reactions to any Slack message, and NEVER edit Notion or Linear without Hanyu's explicit confirmation.
4. **Status check before spawning Wave 1 implementation workers:**
   - Linear M1 tickets (`FBF-345536` through `FBF-345540`) are **already updated** to match the `#service-catalogs` alignment.
   - Notion Design Doc updates (Section 0, 2.2.1, 3.3/3.3.1, 4.1–4.3 table rename, Section 5 Milestones) have been submitted as **pending Suggested Edits** for Hanyu to review/accept.
   - Confirm with Hanyu before spawning Wave 1 workers (`M1.2` `FBF-345537` CRDB migrations and `M1.1` `FBF-345536` `catalogs` generic republish flow).

---

## 1. Ground-Truth Links & Stakeholders

- **Repository:** `Faire/backend`
- **Notion Design Doc (MANDATORY READ-ONLY REFERENCE):** [Product Replication to Shipping Eng Design Doc](https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c)
  - *(Note: Updates for Section 0, 2.2.1, 3.3/3.3.1, table rename to `fulfillment_product_vendor_sync_states`, and Section 5 Milestones are submitted as pending Suggested Edits for Hanyu's review; Decision 3 below is authoritative.)*
- **Linear Project:** [Product Replication to Shipping (`P-FBF-4377`)](https://linear.app/faire/project/product-replication-to-shipping-2bc32665674f)
  - Team: `FBF` | Assignee: `Hanyu Yao`
  - Milestone 1: `Milestone 1: Replicate FBF Products into Shipping` (ID: `79b13afb-47ff-4137-937b-55bc7dfcab8d`)
- **Mandatory Slack Reference Threads (STRICTLY READ-ONLY — NEVER send, reply, edit, or react):**
  - `#service-catalogs`: https://faire-wholesale.slack.com/archives/C045GHN7CSV/p1796064851592079 (`C045GHN7CSV`, `thread_ts: 1796064851.592079`) — **CRITICAL latest alignment** with Kevin Brightwell, Emily Despas, and Erick Dransch on `catalogs`-side generic async republish.
  - `#eng-shipbob-integration`: https://faire-wholesale.slack.com/archives/C09MLEHLERH/p1795099202745339 (`C09MLEHLERH`, `thread_ts: 1795099202.745339`) — internal design review & alignment with Chinmaya Nathany, Ben Cassell, Benjamin Klassen, and Rohit Bansal.
- **Stakeholders & Reviewers:**
  - **FBF / Shipping design reviewers:** Chinmaya Nathany, Ben Cassell, Benjamin Klassen, Rohit Bansal
  - **Catalogs / Service boundary reviewers:** Kevin Brightwell, Emily Despas, Erick Dransch

---

## 2. Finalized Architecture Decisions (ADRs)

All core architectural decisions are aligned. **Where anything here conflicts with an older section of the Notion doc or an older Linear ticket description, THIS document wins.**

### Decision 1 — Data Scope (Design Doc Sec 2.2): **FBF Brands Only** (Aligned)
- **Scope:** Replicate only brands with ShipBob credentials (`fulfillment_credentials` row for ShipBob, regardless of whether auth is expired or `PRODUCT_SYNC` is enabled, to avoid missing edits during transient states / replica lag).
- **Verified Snowflake baseline:**
  - ~235–240 credentialed FBF brands (~232 active, ~3 unlinked/expired)
  - ~63.8K–79K products, ~119.7K options, ~39.7K fulfillment preferences
  - Median brand: ~39–124 options (1 page); largest brand: ~5,171 products / ~24.1K options
  - Expected CRDB write load for FBF-only: ~20K writes/day (~0.2 writes/s, <1% of `shipping`'s current CRDB load).
- **Two-gate Kafka consumer filtering (Hop 1):**
  1. **Gate 1 (`shouldConsume(event)` — `shop-integration` pattern):** Cached FBF brand check in memory; drops ~99% of non-FBF catalog events before touching CRDB. Invalidate/refresh cache on ShipBob OAuth onboarding (`handleOauthCallback`).
  2. **Gate 2 (`hasRelevantChanges(event)` — `layout` pattern):** Skip CRDB `UPDATE` when only non-ShipBob fields changed (e.g., images, irrelevant metadata, or bare `source_version` bumps).
- **Unlink retention / cleanup:** Explicitly deferred to follow-on work (aligned with Chinmaya).

### Decision 2 — Replica Shape (Design Doc Sec 3.1): **Pure Copy + Code Domain Layer** (Aligned)
- **Replicated tables in `shipping` CRDB** (1 table per upstream `catalogs` event stream, storing only the selective columns needed for ShipBob/fulfillment):
  1. `products` (`DbShippingProduct`) — uses `CrdbBatchReplicatedExposedEntityEventConsumer`
  2. `product_options` (`DbShippingProductOption`) — uses `CrdbBatchReplicatedExposedEntityEventConsumer`
  3. `product_option_fulfillment_preferences` (`DbShippingProductOptionFulfillmentPreferences`) — uses a small custom consumer on `BatchReplicatedEntityEventConsumer` keyed by `productOptionToken` (entity has no independent exposed token).
- **Domain abstraction:** Translation to vendor-agnostic `FulfillmentProduct` / `FulfillmentItem` lives in Kotlin code (read/push path), NOT in merged/transformed DB tables.
- **Shipping-owned metadata:** Lives in separate `fulfillment_*` tables joined by token (`fulfillment_product_vendor_matches`, `fulfillment_sync_settings`, and the new M2 sync state table).

### Decision 3 — Initial Import & Backfill (Design Doc Sec 3.3.1): **Generic Event-Triggered Async Push from `catalogs`** (**LATEST `#service-catalogs` ALIGNMENT — OVERRIDES OLD DOC**)
Agreed explicitly by Kevin Brightwell, Emily Despas, and Erick Dransch in `#service-catalogs`:
1. **Brand onboards to FBF in `shipping`** (`ShipbobOnboardingService.handleOauthCallback`): creates `DbFulfillmentCredentials` row and invalidates the FBF brand filter cache.
2. **`shipping` emits a generic, fire-and-forget request/event to `catalogs`** containing `(brandToken, targetServiceName = "shipping", ...)` (mirroring `PublishableEntityBackfill`'s `targetServiceName` parameter).
   - **Strict service boundary (Erick's requirement):** `catalogs` has **zero knowledge** of FBF, ShipBob, or `shipping`'s selective replication policy. Any selective-replication consumer (e.g., `shop-integration` in the future) can reuse the exact same generic mechanism.
3. **`catalogs` consumes the request asynchronously** (modeled on `CatalogsDeleteBrandTranslationOverridesEventConsumer` + chunked fan-out jobs):
   - Reads from **`catalogs` replica DB** (never primary).
   - Chunks by brand products (e.g., 50–100 products/job, bounded queue concurrency) and publishes via **`DirectEventPublisher`** (direct gRPC `PostEvents` to `targetServiceName`, **zero global Kafka blast**).
   - Within each chunk, publish `Preferences` & `ProductOption` before `Product` so a single product's 3 pieces arrive closely together.
   - **Fire-and-forget — NO completion signal**, NO `initial_product_import_completed_at` column on `fulfillment_credentials`.
4. **Concurrent live Kafka updates:** Live `shipping` Kafka consumers start accepting the brand immediately after step 1; any overlap with step 3's direct backfill events is handled natively by `sourceVersion` checks in the replicated consumers.
5. **Existing ~240 FBF brands (one-time M1 seed):** Reuse the **exact same step 2 trigger** via a rate-paced **`shipping` Backfila** (easy to throttle/pause anytime, zero separate import codepath).
- **Next step promised to `#service-catalogs`:** Share a quick PR/event shape for steps (2) & (3) with Kevin/Emily/Erick early in M1.

### Decision 4 — Hop 2 Change Detection (Design Doc Sec 4.1.1, Milestone 2): **Desired-State SHA-256 Hash** (Aligned)
- Compute `desired_hash` using `ContentDigest.SHA_256` with the schema version embedded as a string prefix in the hash input (e.g., `"v1:" + canonicalPayload`, matching `SafetyKitPayloadFingerprinter`) — **no `hash_version` DB column**.
- **AI Customs Summarizer (`ShipbobCustomsDescriptionAiSummarizer`) excluded from v1 hashing:** On Portkey failure during product create (no `vendorProductId` yet), fall back to deterministic 125-char truncation so a Portkey outage never blocks ShipBob creation or inbound shipments; alert on Portkey failures.
- **Dedicated sync state table:** Proposed name **`fulfillment_product_vendor_sync_states`** (per Chinmaya's naming suggestion to match `fulfillment_product_vendor_matches`; confirm final rename in Notion). Keyed by `(fulfillment_vendor, product_token)`.
- **Lean schema (for recommended 4.2 Option 1 — Push job is the SOLE writer of business columns):**
  - **Keep:** `token` / `id`, `fulfillment_vendor`, `product_token`, `brand_token`, `last_synced_hash`, `last_sync_started_at` (merged from `synced_up_to_at` + `last_synced_at`, observability only under Option 1), `last_attempt_at` (for `ASC NULLS FIRST` ordering), `failure_count`, `last_failed_hash` (auto-unparks a `failure_count >= 3` product immediately when merchant edits change `desired_hash != last_failed_hash`).
  - **Dropped (per start-lean review):** `hash_version`, `attempt_count`, `last_completed_attempt`, `last_failure_reason` (log instead), and `last_updated_at` (dropped under 4.2 Option 1).
- **Product-level granularity tradeoff (accepted for v1):** Updates patch the full product (all active options) to keep 1 sync-state row + 1 hash per product and conserve ShipBob rate limit. If 1 bad option triggers a 4xx (e.g., `DuplicateVariantNames`), the product parks + alerts after threshold; soft-delete deactivation (`VariantHasInventory`) is isolated separately. Monitor frequency in shadow/rollout before considering option-level splitting.

### Decision 5 — Hop 2 Trigger & Filtering (Design Doc Sec 4.2, Milestone 2): **Per-Brand `DebouncerJobHandler` + In-Memory Brand Hash Diff** (Recommended; awaiting final rubber-stamp on Notion/Slack)
- **Hop 1 trigger:** On material replica change, Hop 1 consumer enqueues `TriggerBrandProductSyncJob(brandToken)` (does **not** write to `fulfillment_product_vendor_sync_states`).
- **Debouncing:** `DebouncerJobHandler<..., Token<BRAND>>` (15m window, leading + trailing semantics, matching `shop-integration` precedent).
- **Execution (`SyncBrandProductsJob`):**
  - Acquires per-brand serialization (`GlobalLock` / job-level dedupe; note `GlobalLock` 10s lease vs 20s ShipBob socket timeout — do NOT rely on a bare 10s lock across multi-call ShipBob pushes).
  - Cursor-paginates the brand's replica rows in memory, computes `desired_hash`, diffs against `last_synced_hash` (and checks `failure_count < 3 || desired_hash != last_failed_hash`).
  - Respects `150 req/min/brand` rate limit, pushes up to `K` changed products ordered by `last_attempt_at ASC NULLS FIRST`, and self-enqueues a `delayedPublish` continuation job if more than `K` products remain.
  - `429` stops the current batch; `5xx` retries without incrementing `failure_count`; `4xx` increments `failure_count` and parks + alerts at threshold.
- **Unified entry point:** Live edits, onboarding backfill arrivals, reconnects, manual resyncs, and daily drift sweep all flow through the same brand sync job.

---

## 3. Rejected Alternatives & Review Gotchas (Do Not Re-Introduce)

| Rejected Idea / Gotcha | Why Rejected / Required Guardrail |
| --- | --- |
| `InternalFetchEntityEventPayloadAction` RPC pull + `token.proto` enum | Rejected by Kevin Brightwell (`#service-catalogs`): hits `catalogs` primary DB synchronously, intended only for checkout-grade latency (`carts`), wrong fit for onboarding backfill. |
| `catalogs` listening to `FbfSignupEvent` / hardcoding `shipping` | Rejected by Erick Dransch (`#service-catalogs`): violates service boundaries. Must use generic request with `targetServiceName` parameter. |
| Completion signal / `initial_product_import_completed_at` column | Dropped per Emily Despas & Kevin Brightwell: fire-and-forget republish + Hop 2 debouncer + `desired_hash` converges naturally without state-tracking complexity. |
| Reusing Hibernate `DbTimestampedEntity.updated_at` for dirty tracking | Rohit & Ben Cassell caught infinite loop: Txn 2 writes (`last_synced_hash`, `last_attempt_at`, etc.) auto-bump `updated_at`, re-triggering syncs forever. Ben Klassen also `+1` against application logic on Hibernate `updated_at`. Eliminated entirely by 4.2 Option 1. |
| Full-catalog (~260K brands) replication | Would dwarf `shipping`'s existing CRDB write load (66 → 240+ writes/s) and blur ownership. |
| Overloading `fulfillment_product_vendor_matches` with sync state | **CRITICAL:** ShipBob Prepacks inserts rows with `product_option_token = NULL` and `prepack_recipe IS NOT NULL`. **Every new query added to `fulfillment_product_vendor_matches` MUST filter `prepack_recipe IS NULL`.** |
| Multiplying wholesale price by `unitMultiplier` for all options | **CRITICAL (Rohit's catch):** In ShipBob mapping, wholesale price is multiplied by `unitMultiplier` **except for testers**. Preserve tester exception! |
| Name parity risk (Sec 3.2, M1 → M2 exit gate) | Must verify in `M1.3` / `M1.5` that `ProductEvent.machineTranslatedEnglishName` and `ProductOptionEvent.name` / `productVariations` match `listProducts` output sent to ShipBob today. |

---

## 4. Verified Codebase Precedents (`Faire/backend`)

### Selective Replication & Two-Gate Filtering (Hop 1)
- **Brand-level `shouldConsume` filter (`shop-integration`):**
  - `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/faire/brand/ProductEventConsumer.kt`
  - `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/faire/brand/FaireBrandProductOptionEventConsumer.kt`
- **Field-level material change check (`layout`):**
  - `layout/src/main/kotlin/com/faire/layout/replication/ProductEventConsumer.kt`
  - `layout/src/main/kotlin/com/faire/layout/replication/ProductOptionEventConsumer.kt`
- **Shipping CRDB replication registration & contract tests:**
  - `shipping/src/main/kotlin/com/faire/shipping/persistence/ShippingReplicatedTable.kt`
  - `shipping/src/main/kotlin/com/faire/shipping/persistence/ShippingCrdbReplicationModule.kt`
  - `shipping/src/main/kotlin/com/faire/shipping/persistence/ShippingCrdbReplicationEntitiesModule.kt`
  - `shipping/src/test/kotlin/com/faire/shipping/persistence/ShippingReplicatedTableContractTest.kt`

### Generic Async Republish & Direct Event Publishing (`catalogs` / `core-events`)
- **Prior art cited by Emily Despas (`catalogs` event consumer → replica read → fan-out):**
  - `catalogs/catalogs-localization/src/main/kotlin/com/faire/catalogs/localization/CatalogsDeleteBrandTranslationOverridesEventConsumer.kt`
- **Direct RPC event publishing (no global Kafka blast):**
  - `core/core-events/src/main/kotlin/com/faire/core/event/EventBackfillDirectEventPublisher.kt`
  - `core/core-events/src/main/kotlin/com/faire/core/event/PublishableEntityBackfill.kt`
  - `core/core-events/src/main/kotlin/com/faire/core/event/ExposedPublishableEntityBackfill.kt`

### Shipping Onboarding, Vendor Matches & Current ShipBob Sync
- `shipping/src/main/kotlin/com/faire/vendor/shipbob/ShipbobOnboardingService.kt` (`handleOauthCallback`)
- `shipping/src/main/kotlin/com/faire/vendor/shipbob/ShipbobProductRequestFactory.kt` (exact ShipBob fields & tester price logic)
- `shipping/src/main/kotlin/com/faire/fulfillment/services/FulfillmentProductService.kt`
- `shipping/src/main/kotlin/com/faire/fulfillment/persistence/DbFulfillmentProductVendorMatches.kt`
- `shipping/src/main/kotlin/com/faire/fulfillment/queries/FulfillmentProductVendorMatchesQueries.kt`
- `shipping/src/main/kotlin/com/faire/fulfillment/jobs/FulfillmentPushProductsJobHandler.kt`
- `shipping/src/main/kotlin/com/faire/fulfillment/services/FulfillmentInboundShipmentSubmitter.kt`

### Hop 2 Precedents (Hashing & Per-Brand Debouncing — Milestone 2)
- **Version-prefixed SHA-256 hashing:**
  - `backend/backend-brand-safety/src/main/kotlin/com/faire/brand/safety/SafetyKitPayloadFingerprinter.kt`
  - `core/core-secure-utils/src/main/kotlin/com/faire/common/ContentDigest.kt`
- **Per-brand `DebouncerJobHandler`:**
  - `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/faire/brand/product_match/TriggerBrandProductMatchingJobHandler.kt`
  - `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/faire/brand/sync/variant_import/TriggerBrandPosProductOptionImportJobHandler.kt`

---

## 5. Current Project Status & Milestone 1 Plan

### Existing Linear Tickets (Team `FBF`, Milestone 1 — All Updated to Latest Alignment)

| Ticket | Current Title | Dependencies | Scope Summary |
| --- | --- | --- | --- |
| **`FBF-345536`** (M1.1) | `[catalogs] Add generic per-brand async catalog republish flow via DirectEventPublisher` | None (blocks `FBF-345539`) | Generic fire-and-forget per-brand republish event/consumer + chunked replica fan-out job using `DirectEventPublisher` (modeled on `CatalogsDeleteBrandTranslationOverridesEventConsumer`). Share event shape with Kevin/Emily/Erick early. |
| **`FBF-345537`** (M1.2) | `[shipping][db] Add CRDB migrations for replica tables` | None (blocks `FBF-345538`) | Liquibase CRDB migrations + indexes for the 3 replica tables (`products`, `product_options`, `product_option_fulfillment_preferences`); no `initial_product_import_completed_at`. |
| **`FBF-345538`** (M1.3) | `[shipping] Add DbShippingProduct* replicated entities, FBF brand filter & event consumers` | Blocked by `FBF-345537` (blocks `FBF-345539`) | 3 `DbShippingProduct*` entities, `ShippingReplicatedTable` registration, cached `shouldConsume`, and `layout`-style `hasRelevantChanges`. |
| **`FBF-345539`** (M1.4) | `[shipping] Wire FBF onboarding republish trigger & throttled 240-brand seed Backfila` | Blocked by `FBF-345536`, `FBF-345538` (blocks `FBF-345540`) | In `ShipbobOnboardingService.handleOauthCallback`, invalidate FBF cache + emit generic republish trigger event; add rate-paced `shipping` Backfila emitting the same trigger for the ~240 existing FBF brands. |
| **`FBF-345540`** (M1.5) | `[shipping] Add replica-vs-listProducts parity comparison backfill` | Blocked by `FBF-345539` | 3-bucket diff verification (missing/extra/field-mismatches, especially product/option names & tester pricing) as M1 → M2 exit gate. |

### Recommended Parallel Worker Execution Order (Once Doc & Tickets Are Updated)
- **Wave 1 (Parallel, 2 independent PRs):**
  - Worker A (`FBF-345537` / M1.2): `shipping` CRDB Liquibase migrations for the 3 replica tables.
  - Worker B (`FBF-345536` / M1.1): `catalogs` generic per-brand async republish event + consumer + fan-out job (open Draft PR early for `#service-catalogs` shape review).
- **Wave 2:**
  - Worker C (`FBF-345538` / M1.3, stacked on M1.2): `DbShippingProduct*` entities, `ShippingReplicatedTable`, `shouldConsume` + `hasRelevantChanges` consumers, unit/integration tests.
- **Wave 3:**
  - Worker D (`FBF-345539` / M1.4, depends on M1.1 + M1.3): `ShipbobOnboardingService` trigger + throttled 240-brand `shipping` Backfila.
- **Wave 4:**
  - Worker E (`FBF-345540` / M1.5, stacked on M1.4): Replica-vs-`listProducts` parity comparison backfill + integration validation across the stack.

### Future Milestones (Not Yet Ticketed)
- **Milestone 2:** `fulfillment_product_vendor_sync_states` migration, `desired_hash` builder (excluding AI summarizer, preserving tester price exception, `prepack_recipe IS NULL` on match queries), `TriggerBrandProductSyncJobHandler` (`DebouncerJobHandler`), `SyncBrandProductsJob` (bounded `K` + `delayedPublish` + daily sweep), shadow/canary rollout.
- **Milestone 3:** Cut over production reads/pushes to replica, retire 4 legacy jobs, follow-on unlink retention cleanup.

---

## 6. Completed Alignment Updates & Remaining Sign-Offs

- **Done:** Linear tickets `FBF-345536` (M1.1), `FBF-345537` (M1.2), and `FBF-345539` (M1.4) updated to match the `#service-catalogs` alignment.
- **Pending review in Notion:** Localized Suggested Edits submitted for Section 0 (decisions table + Row 5 for 3.3.1), Section 2.2.1, Section 3.3 / 3.3.1, Sections 4.1–4.3 (renaming table to `fulfillment_product_vendor_sync_states` + dropping `initial_product_import_completed_at`), and Section 5 Milestones M1–M3.
- **Already in Notion doc:** `prepack_recipe IS NULL` filter requirement on `fulfillment_product_vendor_matches` and `(except for testers)` on USA wholesale price × `unitMultiplier`.

---

## 7. Standing Rules & Preferences (Persist to `/cursor/stores/self/preferences.md`)

- **Coordinator discipline (flat delegation):**
  - Never edit repo code directly from the coordinator thread; spawn 1 dedicated worker per PR/workstream.
  - Never nest sub-coordinators.
  - Keep steering minimal: at most 1 steer at a time per running worker; if a worker drifts twice, stop it and spawn a fresh worker with tighter scope.
- **Git & PR rules (`Faire/backend`):**
  - **Always branch from an up-to-date `green` branch** (`git checkout green && git pull --ff-only && git checkout -b <branch>`) for standalone PRs, or stack cleanly on the parent PR branch for stacked PRs.
  - **Always open PRs as Draft** unless Hanyu explicitly says otherwise.
  - **Never subscribe to PRs** unless Hanyu explicitly asks.
  - Run targeted module unit/integration tests before marking any PR ready for Hanyu's review.
- **External writes gate:**
  - Never post to Slack, edit Notion pages, update Linear issues, merge PRs, or trigger deployments without Hanyu's explicit confirmation first.
- **Faire Model Policy (mandatory on every spawned worker):**
  - Explicitly pass `model` on every worker (`CreateAgent` / subagent) — never rely on inheriting the coordinator's model:
    - **Tier 1** (lookups, code search/reads, running commands/tests, already-specified small edits): `claude-haiku-5-5-thinking-xhigh`
    - **Tier 2** (well-scoped engineering work: feature implementation, DB migrations, bug fixes, non-trivial tests): `gemini-4-neon-medium`
    - **Tier 3** (escalation ONLY after Tier 2 fails): `gemini-4-neon-high`
    - Never pick `claude-fable-*` unless Hanyu explicitly asks.
  - Include this exact line in every Cursor worker kickoff prompt:
    > `Model policy: set model on every subagent you start: tier 1 claude-haiku-5-5-thinking-xhigh, tier 2 gemini-4-neon-medium, tier 3 gemini-4-neon-high (if one isn't listed exactly, use the listed variant with the same name and effort); never claude-fable-* unless the user asks.`
