# Catalogs Service Data Model

## Overview

The Catalogs service maintains product catalog data for the Faire platform using CockroachDB. The data model is
organized around a product-centric hierarchy with supporting domains for classification, pricing, inventory, and
localization.

## Core Data Structure

```mermaid
erDiagram
    brands ||--o{ products : "owns"
    products ||--o{ product_options : "has variants"
    products }o--|| taxonomy_types : "classified as"
    products ||--o{ product_taxonomy_attribute_values : "has attributes"
    products ||--o{ product_image_joins : "has images"
    product_options ||--o{ product_option_prices : "priced by region"
    category_tree_nodes ||--o{ category_tree_node_products : "contains"
    taxonomy_types ||--o{ taxonomy_type_attribute_values : "allows"
    taxonomy_attributes ||--o{ taxonomy_attribute_values : "has values"
```

## Domain Concepts

### Products & Options

Products are the central entity. Each product belongs to a brand and has one or more product options (SKUs). Options
contain variant-specific data like pricing, inventory, and dimensions.

See also: [Products, ProductOptions, Images Relationship](https://www.notion.so/faire/Products-productOptions-images-relationship-13d2efb5c25a80d6937dfc464f232d8c)

**Key entities:**

- [`DbCatalogProduct`](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/entities/DbCatalogProduct.kt)
- [`DbCatalogProductOption`](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/DbCatalogProductOption.kt)

### Brands

Brand data is replicated from the core service. Products reference brands via [`brand_token`](https://github.com/search?q=repo%3AFaire%2Fbackend+path%3Acore%2Fcore-ids+%22data+object+BRAND+%3A+TokenType%22&type=code).

**Key entities:**

- [`DbCatalogBrand`](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/replicated/DbCatalogBrand.kt)
  (replicated)

### Taxonomy (Product Classification)

Three-level hierarchy: Types -> Attributes -> Values. Products are assigned a taxonomy type and can have attribute
values selected.

**Key entities:**

- [`DbCatalogTaxonomyType`](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/taxonomy/DbCatalogTaxonomyType.kt)
- [`DbCatalogTaxonomyAttribute`](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/taxonomy/DbCatalogTaxonomyAttribute.kt)
- [`DbCatalogTaxonomyAttributeValue`](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/taxonomy/DbCatalogTaxonomyAttributeValue.kt)

### Product Variations

Captures the variant structure (e.g., Size x Color). Variation maps define dimensions; variation map entry values define
the actual choices.

See also: [Steps to Stop Hardcoding Product Variation Names](https://www.notion.so/faire/Steps-to-stop-hardcoding-product-variation-names-e4fcc5d2ba48491ca431708808a2936e)

**Key entities:**

- [`DbCatalogProductVariationMap`](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/DbCatalogProductVariationMap.kt)
- [`DbCatalogProductVariationMapEntry`](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/DbCatalogProductVariationMapEntry.kt)
- [`DbCatalogProductVariationMapEntryValue`](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/DbCatalogProductVariationMapEntryValue.kt)

### Category Navigation

Hierarchical browse structure. Category tree nodes can be associated with products, brands, and taxonomy types.

**Key entities:**

- [`DbCatalogCategoryTreeNode`](../src/main/kotlin/com/faire/catalogs/category_tree/persistence/entities/DbCatalogCategoryTreeNode.kt)
- [`DbCatalogCategoryTreeNodeProduct`](../src/main/kotlin/com/faire/catalogs/category_tree/persistence/entities/DbCatalogCategoryTreeNodeProduct.kt)

### Inventory

Stock levels with three components: on-hand (physical), committed (reserved), and available (computed). On-hand and
committed are replicated from inventory systems.

**Key entities:**

- [`DbCatalogsProductOptionAvailableInventoryUnit`](../catalogs-inventory/src/main/kotlin/com/faire/catalogs/inventory/DbCatalogsProductOptionAvailableInventoryUnit.kt)

### Pricing

Multi-region pricing at the product option level. Supports different prices per country/region. Includes tester pricing
and pricing parity violation tracking.

**Key entities:**

- [`DbCatalogProductOptionPrice`](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/DbCatalogProductOptionPrice.kt)
- [`DbCatalogProductTesterPrice`](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/DbCatalogProductTesterPrice.kt)

### Translations / Localization

All translatable text uses a shared translation infrastructure. Each translatable entity has a companion
`*_localized_data` table. Translations are stored centrally in the `translations` table with deduplicated strings in
`translated_strings`.

**Key entities:**

- [`DbCatalogTranslation`](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/translations/DbCatalogTranslation.kt)
- [`DbCatalogTranslatedString`](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/translations/DbCatalogTranslatedString.kt)
- Plus ~19 `*_localized_data` tables

### Replicated Tables

Several tables are replicated from other services and are read-only in catalogs. These are located in the
[`persistence/replicated/`](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/replicated/)
package and include brands, images, currency rates, event subscriptions, and user data.

## Schema Locations

| What                   | Link                                                                                                                                                 |
| ---------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- |
| SQL migrations         | [catalogs-database/.../db/migration/](../catalogs-database/src/main/resources/db/migration/com/faire/catalogs/)                                      |
| Entity classes         | [catalogs-products-persistence/.../persistence/](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/) |
| Replicated entities    | [persistence/replicated/](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/replicated/)             |
| Taxonomy entities      | [persistence/taxonomy/](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/taxonomy/)                 |
| Category-tree entities | [category_tree/persistence/entities/](../src/main/kotlin/com/faire/catalogs/category_tree/persistence/entities/)                                     |
| Inventory entities     | [catalogs-inventory/.../persistence/](../catalogs-inventory/src/main/kotlin/com/faire/catalogs/inventory/persistence/)                               |

## For AI Agents

When exploring the catalogs data model:

- Core product-related entities are in
  [catalogs-products-persistence](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/)
- Check
  [persistence/replicated/](../catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/replicated/)
  for data replicated from other services
- The baseline migration
  [search for \*baseline.sqm](https://github.com/search?q=repo%3AFaire%2Fbackend+path%3Acatalogs%2Fcatalogs-database+path%3A**%2F*baseline.sqm&type=code)
  contains the full initial schema
- Foreign key relationships are defined via JPA annotations (`@ManyToOne`, `@OneToOne`, etc.) in entity classes
