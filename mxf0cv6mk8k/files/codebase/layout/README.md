# Layout Service

## Overview

The Layout Service is a core microservice responsible for composing and serving dynamic, personalized layouts across
Faire's retail ecosystem. It handles server-driven UI (SDUI) generation, page composition, and component rendering
for various pages including homepage, search results, product pages, brand pages, and category navigation.

## Inspire Code Placement

Put new Inspire code in the service that owns it. A change to a shared module the monolith loads can trigger a
monolith build and deploy even when the code is only used by Layout, Search, or the apps.

1. Put client-only and service-only settings in the owning service's settings module: `layout-settings`,
   `search-settings`, or a settings package under `retailers/src`. Do not add them to `backend-*-settings`,
   `core-*-settings`, or `layout-migrating-settings`.
2. Put Search-only settings in `search-settings`, not `core-search-settings`.
3. Give each new RPC its own service proto file (for example, `search_brand_recommendations_service.proto`).
   Do not add new RPCs to a proto the monolith's clients already depend on, such as `search_service.proto`.
4. Put service-specific helper logic in the service that uses it, for example in `layout/src` or
   `search/src`, not in `core-*`, `search-client`, or `layout-migrating`. Search RPC wrappers are client
   code and belong in `search-client`.
5. Before adding code to a shared module, check whether the monolith depends on it. Substitute the module's
   Bazel target for `module` below. If the query prints the monolith target, keep service-specific logic in
   the owning service and use a separate target for any Search RPC wrapper the monolith does not use.

   ```sh
   monolith=//backend/src/main/kotlin:backend
   module=//core/core-search/core-search-settings/src/main/kotlin:core_search_settings
   bazel query "rdeps($monolith, $module) intersect $monolith"
   ```

Review against the [Inspire PR checklist](../.agents/skills/inspire-feed-review/SKILL.md#code-placement).

## Service Boundaries

### What This Service Owns

The Layout Service is responsible for:

1. **Page Composition**

   - Homepage personalization with multiple templates
   - Product detail pages (MiniShop, Explore, Preorder layouts)
   - Brand landing pages with product carousels
   - Category navigation pages with filtering
   - Discover/explore pages
   - Search results pages
   - Reorder hub interface
   - Trend detail pages

2. **Layout Compilation & Rendering**

   - Core compilation engine using producer graphs
   - Asynchronous component graph execution
   - Data enrichment pipeline for layout elements
   - Server-driven UI (SDUI) view layout generation
   - Pluggable recommender system for layout components

3. **Product & Brand Tiles**

   - Lean product tile generation with pricing, options, badges
   - Brand information cards with review counts
   - Tile decoration (badges, promotions, pricing)
   - Product variant selection and inventory availability

4. **Search & Discovery**

   - Search typeahead with query suggestions
   - Brand suggestions and trending searches
   - Faceted search filters
   - Related query suggestions
   - Empty page content generation

5. **Recommendations & Personalization**

   - ML-based product recommendations integration
   - Internal LightFM recommendation engine
   - Ranking systems for various page types
   - Starter picks with low minimums

6. **Retail-Specific Features**

   - Zip code-based product exclusivity enforcement
   - Brand/product restrictions by retailer
   - Shop preferences and personalization
   - First order incentives
   - Opening order discounts
   - Point-of-sale (POS) integration
   - Apparel-specific features

7. **Promotional Features**

   - Brand promotions and promo collections
   - Faire Direct benefits
   - Free shipping cost predictions
   - Promotional event catalogs
   - Volume-based discount calculations

8. **Content & SEO**

   - SEO metadata generation (meta tags, canonical URLs)
   - Structured data for search engines
   - SEO-optimized layouts
   - Category tree integration

9. **Analytics & Tracking**
   - Product tile impression tracking
   - User engagement events publishing
   - Layout element refresh tracking

### What This Service Does NOT Own

- Search logic and indexing (owned by `search` service)
- ML recommendation algorithms (owned by `inference` service)
- Product data (owned by product services)
- Brand data (owned by brand services)
- Retailer data (owned by retailers service)
- Order management (owned by orders service)
- Image storage and processing (owned by image services)

## Key Dependencies

### Core Services

- `core-layout` / `core-layout-api` - Layout protocol definitions
- `core-products` - Product data
- `core-retailers` - Retailer data
- `core-brands` - Brand data
- `core-categories` - Category taxonomy
- `core-search` - Search integration
- `core-recommendations` - ML recommendations

### External Services

- **Search Service** - Search queries and filters
- **Retailers Service** - Retailer information
- **Inference Service** - ML model predictions
- **Messenger Service** - Messaging integrations

### Feature Integrations

- `core-offer` - Promotion management
- `core-badges` - Badge rendering
- `core-images` - Image optimization
- `core-impressions` - Impression tracking
- `core-insider` - Insider brand features
- `core-preorder` - Pre-order product handling
- `core-reviews` - Product reviews
- `core-restricted-products` - Geographic restrictions
- `core-fbf` - Fulfilled by Faire
- `core-pos` - Point of sale
- `core-seo` - SEO utilities
- `events` - Event publishing

## Homepage Templates

The service supports multiple homepage templates:

- `IMPROVED_RELEVANCE` - ML-powered personalized homepage
- `FEATURED_PROMOTIONAL` - Promotional content focus
- `LIFECYCLE_PROMOTIONAL` - Lifecycle-based promotions
- `MOBILE_ONLY` - Mobile-optimized layout

## Product Page Templates

- `MINISHOP` - Compact product view
- `EXPLORE` - Rich exploration experience
- `PREORDER` - Pre-order specific layout

## Product Areas

The service spans multiple product areas:

- **LAYOUT_SERVICE** (primary)
- **LOGGED_IN_HOMEPAGE**
- **TRENDS**
- **CATEGORY_PAGE_RECOMMENDATIONS**
- **PRODUCT_PAGE**
- **SEARCH**

## Architecture Patterns

**Producer Graph Pattern** - Async, DAG-based component composition for parallel execution

**Recommender System** - Pluggable recommender interface for layout components

**Template-Based Configuration** - Layout templates drive composition logic

**Enrichment Pipeline** - Multi-stage data population

**Caching Strategy** - Multi-layer caching: DynamoDB, WireCache, Redis

**Dependency Injection** - Extensive use of Guice for service wiring

**Settings Framework** - Feature toggles, experiments, and configurations

**Hybrid RPC/HTTP** - Both gRPC and HTTP endpoints for different consumers

## Performance Characteristics

- Uses thread pools for async layout compilation (configurable size)
- Implements aggressive caching at multiple layers
- Supports parallel component fetching via producer graphs
- Optimized for low-latency page rendering
- Session mode: READ_ONLY_VIA_JWT for stateless scaling

## Client Library

The `layout-client` module provides gRPC clients for other services to request layout composition and tile generation.
