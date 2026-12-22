# Carts Service Boundary

> **This document describes the boundary of the Carts Service.** It
> declares what the service owns and what it does not own.

## Purpose

The Carts Service owns the retailer's shopping cart end-to-end: the
cart and brand-cart data model, cart items and their lifecycle, the
validation and pricing computations that decide whether a cart can be
checked out, and the surfaces (filters, context panel, nudges) that
render the cart back to the retailer.

It is the source of truth for cart, brand-cart, and cart-item state
and for the cart-scoped derivations (issues, totals, cart-level tax
details) that depend on them. Underlying retailer, brand, product,
order, address, and incentive data is replicated from origin services
and is never mastered here.

## What Lives Here

### Cart Data & Lifecycle

- **Carts & Brand Carts** — Retailer-level carts and the per-brand
  carts inside them, including active/inactive state and cart-retailer
  ownership.
- **Cart Items** — Add, update, remove, and quantity changes for items
  in a cart, including unlisted-product items.
- **Brand Cart Details** — Brand-cart-level metadata such as savings
  guides, collaboration state, and per-brand-cart computed details.
- **Brand Cart Collaboration & Review** — Collaborators, requested
  reviewers, review events, and resolution tickets for shared
  brand-cart review flows.

### Cart Validation & Issues

- **Cart Item Issues** — Detection, classification, and lifecycle of
  cart-item issues (out-of-stock, restricted, exclusivity, minimums,
  geo, preorder, etc.).
- **Issue Auto-Resolution** — Background resolution of stale or
  recoverable cart-item issues.
- **Cart Item Availability** — Per-item availability checks that feed
  issue detection and surfaces.
- **Brand & Category Restriction Application** — Cart-level enforcement
  of brand and category restrictions (data is replicated; enforcement
  lives here).

### Cart Pricing & Totals

- **Cart Totals** — Computation of brand-cart and cart totals,
  including item-level amounts and savings.
- **Cart-Level Tax Details** — Computation, refresh, and storage of
  per-cart-item tax details and the jobs that recompute them on
  product, brand, and address changes.
- **Carts Currency Conversion** — Cart-scoped currency conversion
  rates used for retailer-currency pricing.
- **Faire-Funded Guaranteed Shipping Application** — Cart-side
  application of the Faire-funded guaranteed-shipping benefit (the
  benefit definition itself is owned elsewhere).

### Cart Surfaces

- **Cart Filter Sections** — Filter aggregations, appliers, and
  renderers that power cart filtering UI.
- **Cart Context Panel** — The product-listing-quality and savings
  context panel rendered alongside the cart.
- **Cart Nudges** — Purchasability and abandoned-brand-cart nudges
  surfaced to retailers.
- **Cart Checkout Orchestration** — The cart-side handoff from cart
  state into the checkout/order flow, including pre-checkout
  validation of items.
- **Brand Invoice & Purchase-Order Carts** — Cart variants used for
  brand-invoice and purchase-order flows.
- **Cart Summary** — Aggregated cart and brand-cart summary for checkout,
  including the V2 summary APIs and validation used during cutover from
  monolith summary endpoints.
- **Faire Source Cart** — Faire Source–specific cart fetch, preview, and
  summary surfaces distinct from the core retailer cart.

### First-Year Value Classification

- **Brand First-Year Value Classification** — Cart-scoped
  classification of first-year value used to influence cart behavior
  and surfaces.

## What Does Not Live Here

The following are explicitly outside the Carts Service. Code and data
for these features belong to other services or domains.

### Identity & Access

- **Retailers, Stores, and Store Defaults** — Owned by the Retailers
  service. The Carts Service replicates retailer and store data for
  cart context.
- **Users, Accounts, and Sessions** — Owned by the Sessions service.
- **Brand Identity, Profile, and Accounts** — Owned by the Brands
  domain. Replicated into Carts.

### Catalog

- **Products, Product Options, and Localized Product Data** — Owned by
  the Catalogs service. Replicated into Carts for cart-item rendering
  and validation.
- **Product Customizations & Item Customizations** — Catalog-owned;
  replicated for cart use.
