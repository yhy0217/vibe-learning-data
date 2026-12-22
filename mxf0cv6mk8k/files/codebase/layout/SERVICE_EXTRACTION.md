<!-- service-extraction-config
service-root: layout
monolith-modules:
  - backend/backend-layout
-->

# Layout Service Extraction — Current State

> **Target state:** [`SERVICE_BOUNDARY.md`](./SERVICE_BOUNDARY.md)
>
> **Hub:** [Layout Service Hub](https://www.notion.so/faire/Layout-Service-Hub-6490da50186f41b6b35bc000c2fffe46)
>
> **Execution plan:** [Layout Service Extraction Execution Plan](https://www.notion.so/faire/Layout-Service-Extraction-Execution-Plan-bcb85369305d4560896bc8fe328315e9)
>
> **Design doc:** [Layout Service Extraction — Original Design Doc](https://docs.google.com/document/d/16uAPewGLd6VS1z4kyP8t69GT3YZJ9017S72ilBHSSMc/edit)

This document tracks the current state of the Layout Service extraction.
It describes what lives in the service today, what still lives in the
monolith, and which Discovery surfaces are migrated vs in flight.

For what the service _should_ own long-term, see
[`SERVICE_BOUNDARY.md`](./SERVICE_BOUNDARY.md).

## Summary

The Layout Service runs as a standalone Discovery microservice with
`layout-migrating` shared with the monolith during cutover. Core surfaces
including search, brand page, PDP, discover, and trends are fully migrated.
Remaining work is concentrated on homepage carousels (`/home`), homepage and
category-page layout generation, category/browse cutover, logged-out/acquisition
surfaces,
and smaller ancillary pages still on monolith-first paths.

## What Lives in the Service Today

### Features

<!-- BEGIN auto-generated: features -->

- **AEO & discover content (migrating surface)** — AEO content-module and
  discover-page AI content endpoints.

  _Modules in the service:_ `layout`.

  _Migration status:_ In flight. Presentation endpoints in Layout during
  acquisition SEO migration.

- **Brand page** — Brand-page layout, category navigation, and search
  suggestions within brand context.

  _Modules in the service:_ `layout`.

  _Migration status:_ Migrated.

- **Bulk tile APIs** — On-demand bulk product-tile and brand-tile hydration.

  _Modules in the service:_ `layout`.

  _Migration status:_ Migrated.

- **CatNav / hub product grid & filters** — Hub and category-navigation
  product grids, filter panels, and related component APIs.

  _Modules in the service:_ `layout`.

  _Migration status:_ Migrated. `/api/v3/layout/filtered-components` and
  `/filters` run in Layout with shadow-read comparison to the monolith.

- **Category & browse page** — Category-page, browse, and browse-page placement
  APIs.

  _Modules in the service:_ `layout`.

  _Migration status:_ In flight. Shadow reads to Layout for browse/category
  paths; monolith still owns much recommender logic.

- **Discover page** — Discover-page layout and filtered-section APIs.

  _Modules in the service:_ `layout`.

  _Migration status:_ Migrated.

- **Faire Source shop** — Faire Source shop view-layout, grids, and filters.

  _Modules in the service:_ `layout`.

  _Migration status:_ Partially in service.

- **Find similar** — Find-similar layout and view-layout APIs.

  _Modules in the service:_ `layout`.

  _Migration status:_ Partially in service.

- **Flash sales** — Flash-sales view-layout, filtered-components, and filters.

  _Modules in the service:_ `layout`.

  _Migration status:_ Partially in service.

- **Homepage & category page layout generation pipeline** — Layout calculator
  jobs, queues, and backfills that precompute layout components for the
  homepage and category page.

  _Modules in the service:_ `layout`.

  _Migration status:_ In flight. Calculator workers still largely on monolith
  (Milestone 3).

- **Homepage carousels** — `/api/v3/layout/home` homepage carousel layout API.

  _Modules in the service:_ `layout`.

  _Migration status:_ In flight.

- **Homepage home-components** — `/api/v3/layout/home-components` feed layout API.

  _Modules in the service:_ `layout`.

  _Migration status:_ Migrated.

- **Logged-out & acquisition (migrating surface)** — Logged-out homepage,
  category, store-type, related-search, and search-product-tile APIs.

  _Modules in the service:_ `layout`.

  _Migration status:_ In flight (Milestone 2 — acquisition / logged-out).

- **Migrating** — Settings (feature flags, shadow-read and migration toggles)
  for layout-migrating.

  _Modules in the service:_ `layout-migrating-settings`.

- **Migrating Brand Page** — Brand-page header, promo, video, and credit seam
  interfaces staged for shared use by Layout and the monolith during cutover.

  _Modules in the service:_ `layout-migrating-brand-page`.

- **Migrating PDP** — Product-detail-page producers, badges, suggested-orders
  sections, and related settings staged during monolith cutover.

  _Modules in the service:_ `layout-migrating-pdp`, `layout-migrating-pdp-settings`.

- **Product page (PDP)** — Product-page layout and more-from-brand carousels.

  _Modules in the service:_ `layout`, `layout-migrating-pdp`, `layout-migrating-pdp-settings`.

  _Migration status:_ Migrated.

- **Reorder hub** — Reorder-hub view-layout, filtered-components, and filters.

  _Modules in the service:_ `layout`.

  _Migration status:_ Partially in service.

- **Search page** — Search-page layout, product grids, filters, refinements,
  and view-layout endpoints.

  _Modules in the service:_ `layout`.

  _Migration status:_ Migrated.

- **See more** — See-more carousel API.

  _Modules in the service:_ `layout`.

  _Migration status:_ In flight. Shadow-read path to Layout for see-more.

- **SEO metadata (migrating surface)** — Product, brand, search, category, and
  other layout-served SEO metadata endpoints.

  _Modules in the service:_ `layout`.

  _Migration status:_ In flight. Endpoints run in Layout; not core Layout
  boundary scope.

- **Tile enrichment** — Product and brand tile producers, replication for
  enrichment data, and WireCache/Redis caching for localized tiles.

  _Modules in the service:_ `layout`.

  _Migration status:_ Migrated. Enrichment runs in Layout from Milestone 1.

- **Trends & Faire Forecast** — Trend detail layouts, trend stats, and admin
  trends/forecast APIs.

  _Modules in the service:_ `layout`.

  _Migration status:_ Migrated.

<!-- END auto-generated: features -->

### Service Infrastructure

<!-- BEGIN auto-generated: service-infrastructure -->

- `layout-client` — Strongly-typed RPC client for other services to call
  into Layout.
- `layout-migrating` — Shared staging module for recommenders, page templates,
  composers, and enrichment used by Layout and `backend-layout` during
  extraction.
- `layout-settings` — Settings (feature flags, configuration) for layout.

<!-- END auto-generated: service-infrastructure -->

## Surface Migration Status

### Migrated to Layout Service

- **Tile enrichment** — Product/brand tile producers, replication, caches.
- **CatNav / hub product grid & filters** — Grid and filter APIs with shadow
  reads.
- **Bulk tile APIs** — Bulk product-tile and brand-tile endpoints.
- **Search page** — Full search-page layout serving in Layout.
- **Brand page** — Brand-page layout and carousels in Layout.
- **Product page (PDP)** — Product-page layout and carousels in Layout.
- **Discover page** — Discover-page layout in Layout.
- **Trends & Faire Forecast** — Trend layouts, stats, and admin APIs in Layout.
- **Homepage home-components** — `/api/v3/layout/home-components` in Layout.
- **Logged-out homepage bestsellers** — Layout owns both carousel generation
  and serving at `/api/v3/layout/logged-out/homepage`.
- **Browse tab** — `/api/v3/layout/browse-tab` compiles Browse tab SDUI in Layout.

### In flight

- **Homepage carousels** — `/api/v3/layout/home` carousel layout still cutting
  over to Layout.
- **Homepage & category page layout generation pipeline** — Calculator jobs,
  queues, and workers for homepage and category page still largely on monolith
  (Milestone 3).
- **Category & browse page** — APIs and shadow reads in progress (Milestone 2).
- **Logged-out & acquisition** — Remaining logged-out layout APIs (Milestone 2).
- **SEO metadata** — Metadata endpoints in Layout during acquisition migration.
- **AEO & discover content** — Content-module endpoints during acquisition
  migration.
- **Faire Source, flash sales, find similar, reorder hub, see more** —
  Endpoints in Layout; per-surface consolidation/DNH cutover ongoing.

### Still primarily in the monolith

- **Legacy `LayoutApiV3` routing** — Monolith-first paths for surfaces not yet
  switched.
- **Duplicated recommenders** — Many composers/recommenders only wired in
  `backend-layout`, with partial copies in `layout-migrating`.

## What Still Lives in the Monolith

Most remaining layout code lives under `backend/backend-layout` (with
`backend-layout-api`, `backend-layout-compiler`, and
`backend-layout-settings`). See **Surface Migration Status** above for
per-surface detail. Cross-cutting monolith-only pieces include legacy layout
routing and homepage/category-page layout-generation workers not yet moved to
Layout.

## Cross-Service Interactions

- **Search** — Primary downstream for product/brand retrieval on grid and
  filter flows (gRPC from Layout).
- **Monolith (`backend-layout`)** — Parallel path during extraction; shadow
  reads compare monolith vs Layout responses.
- **Inference** — Ranking and recommendation scores consumed by layout
  recommenders.
- **Retailers** — RPC for Insider-related retailer information used in tiles
  and layout presentation.
- **DynamoDB** — Layout component storage.
- **Redis / WireCache** — Product, brand, and product-option caching for tile
  enrichment.
- **Events** — Replication consumers for layout-owned DB projections.

Per-surface blockers and sequencing live in the
[execution plan](https://www.notion.so/faire/Layout-Service-Extraction-Execution-Plan-bcb85369305d4560896bc8fe328315e9).

Slack: [#service-layout](https://faire.enterprise.slack.com/archives/C07SWQ1GLGK),
[#f-layout-service-extraction](https://faire.slack.com/archives/C07E680D7N0),
[#f-layout-multiregion](https://faire.slack.com/archives/C08M4NXM48Y).
