# Handoff

- **URL**: https://app.notion.com/p/43e2efb5c25a8038ae56de81b3ac5c8a?pvs=204
- **Path**: Teams / Engineering / Faire Scoping Docs / Product Replication to Shipping / Product Replication to Shipping Eng Design Doc
- **Last Edited**: 2026-12-22T18:16:04.173Z

---

Here is the result of "fetch" for the Page with URL https://app.notion.com/p/43e2efb5c25a8038ae56de81b3ac5c8a as of 2026-12-22T18:16:28.852Z:
<page url="https://app.notion.com/p/43e2efb5c25a8038ae56de81b3ac5c8a">
<ancestor-path>
<parent-page url="https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c" title="Product Replication to Shipping Eng Design Doc"/>
<ancestor-2-page url="https://app.notion.com/p/40e2efb5c25a80d5b179e7d36515ddd1" title="Product Replication to Shipping"/>
<ancestor-3-data-source url="collection://83bc87be-345f-42fd-9a1c-92a925eefb3b" name="Faire Scoping Docs"/>
<ancestor-4-database url="https://app.notion.com/p/4bd7bf8f167f4db49913fdefc6a8a3a1" title=""/>
<ancestor-5-page url="https://app.notion.com/p/4da91d6314cf4bb9b8b8b6da8a004fe8" title=""/>
<ancestor-6-page url="https://app.notion.com/p/8322043686a549808a349638d3767610" title=""/>
<ancestor-7-database url="https://app.notion.com/p/c4c7f27fe53645d6a257cc00ab56fdb6" title="Engineering"/>
<ancestor-8-page url="https://app.notion.com/p/b2c57e7c246c4331970a866a8ad8bad4" title="Teams"/>
</ancestor-path>
<properties>
{"title":"Handoff"}
</properties>
<iconMetadata>null</iconMetadata>
<content>
# <b>Key Links</b>

<p>
<b>Design Doc:</b> [Product Replication to Shipping](https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c) 
</p>

<ul>
<li>
<mention url="https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c#41b2efb5c25a800fb24bd261401bf5bd">5. Rollout & Milestones</mention> 
</li>
</ul>

