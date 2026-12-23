# Naming rules

Source: [How to: Product Tile Logging](https://app.notion.com/p/2cd2efb5c25a807fbea4f6a6ae07c1b8),
section **Define Surface and Container Context**.

Names are permanent and agreed with the S&A and Data stakeholders. Settle the
surface name before deriving anything from it.

## Every enum value

`UPPERCASE_WITH_UNDERSCORES`. Never carry a platform prefix such as `IOS_` or
`ANDROID_`; platform is already captured in `app_platform`.

## Surface

Added to `surface.proto` where not already present.

- Intuitive to a non-engineer: it should be obvious which page it means.
- No redundant modifier. Not `SCREEN`, not `SURFACE`, not `PAGE`.
- Examples: `PRODUCT`, `SEARCH`, `HOME`.

## Surface container

Pattern `<SURFACE>_<CONTAINER_NAME>`. Example `PRODUCT_MINI_BRAND_SHOP`.

- Name it after the UX, not the data behind it: `*_BRAND_GRID` or
  `*_BRAND_CAROUSEL` rather than `BRAND_VIEW`.
- Specific enough to survive a second container arriving on the page. Prefer
  `*_NEW_BRANDS_CAROUSEL` over a name that a later
  `*_BRANDS_YOU_MIGHT_LIKE_CAROUSEL` would be confused with.
- Expect the name to change when the UX changes.

Dual-enum requirement and where a container definition comes from are in
`references/contracts.md`.

## Container variant

Pattern `<SURFACE>_<CONTAINER_NAME>_<VARIANT>`. Example
`PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_COLLECTION`.

Optional, and most containers do not need one; they take the default variant
value. Add one only where two containers are visually and conceptually
identical but a content difference has to be split apart for business
analysis or ML training.
