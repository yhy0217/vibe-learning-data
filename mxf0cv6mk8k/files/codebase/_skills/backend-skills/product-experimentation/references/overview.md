# Product Experimentation — Overview

## End-to-End Flow

```text
Retailer visits a product surface
  │
  ├─ ListingQualitySuggestionFetcher.getSuggestions()
  │   → Fetches pre-computed suggestions (candidate images, transformation, descriptions)
  │   → Returns Map<ProductToken, ProductContentSuggestion>
  │
  ├─ Which assignment path?
  │   │
  │   ├─ Client-side assignment (search, brand page, PDP, product tiles)
  │   │   → getAllExperiments()  — read-only, no assignment recorded
  │   │   → PDP and tile applicability producers turn ProductContentSuggestion
  │   │     into ApplicableProductContentSuggestion via
  │   │     ProductContentSuggestion.filter (PDP passes current plaintext
  │   │     and hero; tiles pass null plaintext, which drops markdown, plus
  │   │     currentImage/toVertical/isVerticalInCatNav from existing graph
  │   │     producers when present), then
  │   │     assign-on-view and decoration share that result
  │   │   → Client(Frontend, Mobile) records assignment via settingsToAssignOnView
  │   │     when the product tile comes into the retailer's viewport
  │   │
  │   ├─ Server-side assignment (orders, help center, retailer insights)
  │   │   → assignAndGetAllExperiments()  — records assignment server-side
  │   │
  │   └─ Skip assignment (carts, invoices), when the retailer impression on product is not guranteed
  │       → getAllExperiments()  — read-only, no assignment recorded
  │
  └─ ProductExperimentationDecorator.applySuggestions()
      → Filters suggestions by enabled experiments
      → Selects the best image (swap or focus-only)
      → Applies crop hints based on model version
      → Returns the final Image to render
```

## Key Concepts

### Suggestion (Product-Level Information)

A suggestion is pre-computed alternative content for a product — a different hero image (HIS), a crop/transform of the current image (FOCUS), or a reformatted description. Each suggestion is tagged with a `ModelVersion` that identifies which model produced it.

Suggestions are **product-level data** — they exist independently of any retailer. The suggestion pipeline computes candidates offline and stores them so they can be fetched at display time by `ListingQualitySuggestionFetcher`.

→ Detailed documentation: [suggestion.md](suggestion.md)

### Experimentation (Retailer-Level Information)

Experimentation controls which suggestions are active for a given retailer. Each experiment is an `ExperimentSetting` that buckets retailers via `RetailerTokenOrLoggedOutSessionToken`. Settings are mapped to `ModelVersion` values — when a retailer is bucketed into an experiment, the corresponding model version's suggestions become active.

`ListingQualityProductExperimentation` is the central orchestrator. It maintains nine maps from settings to model versions (HIS, FOCUS, non-hero FOCUS, description, description replacement, PDP sections, title, image replacement, enriched images) and provides two methods: `getAllExperiments()` for read-only checks and `assignAndGetAllExperiments()` for recording assignment. See [experimentation.md](experimentation.md) for the full map table.

→ Detailed documentation: [experimentation.md](experimentation.md)

### Decoration — Combining Suggestions with Experiments

Decoration is where suggestions and experiment assignments come together. Decorators are thin, surface-specific adapters that extract data from the surface's business entity, delegate to shared logic, and write back the result. See [decoration.md](decoration.md) for the full pattern.

`ProductExperimentationDecorator` implementations take the retailer's `ExperimentationStatus` and the product's `ProductContentSuggestion`, then apply the appropriate content changes:

1. Filter suggestions to only those matching enabled experiments
2. Select the result image — swap (HIS), crop-only (FOCUS), or fallback to original
3. Apply focus crop hints if FOCUS is available and enabled.

Every product surface uses the decorator pattern — there are multiple implementations covering PDP, carts, orders, invoices, layout tiles, retailer insights, help center, and product-based collections.

→ Detailed documentation: [decoration.md](decoration.md)

## Architecture

```mermaid
graph TD
    subgraph core_plq ["core-product-listing-quality"]
        Experimentation["ListingQualityProductExperimentation"]
        SuggestionFetcher["ListingQualitySuggestionFetcher"]
        Decorator["ProductExperimentationDecorator (interface + applySuggestions)"]
    end

    subgraph core_enrichment ["core-enrichment"]
        EnrichmentDecorator["EnrichmentProductExperimentationDecorator"]
        ProductTileDecorator["ProductTileProductExperimentationDecorator"]
        EnrichmentProducer["EnrichmentProductProducer"]
        TileProducer["LeanProductTileProducer"]
    end

    subgraph layout_misk ["layout (Misk service)"]
        RpcProducer["RpcEnrichmentProductProducer"]
    end

    subgraph search_svc ["search"]
        SearchProducer["SearchEnrichmentProductProducer"]
        BrandTilesFetcher["BrandTilesRelatedToSearchFetcher"]
    end

    subgraph surface_decorators ["Surface-specific decorators"]
        PdpDecorator["PdpProductExperimentationDecorator"]
        CartDecorator["CartProductExperimentationDecorator"]
        OrderDecorator["ProductExperimentationOrderDecorator"]
        InvoiceDecorator["ProductExperimentationInvoiceDecorator"]
        InsightDecorator["RetailerInsightProductExperimentationDecorator"]
        HelpCenterDecorator["ProductExperimentationHelpCenterDecorator"]
    end

    EnrichmentDecorator -->|implements| Decorator
    ProductTileDecorator -->|implements| Decorator
    PdpDecorator -->|implements| Decorator
    CartDecorator -->|implements| Decorator
    OrderDecorator -->|implements| Decorator
    InvoiceDecorator -->|implements| Decorator
    InsightDecorator -->|implements| Decorator
    HelpCenterDecorator -->|implements| Decorator

    EnrichmentDecorator -->|uses| Experimentation
    RpcProducer -->|injects| EnrichmentDecorator
    SearchProducer -->|injects| EnrichmentDecorator
    EnrichmentProducer -->|injects| EnrichmentDecorator

    EnrichmentProducer --> TileProducer
    SearchProducer --> TileProducer
    RpcProducer --> TileProducer

    BrandTilesFetcher -.->|"inline (legacy)"| Experimentation
```

## Key Source Locations

| Module                                  | Path                                                                       | What's there                                                                                                              |
| --------------------------------------- | -------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------- |
| `core-product-listing-quality-api`      | `core/core-product-listing-quality/core-product-listing-quality-api/`      | `ProductExperimentationDecorator`, `ListingQualitySuggestionFetcher`, `ProductContentSuggestion`, `ExperimentationStatus` |
| `core-product-listing-quality-settings` | `core/core-product-listing-quality/core-product-listing-quality-settings/` | `ListingQualityProductExperimentation`, `CoreProductListingQualitySettings`                                               |
| `core-enrichment`                       | `core/core-enrichment/`                                                    | `EnrichmentProductExperimentationDecorator`, `ProductTileProductExperimentationDecorator`, `LeanProductTileProducer`      |
