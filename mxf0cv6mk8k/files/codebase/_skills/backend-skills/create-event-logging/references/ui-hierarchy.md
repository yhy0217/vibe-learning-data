# Surface, container, and variant hierarchy

Four enum levels describe _where_ an event happened. They are cross-platform contracts: web, iOS,
Android, and the backend all use the same values, and offline data pipelines group on them. Once a
value ships it is permanent.

## The four levels

| Level             | Enum                                               | Means                                                                 |
| ----------------- | -------------------------------------------------- | --------------------------------------------------------------------- |
| Surface           | `Surface`                                          | The page or screen (`HOME`, `SEARCH_PRODUCT_RESULTS`, `BRAND_PAGE`)   |
| Surface variant   | `SurfaceVariant`                                   | Which instance of that page: brand token, category path, search query |
| Container         | `ProductSurfaceContainer`, `BrandSurfaceContainer` | A specific grouping of UI components on the page                      |
| Container variant | `ProductContainerVariant`, `BrandContainerVariant` | Content variations of one visually identical container                |

Despite the shared word, a surface variant says which page you are on and a container variant
separates two containers that look the same but hold different content. Backend impression rows
carry only the container and container variant. `Surface` still matters because clients use it to
set the surface variant: `SurfaceVariant` is a `oneof` whose field depends on the surface, though
not one-to-one in either direction — `SEARCH_PRODUCT_RESULTS` takes `searchQuery` or `missionToken`,
and `brandToken` covers both `BRAND_PAGE` and `BRAND_PRODUCT_SEARCH_RESULTS`. Every field in
`surface_variant.proto` carries a comment listing the surfaces it applies to; pick from those rather
than inferring the field from the surface.

Brand containers go in `BrandSurfaceContainer` even when the container sits on a product page, and
vice versa — the two feed separate downstream tables.

Most containers need no variant. Use one only when two instances of the same container differ in
content in a way analysts or model training need separated (audience, category, minimum order
value). Otherwise use the family's `*_CONTAINER_VARIANT_EMPTY` default.

## Where the enums live

All of them are in `protos/src/main/proto/faire/logging/surfaces/`, one file per
enum: `surface.proto`, `surface_variant.proto`, `product_surface_container.proto`,
`product_container_variant.proto`, `brand_surface_container.proto`, `brand_container_variant.proto`.
The `*_container_definition.proto` files pair a container with its variant.

## Naming rules (CI-enforced)

1. Every `*SurfaceContainer` value must start with an existing `Surface` value plus `_`. If the page
   has no `Surface` value yet, add that first.
2. Every `*ContainerVariant` value must start with an existing `*SurfaceContainer` value plus `_`.

`SurfaceContainerNamingConventionTest` enforces both rules for the product enums and
`BrandContainerNamingConventionTest` for the brand ones (under
`protos/src/test/kotlin/com/faire/proto/`). Their allow-lists are frozen, so a new violation fails
CI and has to be fixed in the proto rather than allow-listed. `UPPERCASE_WITH_UNDERSCORES` casing is
enforced separately, by buf lint's `ENUM_VALUE_UPPER_SNAKE_CASE`.

Conventions nothing enforces, but reviewers will:

- No platform prefixes (`IOS_`, `ANDROID_`, `WEB_`) — the platform is already on the event — and no
  filler words like `SCREEN`, `SURFACE`, or `PAGE` inside a `Surface` name.
- Name the container after the UX, specifically enough to survive a redesign and to be told apart
  from containers that may appear later: `HOME_NEW_BRANDS_CAROUSEL` rather than `HOME_BRANDS`.
- Backend and frontend should use the same value for the same UI container. SDUI is the exception:
  the client reads each container's value off the component the backend sent, so one response
  legitimately carries several.

## Adding a value

1. Search the enum for an existing value first. A surprising number of "new" containers already
   exist, sometimes as the replacement for a deprecated value.
2. Add the value with the next free field number at the end of the enum. Do not reorder or renumber
   — these numbers are on the wire.
3. Check the prefix rules above, then run the matching naming-convention test.
4. Use the value in exactly the places the sub-skill lists; an enum value with no call site produces
   no data.
5. Ship the value before anything persists it. During a rollout a pod on older code can read a value
   it has never heard of, so land the enum first.

## Retiring a value

Mark it `[deprecated = true]` with a trailing comment naming the replacement (or stating that there
is none), and add the replacement as a new value. Never delete the old value or reuse its number:
historical rows and older app versions still reference it.

```proto
NOW_ON_FAIRE_BRAND_PRODUCTS = 47 [deprecated = true]; // Use NOW_ON_FAIRE_PAGE_BRAND_PRODUCTS
NOW_ON_FAIRE_PAGE_BRAND_PRODUCTS = 112; // Replaces NOW_ON_FAIRE_BRAND_PRODUCTS
```
