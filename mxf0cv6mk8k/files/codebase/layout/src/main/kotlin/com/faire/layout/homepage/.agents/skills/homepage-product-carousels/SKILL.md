---
name: homepage-product-carousels
description: >-
  Behavior guide for product carousels on the logged-in homepage. Use when adding or changing a
  homepage product carousel, HomepageProductCarouselStyle, RecentlyViewedProductsSduiRecommenderV2,
  or CriticalRestocksSduiRecommender.
metadata:
  product_area: LOGGED_IN_HOMEPAGE
  spec_kind: feature-guide
  id: 082de53e-ed74-4e12-9085-bd231f724e85
  version: 4
paths:
  - "layout/src/main/kotlin/com/faire/layout/homepage/**/*.kt"
---

# Homepage product carousels

## Feature summary

Product carousels on the logged-in homepage look the same on web, iOS and Android: the same tiles per
viewport, tile spacing, edges, looping and CTA button. `HomepageProductCarouselStyle` defines that look;
each recommender decides its content, CTA and on-view settings.

## Scope and boundaries

Use this style for standard product-tile carousels on the logged-in retailer and Markets homepages,
including Recently Viewed and Critical Restocks. It does not apply to logged-out homepage
carousels, the Stores Like Yours feed banner, or carousels whose items aren’t product tiles
(for example, brands, ideas, shortcuts, and promo banners).

## Key behaviours

- Tiles per viewport are 2.25 on mobile, 4.25 on tablet, 5 on desktop and 6 on extra-large desktop.
  Tile spacing is XS on mobile and R from tablet up. Carousels never loop; only web reads the loop field.
- Edges have no horizontal padding on the app and XXL padding on web tablet and desktop.
- The CTA is optional. When present, the app shows an arrow-only tertiary button;
  web shows a text button. The recommender owns the label, the link and how the link is resolved.
- With `SDUI_SLATE_CAROUSEL_261006` on, the shared builder emits Slate fields instead: 2.25 tiles become
  `itemsPerView` 2 with a 0.25 peek. Clients then hardcode tile spacing, edges and header spacing, and
  the CTA label becomes the header action's accessible label.

## Where to work

- `HomepageProductCarouselStyle`: `CAROUSEL_STYLE`, `containerStyle(isMobileApp)` and `Cta`.
- Each recommender passes them to `RecommenderProductCarouselBuilder.buildProductCarousel` as
  `carouselStyle`, `componentContainerStyle`, `ctaButton = cta?.button(isMobileApp)` and
  `slateActionFallbackLabel = cta?.label`.
- `assertHomepageProductCarousel` in the homepage unit test package checks one rendered carousel.

## Conventions and constraints

- Pass all four values. Never build a carousel style, container or CTA button inside a homepage recommender.
- Always pass the CTA label as `slateActionFallbackLabel`. Slate drops an icon-only CTA without it.
- A new style need is a change to `HomepageProductCarouselStyle`, not to one recommender.
- Every homepage product carousel's unit test calls `assertHomepageProductCarousel` on app and web.

## Settings

- `SDUI_SLATE_CAROUSEL_261006`: Slate carousel rendering.
- `RESPONSIVE_MOBILE_TILE_WIDTH_260306`: both carousels assign it on view.
- `HOMEPAGE_CRITICAL_RESTOCKS_XP_RELAUNCH_261119`: Critical Restocks experiment. Control renders an
  invisible assignment spacer instead of the carousel.

## Common pitfalls

- A null fractional tile width keeps the carousel on the legacy path even with Slate on.
- Patching the builder's output with `.copy()` to change style bypasses Slate conversion. Pass the style in.
- Critical Restocks hides Shop all on Android versions below 26.42.0, which can't open the reorder hub.

## How to test

```shell
bazel test //layout/src/test/kotlin/com/faire/layout/homepage:layout_homepage_unit_test --config=remote_cache
bazel test \
--config=faire_remote_executor \
//layout/src/integrationTest/kotlin/com/faire/layout/homepage:critical_restocks_sdui_recommender_integration_test \
//layout/src/integrationTest/kotlin/com/faire/layout/homepage:recently_viewed_products_sdui_recommender_integration_test
```

The unit tests render each carousel on app and web and run `assertHomepageProductCarousel`. The
integration tests fetch the real homepage and check the carousel renders.