- **Product Listing Quality Recommendations** — Owned by the
  product-listing-quality domain. Carts replicates the recommendations
  it surfaces in the cart context panel.
- **Taxonomy Types/Attributes and Category-Tree Product Placement** —
  Catalog-owned; replicated.
- **Category Navigation** — Category trees, brand and taxonomy-type
  mappings, navigation criteria, and taxonomy-value exclusions are
  owned by the monolith; replicated into Carts where needed.

### Orders & Checkout

- **Orders & Order Items** — Owned by the Orders service. The Carts
  Service hands a validated cart to checkout; it does not own the
  resulting order.
- **Brand Invoices** — Owned by the Payments / Invoicing domain.
  Replicated into Carts for invoice-cart flows.

### Incentives & Promotions

- **Brand Promos & Promo Collections** — Owned by the Brand Promos
  domain. Replicated into Carts.
- **Promo Codes & Order Promo Codes** — Replicated for cart-level
  discount application.
- **Offers and Retailer Offers** — Owned by the Retailers / Offers
  domain (e.g. waived threshold, first-order incentive discount).
  Replicated for cart application.
- **Faire Direct Discount** — Owned by the CRM / Faire Direct domain.
  Carts applies the discount but does not own its definition or
  attribution.
- **Insider Membership & Free Shipping** — Owned by the Retailers
  service. Carts replicates membership and free-shipping state to
  apply Insider benefits.
- **Elevate Signup Discount** — Owned by the retailer-signup domain.

### Money Movement & Risk

- **Payments, Credit, and Net Terms** — Owned by the Payments service.
- **Fraud & Risk Assessment** — Owned by the
  [`risk` service](../risk/SERVICE_BOUNDARY.md).

### Shipping & Tax Definitions

- **Brand Shipping Zones, Packages, and Shipping Regions** — Owned by
  the Shipping domain.
- **Cart Shipping Cost Estimates** — Computed by the Shipping service.
  The Carts Service requests estimates from Shipping and displays
  them; it does not compute or master them.
- **Brokerage Fee Calculation** — Performed in the monolith. The Carts
  Service surfaces the result to the retailer; it does not compute or
  master brokerage fees.
- **Tax Details** — Owned by the monolith. The Carts Service
  replicates tax details and computes per-cart-item tax details
  derived from them.
- **Duties & Customs** — Cross-border duty rules are owned by the
  Shipping / Tax domain. Carts triggers refreshes and applies the
  results.

### Brand-Owned Concerns

- **Exclusivity Agreements** — Owned by the Brand Exclusivity domain.
  Replicated for cart-item validation.
- **Brand Restrictions, Restricted Geos, and Protected ZIP Codes** —
  Owned by the Brand domain. Replicated for cart-item validation.
- **Brand Customers, Brand Relationships, and Brand-Customer
  Blacklists** — Owned by the CRM service.
- **Brand Walkthroughs** — Owned by the Brand domain.

### Communications

- **Cart-Related Notifications & Emails** — Owned by comms-planner /
  CRM. The Carts Service emits events; it does not own delivery.

### Other

- **Addresses** — Owned by the Addresses service. Replicated for cart
  shipping and tax computations.
- **Recommendations** — Owned by the Recommendations service.
- **Fulfilled-by-Faire Inventory** — Owned by the Shipping service.
  Replicated for cart-item availability.

## Authoritative Data

The Carts Service is the source of truth for:

- Carts, brand carts, and cart items (state, lifecycle, ownership).
- Brand cart details and brand-cart-level computed metadata.
- Brand cart collaborators, requested reviewers, review events, and
  resolution tickets.
- Cart item issues, issue actions, and issue resolutions.
- Cart-level tax details derived per cart item.
- Cart product certifications surfaced on the cart.
- Cart-scoped currency conversion rates.
- Retailer Faire Source nudge dismissals (per-retailer dismissal state for
  Faire Source cart nudges).

Data owned by other services (retailers, brands, products, addresses,
orders, brand invoices, promos, promo codes, offers, memberships,
exclusivity, restrictions, tax details, shipping zones, brand
customers, FBF inventory) is accessed via RPC or replicated via
events; it is never mastered here.
