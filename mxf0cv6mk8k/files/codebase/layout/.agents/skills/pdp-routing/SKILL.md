---
name: pdp-routing
description: >-
  Behavior guide for backend Product Detail Page (PDP) routing. Use when changing ProductApiV2,
  the extracted Layout PDP actions, promo or shipping payloads, or PDP recommendations and more-from-brand routes.
metadata:
  product_area: PRODUCT_PAGE
  spec_kind: feature-guide
  id: be99edcf-0a56-41aa-b728-8ba847cc5a85
  version: 1
paths:
  - "backend/backend-products/**/ProductApi*.kt"
  - "backend/backend-product-details-page/**"
  - "layout/src/**/product_detail_page/**"
  - "layout/src/**/product_promo_messages/**"
  - "layout/src/**/product_page/**"
  - "layout/src/**/actions/Get*Product*Page*Action.kt"
  - "layout/src/**/actions/GetProductPromoMessagesAction*.kt"
  - "layout/**/LayoutProductDetailPageSetting*.kt"
  - "backend/backend-layout/**/*LayoutServiceCaller*.kt"
---

# PDP routing

The retailer Product Detail Page loads product details, promo and shipping messages, and recommendations separately.

| Payload                                                | Where to work                                                                                                                                                                                                                                                                                                                                                                                                    |
| ------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Core product payload                                   | `ProductApiV2`: `GET /api/v2/product/{product_token}`; `GetProductDetailPageAction`: `GET /api/v3/layout/product-detail-page/{product_token}`.                                                                                                                                                                                                                                                                   |
| Promo messages, shipping/returns and header tag badges | `ProductApi`: `GET /api/product/{product_token}/product-promo-messages`; `GetProductPromoMessagesAction`: `GET /api/v3/layout/product-promo-messages/{product_token}`. See [Product promo messages](../../../../backend/backend-products/.agents/skills/product-promo-messages/SKILL.md).                                                                                                                        |
| Recommendations                                        | `GetLayoutV3ProductPageLayoutAction`: `GET /api/v3/layout/product-page` returns SDUI; legacy POST returns `LayoutElement`s. The separate GETs `/api/v2/product/{product_token}/more-from-brand` and `/api/v3/layout/{product_token}/more-from-brand` use the legacy mini-shop path. See [Buy Mode mini shop](../../../src/main/kotlin/com/faire/layout/product_page/.agents/skills/buy-mode-mini-shop/SKILL.md). |

`MIGRATE_PRODUCT_DETAIL_PAGE_TO_LAYOUT_SERVICE_261016` selects the two extracted reads for retailer clients, not the
recommendation route. The extracted reads have their own enable toggles; shadow reads exercise separate backend paths
without changing the serving response. Do not put promo badge assembly in the core PDP graph.

## How to test

Use `GetProductDetailPageActionTest`, `GetProductPromoMessagesActionTest`, and `ProductPageSDUITest` for the three paths.
Pin the gates in each fixture; a passing shadow read does not prove that the public route is enabled.
