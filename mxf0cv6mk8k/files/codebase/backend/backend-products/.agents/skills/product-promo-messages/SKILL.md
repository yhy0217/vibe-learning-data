---
name: product-promo-messages
description: >-
  Behavior guide for PDP promo messages, shipping and returns, and header tag badges. Use when changing promo
  assembly, Insider or free-shipping dedup, exclusivity, or monolith/Layout promo response parity.
metadata:
  product_area: BRAND_PROMOS
  spec_kind: feature-guide
  id: ed86ed57-ad76-47c1-8865-5743863f018c
  version: 1
paths:
  - "backend/backend-products/**/ProductApi.kt"
  - "backend/backend-products/**/*ProductPromoMessages*"
  - "backend/backend-products/**/*PdpShippingAndReturnPolicies*"
  - "backend/backend-products/**/AppliedBrandPromoCalculator.kt"
  - "backend/backend-product-details-page/**/*Product*TagBadges*"
  - "backend/backend-product-details-page/**/ProductPromoMessagesProducer.kt"
  - "backend/backend-product-details-page/**/PdpShippingInformationProducer.kt"
  - "backend/backend-layout/**/*ProductPromoMessages*"
  - "layout/src/**/product_promo_messages/**"
  - "layout/src/**/actions/GetProductPromoMessagesAction*.kt"
  - "layout/src/**/product_detail_page/**/*Product*TagBadges*"
  - "layout/src/**/product_detail_page/**/ProductPromoMessagesProducer.kt"
  - "layout/src/**/exclusivity/LayoutExclusivityInfoTextResolver*.kt"
  - "layout/**/LayoutProductPromoMessagesSetting*.kt"
  - "layout/**/GoodMarginFlagMessageGenerator*.kt"
  - "core/core-shipments/core-shipments-api/**/InsiderFreeShippingDedupResolver.kt"
---

# Product promo messages

The PDP promo response tells retailers which offers and shipping or return terms apply. It also supplies
header tag badges when the above-the-fold redesign is enabled.

This guide owns the promo read paths and message precedence, not promotion administration, cart mutation,
or product and brand data ownership. The [PDP routing guide](../../../../../layout/.agents/skills/pdp-routing/SKILL.md)
owns the boundary with the core product payload and recommendation layout.

- [Product requirements](references/product-requirements.md): visible messages, eligibility, and suppression.
- [Technical details and checks](references/technical-details.md): call shapes, route gates, replica reads, and validation.
