# Products

Last Reviewed At: Never

## Table of Contents

- [Subject Matter Experts](#subject-matter-experts)
- [Overview](#overview)
- [Schema](#schema)
- [Key files](#key-files)
- [Flow walkthrough](#flow-walkthrough)
- [Caveats and considerations](#caveats-and-considerations)

## Subject Matter Experts

- James Idzik
- Bryan Gahagan

## Overview

**Products** represent purchasable items on Faire. They are owned by **Brands**, and **Retailers** purchase them for
their stores. **Products** necessarily have one or more **ProductOptions** which represent variations of that product.

Each **Product** contains high level information about the product, such as its name, a brief description, images of the
product, and its taxonomy type. Data specific to marketplace sales is also included, such as the minimum order quantity
and case size.

**ProductOptions** store data which may differ option to option, such as the price, physical dimensions and weight,
brand SKU, and option-specific images. Data specific to marketplace sales such as inventory levels, restocking date is
also found here.

**ProductCollections** are sets of ProductOptions curated by brands, allowing retailers to quickly purchase a number of
products. They are typically used to sell full product lines, or set up a retailer with a starter pack.

**Products**, **ProductOptions**, and **ProductCollections** can be edited by a brand, admin, or maker editor
(that is, a business operation partner like HUGO) by many means. Most commonly, editing happens through the brand portal
by impersonating or editing as the brand, and through bulk upload requests uploaded as CSV or XLSX documents.

## Schema

Insert schema diagram here showing the relevant database entities, how they are related, and explanations for complex
representations

## Flow walkthrough

Walkthrough the lifecycle of the product area describing how different interactions affect the state of the system

## Key files

**ProductApi**

- Defines most CRUD endpoints used by brands, some used by retailers to view single products

**BrandProductsApi**

- Defines some brand-specific GET endpoints, which enrich the product with owner-only information.

**ProductFetcher**

- Handles most direct accesses to products.

**ProductManager**

- Handles most create, update operations.

**ProductLifecycleStateService**

- Handles Delete operations directly, and manages side effects of changing the product's lifecycle state.

**ProductSaleStateManager**

- Computes the product's sale state, which determines whether a product is purchasable on Faire.
- Determines this state using the **Product's** lifecycle state, and **ProductOptions** lifecycle states and inventory
  levels.

**ProductOptionPriceManager**

- Handles CRUD operations of country-specific pricing for product options.

**ProductValidator**

- Validates requests to create and update products.

**ProductBatchUpdateService**

- Handles bulk updates done via API.
- Primarily used by Shopify bulk editor.

**BrandBulkProductService**

- Handles bulk updates done via XLSX upload.

## Caveats and considerations

- Some old endpoints serving CRUD operations on products can be found in the BrandApi, although they are rarely used
- **Customizable products** are a special variation of product, where retailers can customize certain aspects. Some
  examples are printed t-shirts with uploaded images, or jewelry engraved with text.
  - Customization options are stored in **DbProductCustomizations**. So if a t-shirt has an image and text which can be
    specified, it will have two DbProductCustomizations, one for the printed text and one for the image
- **Custom products**, not to be confused with customizable products, are one-off products created by the invoicing
  tool. An invoice is created against the product which is created in a deleted state.
  - They share database entities with regular products but don't share a service layer. Custom products always have
    `lifecycle_state = 'SOFT_DELETED'`, and `custom = true`.
- **Prepacks** are a subset of ProductCollections, and represent a pack of various sizes of the same product. Brands
  provide these so that retailers can balance demand based on sizes without having to guess. They abide by the following
  rules:
  - All product options must share the parent product
  - Product must have a size variation
  - Product option must not be customizable
  - Product option must not have tester
  - Must specify a continuous range of sizes (ie Small, Medium, Large, and **not** Small, Large, XL)
