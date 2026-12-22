# Catalogs Service Boundary

> **This document describes the desired end-state of the Catalogs
> Service.** It declares what the service should own and what it should
> not own when the extraction is complete. The service today does not
> yet fully match this boundary.

## Purpose

The Catalogs Service manages Faire's sellable product catalog: products
and options, taxonomy types/attributes, category-tree product placement,
multi-region option pricing, inventory availability, listing quality,
pricing-parity enforcement, catalog localization, and brand-facing
catalog tooling (bulk edit, portal search index, web-catalog import
bridge, and change history).

Brand identity, durable product image hosting, retailer discovery
search, category navigation, orders, and external knowledge-graph
extraction remain owned elsewhere; Catalogs reads upstream data via RPC
or replication where needed.

## What Lives Here

### Products & Options

- **Products & Options** — Product and option create/update/lifecycle,
  variations, collections, prepacks, customizations, and delisting.
- **Option Pricing** — Multi-region product-option and tester prices.
- **Purchasability & Back-in-Stock** — Catalog-side purchasability
  signals and back-in-stock handling.
- **Bulk Product Editing** — Brand bulk catalog edit flows.
- **Product Option 3D Models** — Product-option 3D model generate,
  publish, and brand/retailer access (not durable image hosting).

### Taxonomy & Placement

- **Taxonomy Types & Attributes** — Taxonomy types and attributes used
  to classify products.
- **Category-Tree Product Placement** — Which products sit on which
  category-tree nodes (not ownership of the tree or navigation itself).
- **Category-Tree Brand Association** — Which brands are linked to which
  category-tree nodes (`DbCategoryTreeNodeBrand`; not ownership of the
  tree or navigation itself).

### Inventory

- **Inventory Units** — On-hand, committed, and available inventory for
  product options, including RPCs that other services use to adjust
  stock.

### Listing Quality & Pricing Parity

- **Listing Quality** — Listing-quality issues, scores, and content /
  hero-image recommendations for brand listings.
- **Pricing Parity** — MSRP/parity violation detection, appeals, and
  enforcement.
- **Product Attribute Coverage** — Brand-facing detection of missing key
  product attributes (such as GTIN/UPC, weight, dimensions, and country of
  origin) and prompts to complete them.

### Localization & History

- **Catalog Localization** — Translation and machine-translation of
  localizable catalog fields.
- **Product Change History** — Audit log of product and field changes.

### Brand Catalog Surfaces

- **Brand Product Search Index** — Brand-portal Elasticsearch index
  refresh for a brand's own products (not retailer discovery search).
- **Web Catalog Bridge** — Brand web-catalog crawl/import bridge into
  Faire catalog products.
- **Bulk Product Import & Export** — Brand-facing XLSX and CSV catalog
  upload and export: import runs, chunked row processing, run logs and
  overviews, export chunking, linesheet mapping, and the admin
  product-CSV import pipeline.

## What Does Not Live Here

The following are explicitly outside the Catalogs Service. Code and
data for these features belong to other services or domains.

### Brands & Media

- **Brand Identity & Accounts** — Owned by the Brands service.
  Catalogs holds a replicated brand cache for product APIs; it does
  not master brand identity.
- **Product Image Hosting** — Owned by image / media services.
  Catalogs masters product–image joins and may reference replicated
  image metadata; it does not own durable image storage.

### Category Navigation

- **Category Navigation** — Category-tree structure, taxonomy-type
  node mappings, navigation criteria, and taxonomy-value exclusions.
  Owned by the Category Tree Service. Catalogs holds replicas for
  helpers and masters only product–node and brand–node association.

### Discovery & Extraction

- **Retailer Product Discovery Search** — Owned by the Search service.
  Catalogs owns only the brand-facing catalog product index.
- **External Product Knowledge Graph** — Owned by the Knowledge Graph
  service. Catalogs owns the web-catalog import bridge into Faire
  products, not graph extraction or normalization.

### Commerce Adjacent

- **Orders & Checkout** — Owned by Orders / Carts. Those services may
  call Catalogs inventory RPCs; they do not own catalog inventory
  tables.
- **Shop / POS Catalog Sync** — Owned by shop-integration domains.
  Integrations create or update catalog products via Catalogs APIs;
  they do not master the catalog.

## Authoritative Data

The Catalogs Service is the source of truth for:

- Products, options, variations, collections, prepacks, and related
  catalog structure.
- Product-option and tester prices.
- Taxonomy types/attributes and category-tree product placement.
- Category-tree brand association (`DbCategoryTreeNodeBrand`).
- On-hand, committed, and available inventory units for product options.
- Listing-quality issues, scores, and recommendations.
- Pricing-parity violations, appeals, and enforcement state.
- Catalog field translations / localized catalog text.
- Product change-history records.
- Brand-portal product search index documents for catalog products.
- Web-catalog bridge import/job state for catalog ingest.
- Bulk product import runs, their logs and overviews, and bulk product
  export chunks.
- Product-CSV import jobs, their statuses, and their errors.
- Product-option 3D model records and generation/publish state.

Data owned by other services (brands, durable images, users, orders,
carts, category navigation) is accessed via RPC or replicated via
events; it is never mastered here.
