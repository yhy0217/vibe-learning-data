# Layout Service Boundary

> **This document describes the desired end-state of the Layout Service.** It
> declares what the service should own when the extraction is complete. The
> service today does not yet fully match this boundary; in-flight migration
> status lives in [`SERVICE_EXTRACTION.md`](./SERVICE_EXTRACTION.md).
>
> **Reference:** [Layout Service Hub][1] ·
> [Layout Service Boundaries — TL;DR][2] ·
> [Layout Service Extraction — Original Design Doc][3]

[1]: https://www.notion.so/faire/Layout-Service-Hub-6490da50186f41b6b35bc000c2fffe46
[2]: https://www.notion.so/faire/Layout-Service-Boundaries-TL-DR-3492efb5c25a80df82a7f9e2880799a6
[3]: https://docs.google.com/document/d/16uAPewGLd6VS1z4kyP8t69GT3YZJ9017S72ilBHSSMc/edit

## Purpose

The Layout Service is a **presentation and orchestration** service. It owns
the endpoints that tell clients what to render on a page: the layout-based
page structure (sections and components) and the component data that powers
those sections on pages whose layout is served by Layout. It fans out to
upstream domain services, assembles renderable SDUI responses, and applies
presentation-layer enrichment.

**Default rule:** Layout is not the home for domain truth or reusable
cross-domain business logic.

## What Lives Here

### Page Layout Endpoints

- **Layout page APIs** — Endpoints that return the structured sections +
  components tree for layout-based Discovery surfaces (homepage, category
  navigation, search, brand page, product detail page, discover, reorder hub,
  flash sales, Faire Source, and related surfaces). For category navigation,
  Layout owns only side nav, mobile browse menu, and category pages — see
  "What Does Not Live Here" below for dropdown and top nav.
- **Component data endpoints for Layout-powered pages** — Endpoints that
  exist because a Layout section or component needs them (lazy loading,
  pagination, refresh, expand), such as filtered-component and filter APIs.
- **Trends & Faire Forecast** — Trend detail layouts, trend stats, and
  editorial Faire Forecast presentation surfaces served by Layout.

### Brand Page Header

- **Brand View Header** — Brand page header customization (banner, profile
  image, and brand color) rendered at the top of the brand page.

### Orchestration & Response Assembly

- **Layout compilation** — Producer-graph-based layout fetch, consolidation,
  and adjustment for pages that use the layout component lifecycle.
- **Page composition** — Template selection and SDUI view-layout generation
  for supported page types.
- **Orchestration** — Fan-out to upstream services and assembly of a single
  client-ready response per request.

### Presentation-Layer Enrichment

- **Tile enrichment** — Product and brand tile hydration (pricing, badges,
  images, tracking metadata) via producer-based enrichment pipelines.
- **Presentation adapters** — Converting upstream tokens and identifiers into
  client-ready shapes; field merging, formatting, and impression logging tied
  to layout rendering.
- **Layout-local recommenders** — Lightweight, layout-specific recommender
  logic tightly coupled to how a section or component is rendered, plus thin
  service implementations (DataLoaders or abstract recommender services) that
  fetch, adapt, and compose data for Layout use cases only.

### Layout Generation Pipeline

- **Precomputed layouts** — Layout calculator jobs, queues, and backfills for
  the **homepage** and **category page**, which depend on asynchronously
  generated layout components.
- **Layout component storage** — Read/write access to layout component records
  used for serving and comparing precomputed layouts.

## What Does Not Live Here

### Navigation Surfaces Owned by CTS

- **Dropdown & top navigation** — Layout owns side nav, mobile browse menu, and
  category pages, along with its own replica of the tree for those surfaces.
  Dropdown and top navigation do not meet the requirements for layout service
  as they are not page specific and do not need an orchestration layer.

## Authoritative Data

The Layout Service is the source of truth for:

- Layout component records and layout-component refresh metadata used to serve
  precomputed layouts on the homepage and category page.
- Layout-owned persistence written for tile enrichment and layout serving
  (replicated product/brand projections and layout-specific tables scoped to
  this service).
- Trends and Faire Forecast editorial records (trend definitions, editions,
  and related presentation data managed through Layout).
- Brand view header customization data.

Product, brand, retailer, order, and search data is **replicated or fetched**
from origin services for read use in composition and enrichment; it is not
mastered here. When choosing RPC vs replication, follow the service's
[data replication guidelines](https://docs.google.com/document/d/1PCo7QURNmNEvtvQKZ5c1zxcVK7eL4J1CsWoCg9KwVlY/edit)
and keep non-layout business logic within per-surface limits defined in the
boundaries TL;DR.
