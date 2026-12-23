---
name: sdui-client-support-review
description: >
  Review-only. Checks whether web, iOS, and Android can render the SDUI component types a backend
  PR starts sending on a surface. Applies when a PR makes a ComponentRecommender's `convert()` emit
  a new component type, wires a recommender onto a surface in a producer graph or RecommenderSource,
  or adds a setting-gated branch that switches to a new component type. Searches the client repos
  for a renderer and posts a non-blocking comment when a client has none for that surface.
  Do not use for client renderer changes, proto definition-only PRs, or general recommender logic
  review.
disable-model-invocation: true
metadata:
  id: 6a1cfda7-c97e-4a73-85c9-a4d3c1d29541
  version: 1
  product_area: SDUI
  subject-reviewer:
    subject: SDUI client support
    review_owner_group: "@Faire/layout-service"
    file_review_triggers:
      - "**/*Recommender.kt"
      - "**/*RecommenderSource.kt"
      - "**/*ProducerGraph.kt"
    content_review_triggers:
      - "ComponentProducerRecommender|IdentifierBasedComponentRecommender|GlobalComponentRecommender|SDUICustomConvertibleRecommender"
      - "recommender<\\w+>\\(\\)"
      - "@Dependency\\(\\w+Recommender::class\\)"
    scope_filter:
      paths:
        - "**/*Recommender.kt"
        - "**/*RecommenderSource.kt"
        - "**/*ProducerGraph.kt"
---

# SDUI client support review

A recommender can send any SDUI component type to any surface, but each client decides
on its own whether it renders that type there. This review checks before the PR lands.

## Why this skill exists

Web drops an unmapped component silently. Two real gaps from DISCO-508:

- `InsiderShoppingPageUpsellBannerRecommender` (category page, `CATEGORY_PAGE`) started
  emitting `splitImageBannerComponent`. The web category hub render map
  (`Faire/frontend: packages/retailer/retailer/src/views/category/HubsRSC/utils/hubComponentRenderers.tsx`)
  had no `split_image_banner_component` entry, so the banner never rendered on web.
- `BrandPageBrandsYouMayLikeSduiRecommender.buildAssignmentSpacer` sends a spacer whose
  `onView` assigns an experiment. The web brand page maps
  (`Faire/frontend: packages/retailer/retailer/src/views/brand/BrandPageGridSDUIRenderMaps.ts` and
  `Faire/frontend: packages/retailer/retailer/src/views/brand/BrandSDUICarousels/BrandSDUICarousels.tsx`)
  had no `spacer_component`, so the experiment never assigned on web.

## Scope

Review only:

- added or changed `convert()` output (or a builder it calls) that sets a component type
- new wiring: `recommender<X>()` in a RecommenderSource, or `@Dependency(XRecommender::class)`
  in a producer graph
- a setting-gated branch that switches a slot to a new component type

Skip the whole review (post no comments) when the PR only:

- deletes recommenders or wiring
- changes tests
- changes data fetching, ranking, or filtering
- renames or moves code
- keeps emitting the same component types to the same surfaces
- touches a file that never builds an SDUI `Component` (ads, search, or other non-SDUI recommenders)

## Step 1 — Identify the component types and surfaces

For each in-scope change, find:

**(a) Each component type newly emitted.** This is the camelCase field set on `Component(...)`,
for example `splitImageBannerComponent =` or `spacerComponent =`. It can also come from a
shared factory: `SDUISplitImageBannerFactory` builds a split image banner and
`SDUISpacerComponentFactory` builds a spacer. Open the factory if the type is not obvious.
For new wiring, the types are whatever the wired recommender emits.

**(b) The surface or surfaces.** Use, in order:

- the producer graph or RecommenderSource name (`CategoryPageViewLayoutProducerGraph`,
  `CategoryPageFallbackRecommenderSource` → category page)
- the `DisplayPage` import (`LayoutElement.DisplayPage.CATEGORY_PAGE`)
- the package (`layout/.../category_page/`, `layout/.../brand_page/`)

If you cannot name both the type and the surface, post nothing.

## Step 2 — Derive client names

From the camelCase field, for example `splitImageBannerComponent`:

| Client  | Name to search                               |
| ------- | -------------------------------------------- |
| Web     | `split_image_banner_component` (proto field) |
| iOS     | `.splitImageBannerComponent`                 |
| Android | `componentProto.splitImageBannerComponent`   |

Search with `search_github_code`, the same tool `backwards-compat-review` uses. When
listing web render maps, ignore hits in `packages/web-api/**` (generated), `**/__tests__/**`,
`**/__stories__/**`, `*.test.*`, `*.stories.*`, and `**/mocks/**`.

## Step 3 — Web check (per surface)

Web render maps are per surface (`ComponentRenderMap` objects). A type mapped on one page
is not rendered on another.

1. Search `repo:Faire/frontend` for `<snake_key>:` and list the render map files that contain it.
2. Find this surface's maps. Directory names mirror surfaces: `views/category/...`
   (`CATEGORY_PAGE`), `views/brand/...` (`BRAND_PAGE`), `views/home/...` (`HOMEPAGE`), and
   app-router route folders such as `search`, `cart`, `reorder`, `ideas`, `see-more`,
   `stores-like-yours`, `find-similar`, plus `pdp`.
3. Check every map for the surface, not the first one. The brand page has the grid map and
   the carousels map. Category infinite scroll adds `getContinuousScrollComponentRenderers`,
   which lives under `components/SDUI/SectionRenderers/`, not `views/category`.