<b>M1.1 Sketch:</b> [Named Filtered Event Backfill RPC](https://app.notion.com/p/4312efb5c25a80669745eee868634206)

<b>Linear Project:</b> [P-FBG-4377](https://linear.app/faire/project/product-replication-to-shipping-2bc32665674f)

<b>Already Merged (M1 Foundation):</b> [#334339](https://github.com/Faire/backend/pull/334339) (6 CRDB tables, [FBF-345537](https://linear.app/faire/issue/FBF-345537)), [#338482](https://github.com/Faire/backend/pull/338482) (ENABLE\_SHIPPING\_PRODUCT\_REPLICATION\_261202), [#338505](https://github.com/Faire/backend/pull/338505) (FbfBrandReplicationCache + Hibernate listener), [#338540](https://github.com/Faire/backend/pull/338540) (DbShippingProduct).

### <b>1. M1.1 (</b>[<b>FBF-345536</b>](https://linear.app/faire/issue/FBF-345536)<b> / </b>[<b>FBF-345606</b>](https://linear.app/faire/issue/FBF-345606)<b> / </b>[<b>FBF-345607</b>](https://linear.app/faire/issue/FBF-345607)<b>): 6 Draft PRs (Stack #339351)</b>

<b>Overview:</b> Adds a generic Backfila-backed <code>EventBackfill.StartNamedEntityBackfill</code> RPC (<code>backfila</code> / <code>core-events</code> / <code>misk-core</code>) plus 3 indexed brand-scoped filters in <code>catalogs</code> so <code>shipping</code> can trigger targeted, replica-read catalog event backfills for brand onboarding and seeding without broadcasting on global Kafka.

<p>
Design doc specifically for M1.1: 
</p>

<p>
<mention url="https://app.notion.com/p/4312efb5c25a80669745eee868634206#4312efb5c25a809e96c4ea069c504b60">5. Planned small PRs / Roadmap</mention> 
</p>

| <b>#</b> | <b>PR</b> | <b>Ticket</b> | <b>Scope</b> | <b>Status / Blocker</b> |
| --- | --- | --- | --- | --- |
| 1 | [#339344](https://github.com/Faire/backend/pull/339344) | FBF-345606 | backfila/client config-aware PK name | Draft |
| 2 | [#339350](https://github.com/Faire/backend/pull/339350) | FBF-345606 | core-events named filter registry + decoder | Draft |
| 3 | [#339354](https://github.com/Faire/backend/pull/339354) | FBF-345606 | TokenNamedPublishableEntityBackfill | Draft (stale) |
| 4 | [#339372](https://github.com/Faire/backend/pull/339372) | FBF-345606 | EventBackfill.StartNamedEntityBackfill RPC | Draft (stale) |
| 5 | [#339377](https://github.com/Faire/backend/pull/339377) | FBF-345607 | catalogs idx\_brand\_token\_\_product\_option\_token | Draft (stale) |
| 6 | [#339384](https://github.com/Faire/backend/pull/339384) | FBF-345607 | catalogs 3 brand filters + params proto | Draft (stale, <b>conflict</b>) |

<b>Next steps:</b>

Rebase stack bottom-up onto origin/green (resolve conflicts on #339350, #339384), remove stale, mark Ready for Review.

Get backfila / core-events / misk-core reviews (#339344–#339372) and catalogs reviews (#339377–#339384).

Deploy catalogs migration (#339377) + RPC (#339372, #339384) before running M1.4.

### <b>2. M1.3 (</b>[<b>FBF-345538</b>](https://linear.app/faire/issue/FBF-345538)<b>): 9 Ready PRs (Stack #343645)</b>

<b>Overview:</b> Adds the remaining 5 CRDB replica entities and 3 batch event consumers in <code>shipping</code> to mirror FBF brands' products, options, wholesale prices, variations, fulfillment preferences, and barcodes locally

<table header-row="true">
<colgroup>
<col />
<col />
<col width="255" />
<col />
</colgroup>
<tr>
<td>
<b>#</b>
</td>
<td>
<b>PR</b>
</td>
<td>
<b>Scope</b>
</td>
<td>
<b>Status / Blocker</b>
</td>
</tr>
<tr>
<td>
1
</td>
<td>
[#342816](https://github.com/Faire/backend/pull/342816)
</td>
<td>
DbShippingProductOptionPrice Entity Class
</td>
<td>
needs shipping owner, <mention url="user://3a4d872b-594c-8105-b2ad-00026d562e61/ben.cassell@faire.com">Benjamin Cassell</mention>  and/or <mention url="user://2f64e056-e3ea-42cd-9190-71cf477c12f5/chinmaya.nathany@faire.com">Chinmaya Nathany</mention>  to approve
</td>
</tr>
<tr>
<td>
2
</td>
<td>
[#342846](https://github.com/Faire/backend/pull/342846)
</td>
<td>
DbShippingProductOptionVariation Entity Class
</td>
<td>
\^ same as above
</td>
</tr>
<tr>
<td>
3
</td>
<td>
[#342532](https://github.com/Faire/backend/pull/342532)
</td>
<td>
DbShippingProductOption Entity Class
</td>
<td>
\^ same as above
</td>
</tr>
<tr>
<td>
4
</td>
<td>
[#342546](https://github.com/Faire/backend/pull/342546)
</td>
<td>
FulfillmentPreferences + Barcode entity classes
</td>
<td>
\^ same as above
</td>
</tr>
<tr>
<td>
5
</td>
<td>
[#338548](https://github.com/Faire/backend/pull/338548)
</td>
<td>
Product consumer
</td>
<td>
\^ same as above
</td>
</tr>
<tr>
<td>
6
</td>
<td>
[#343539](https://github.com/Faire/backend/pull/343539)
</td>
<td>
ProductOption consumer (parent)
</td>
<td>
\^ same as above
</td>
</tr>
<tr>
<td>
7
</td>
<td>
[#343551](https://github.com/Faire/backend/pull/343551)
</td>
<td>
ProductOption consumer (prices)
</td>
<td>
\^ same as above
</td>
</tr>
<tr>
<td>
8
</td>
<td>
[#343570](https://github.com/Faire/backend/pull/343570)
</td>
<td>
ProductOption consumer (variations)
</td>
<td>
\^ same as above
</td>
</tr>
<tr>
<td>
9
</td>
<td>
[#334352](https://github.com/Faire/backend/pull/334352)
</td>
<td>
FulfillmentPreferences consumer (barcodes)
</td>
<td>
\^ same as above
</td>
</tr>
</table>

<b>Next steps:</b>

Ramp ENABLE\_SHIPPING\_PRODUCT\_REPLICATION\_261202 (staging → canary → 100% prod); watch consumer lag/DLQs & CRDB writes. Upgrade all 3 consumers to CRITICAL (Datadog SLO 160015409) before M2.

### <b>3. M1.4 & M1.5</b>

[<b>FBF-345539</b>](https://linear.app/faire/issue/FBF-345539)<b> (M1.4):</b> From ShipbobOnboardingService.handleOauthCallback, publish a <b>post-commit async job</b> calling StartNamedEntityBackfill for BRAND\_NON\_DELETED\_PRODUCTS, BRAND\_PRODUCT\_OPTIONS, and BRAND\_FULFILLMENT\_PREFERENCES with excludedConsumerNames (exclude legacy ShipBob push consumers). Cache invalidation is already automatic (#338505).

<b>M1.4 Seed Backfila:</b> Batch \~20 active linked brands per RPC (\~12 runs/table until [FBF-345605](https://linear.app/faire/issue/FBF-345605)). No FK constraints exist across the 6 CRDB tables, so all 3 backfills can run in parallel.

[<b>FBF-345540</b>](https://linear.app/faire/issue/FBF-345540)<b> (M1.5):</b> Parity Backfila comparing all 6 CRDB tables (Country.USA wholesale price + tester exception, ordering ASC variations/barcodes, excluding case\_measurements) vs listProducts → exit gate for M2.

### <b>4. M2 & M3 Roadmap (</b>[<b>P-FBG-4377</b>](https://linear.app/faire/project/product-replication-to-shipping-2bc32665674f)<b>)</b>

<b>M2 overview:</b> Builds Hop 2 event-driven vendor sync on top of the 6-table local CRDB mirror—adding <code>fulfillment_product_vendor_sync_states</code>, a SHA-256 desired-state hasher, and a 15m per-brand <code>DebouncerJobHandler</code> + <code>SyncBrandProductsJob</code> to replace the 4 legacy ShipBob push/deactivation jobs.

<b>M3 overview:</b> Migrates remaining <code>CatalogsServiceClient.listProducts</code> callers in <code>shipping</code> (inventory/prepack sync, order push, inbound submit) onto the local CRDB replica, decides the <code>case_measurements</code> path, and removes legacy fallback code.

<p>
Please see more details at <mention url="https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c#41b2efb5c25a800fb24bd261401bf5bd">5. Rollout & Milestones</mention> 
</p>

| <b>Ticket</b> | <b>Milestone</b> | <b>Summary</b> | <b>Blocked By</b> |
| --- | --- | --- | --- |
| [FBF-345649](https://linear.app/faire/issue/FBF-345649/m21-shippingdb-add-crdb-migration-and-entity-for-fulfillment-product) | M2 | fulfillment\_product\_vendor\_sync\_states CRDB migration + entity | FBF-345540 |
| [FBF-345650](https://linear.app/faire/issue/FBF-345650/m22-shipping-build-6-table-fulfillmentproductfulfillmentitem-mapper) | M2 | 6-table FulfillmentItem mapper, SHA-256 hasher, create-path fixes | FBF-345649, FBF-345538 |
| [FBF-345651](https://linear.app/faire/issue/FBF-345651/m23-shipping-wire-per-brand-triggerbrandproductsyncjobhandler) | M2 | 15m per-brand DebouncerJobHandler + upgrade consumers to CRITICAL | FBF-345650 |
| [FBF-345652](https://linear.app/faire/issue/FBF-345652/m24-shipping-implement-syncbrandproductsjob-hash-diff-shadow-cutover) | M2 | SyncBrandProductsJob (hash diff, shadow/cutover, daily sweep, inbound enqueue) | FBF-345651 |
| [FBF-345653](https://linear.app/faire/issue/FBF-345653/m25-shippingcleanup-no-op-and-delete-the-4-retired-shipbob) | M2 | No-op (14d drain) and delete 4 retired ShipBob push/deactivation jobs | FBF-345652 |
| [FBF-345654](https://linear.app/faire/issue/FBF-345654/m31-shipping-switch-background-sync-jobs-to-read-local-replica-and) | M3 | Switch background sync jobs to local replica + decide case\_measurements path | FBF-345652 |
| [FBF-345655](https://linear.app/faire/issue/FBF-345655/m32-shipping-switch-order-push-brand-lookup-and-inbound-submit-checks) | M3 | Switch order-push & inbound reads to replica, remove listProducts fallback | FBF-345654, FBF-345653 |
</content>
</page>