4. Hits only in shared maps (`RetailerSDUIRendererRSC.tsx`, `marketplace-app-sdui` defaults)
   do not prove the surface uses them.

When directory names are ambiguous, search frontend for the endpoint path (for example
`api/v3/layout/browse-page`). The file that imports
`@faire/retailer-api/endpoints/www/api/v3/layout/...` leads to the page that passes the render map.

This is inference, not proof. Phrase a web finding as evidence plus a question.

## Step 4 — iOS check (retailer app-wide)

The retailer app has one `SDUIRegistry`. Types are registered with
`registry.registerComponent(types: [.splitImageBannerComponent], ...)` in two places: the core
`SDUIRegistrar` (`Modules/SDUI/Sources/SDUI/SDUIRegistrar.swift`, shared types such as
`.spacerComponent`) and module registrars such as `HomeSDUIRegistrar`, which
`RetailerSDUIRegistrar` installs.

Search `repo:Faire/ios` for the bare camelName as one term (for example `spacerComponent`).
Multi-term queries and `.name]` punctuation do not match reliably. Keep hits whose path ends
in `Registrar.swift` and confirm the name is in a `registerComponent(types: [...])` list.
Registered anywhere means supported on every retailer SDUI surface.

## Step 5 — Android check (app-wide)

Each component binds an `SDUIComponentPlugin` with `@IntoSet`, read by `SDUIComponentRegistry`.
For example, `SplitImageBannerComponentPlugin` checks
`componentProto.splitImageBannerComponent != null`.

Search `repo:Faire/android` for `componentProto.<camelName>`. A plugin hit means supported
on every SDUI surface.

## Step 6 — Old app versions

Code search cannot tell which app release first shipped a mobile renderer. When the
recommender sends the type to mobile with no gate, ask the author to confirm the minimum
app version that renders it. Gates look like `requestInformation.isAppVersionAtLeast(Version(...))`,
`isAndroidApp` / `isMobileApp` / `isWeb`, or `context.platform == APP`. Example:
`CriticalRestocksSduiRecommender` gates on `ANDROID_REORDER_DEEP_LINK_MIN_VERSION`.

Do not ask when the type has long been sent to mobile elsewhere. That is a judgment call.
When unsure, stay silent.

## Step 7 — Search limits

- GitHub code search indexes only default branches. A renderer in an open client PR looks
  missing. Accept a linked client PR as resolution.
- No hits for any client, or no search tool available: post nothing. The type may be brand
  new, and the authoring flow (`sdui-backend-authoring`) owns that case.

## Hard rules for posting

- Every finding is `[RECOMMENDED]`, never `[REQUIRED]`. It must not block approval.
  "Web only for now" is a valid answer.
- One comment per component type per surface, on the line that emits or wires it. Group
  the clients in that one comment.
- Ground every comment in a search result. No search result, no comment.
- Do not review recommender logic or Inspire feed behavior (`inspire-feed-review`),
  `layout-migrating` placement (`layout-migrating-review`), or the authoring workflow
  (`sdui-backend-authoring`). Legacy `LayoutElement` endpoint support is covered by
  `sdui-backend-authoring` and is out of scope here.

Web also logs `SDUI component has no registered renderer; component will not render` at
runtime (frontend RUM, grouped by `view_display_page`). That is the backstop. This review
is the early check, not the only one.

## Comment template

```text
[RECOMMENDED] `<snake_key>` may not render on <surface> on <clients>.

This change sends `<camelName>` to <surface>.
- Web: `<snake_key>` is in <map files that contain it>, but not in <map file(s) that look
  like this surface's>. Web drops unmapped components silently.
- iOS: <registered in <registrar> | no `registerComponent` hit>.
- Android: <plugin <name> | no `componentProto.<camelName>` hit>.

Can you link the client PR that adds it, gate this by platform or app version, or confirm
this is intentional (for example, web only for now)?
```

## Worked example — category split banner

Diff: `InsiderShoppingPageUpsellBannerRecommender` now builds its banner with
`SDUISplitImageBannerFactory.buildSplitImageBanner(...)` and sets
`splitImageBannerComponent = splitImageBannerComponent`. It imports
`LayoutElement.DisplayPage.CATEGORY_PAGE` and is wired by
`recommender<InsiderShoppingPageUpsellBannerRecommender>()` in
`CategoryPageFallbackRecommenderSource`.

Type `split_image_banner_component`, surface category page. Web search finds the key in
other surfaces' maps but not in the category hub map. iOS and Android both have a renderer.

Comment, on the `splitImageBannerComponent =` line:

```text
[RECOMMENDED] `split_image_banner_component` may not render on the category page on web.

This change sends `splitImageBannerComponent` to the category page (`CATEGORY_PAGE`).
- Web: the key is in other surfaces' render maps, but not in
  `Faire/frontend: packages/retailer/retailer/src/views/category/HubsRSC/utils/hubComponentRenderers.tsx`,
  which looks like the category hub map. Web drops unmapped components silently.
- iOS: registered in `HomeSDUIRegistrar`.
- Android: `SplitImageBannerComponentPlugin` exists.

Can you link the frontend PR that adds it, gate this to mobile, or confirm web is
intentionally left out?
```

End every comment that this skill informed with:

```yaml
skills_referenced:
  - sdui-client-support-review
```
