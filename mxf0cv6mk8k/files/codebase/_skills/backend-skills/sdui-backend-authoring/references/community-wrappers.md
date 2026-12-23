# Community / Slate wrappers

When the SDUI proto is an API for an existing Community or Slate component, it
must expose **only the flexibility that library actually allows**. It is not a
generic SDUI canvas.

## Invoker contract (required)

Do not design fields until the invoker has stated:

1. That this **is** a Community/Slate wrapper (not a one-off net-new type).
2. The **component name** and **contract**: props, required vs optional, which
   styling clients own, which values the library hardcodes.

Sources: Community Notion page, Slate/React props, iOS/Android APIs, Figma
component spec. Prefer those over guessing from a mock.

If the contract is missing, ask and wait.

## Match the library, not SDUI vocabulary

Do not reach for `SDUIText` / `SDUIButton` / `SDUIImage` because other SDUI
types use them. Use them only when the Community component actually accepts
styled text, a configurable button, or a full image object.

| Library allows                                                     | Proto field                                                                                                     |
| ------------------------------------------------------------------ | --------------------------------------------------------------------------------------------------------------- |
| Title/label string; typography owned by the library                | `string` (see `PromoBannerComponent.title`, `InterstitialModalComponent.title`)                                 |
| Styled / responsive copy the library actually renders as rich text | `SDUIText` or `ResponsiveSDUIText` (`HeaderCommunityComponent.TextContent`, `SiteBannerAlert.description`)      |
| CTA label + click; button chrome owned by the library              | Nested `{ label, onClick, … }` (`PromoBannerButton`, `SplitImageBannerCta`, `SiteBannerCta`) — not `SDUIButton` |
| Configurable button variants the library exposes                   | `SDUIButton` (`MarketingModalSlateComponent` primary/secondary/plain)                                           |
| Image URL only                                                     | `string` URL (`InterstitialModalComponent.backgroundImageUrl`)                                                  |
| Image with width/height for aspect ratio                           | `Image` (`PromoBannerComponent.mainImage`)                                                                      |
| Library-owned visual choice                                        | enum (`BackgroundVariant`, `MarketingModalLogo`, `SquareImageTile.AspectRatio`)                                 |

**Title / subtitle** are a common miss: if Community owns typography, those
fields are a `string` (or a tiny custom object), not `SDUIText`. That is about
the copy slots — not a Header component.

## Align names and modes with the library

- Use the Community prop name when it is not a proto keyword. Reviewers asked
  Interstitial `helperText` to match `legaleseText` in the Community doc.
- Never name a field `message` / `messages` — that is a protobuf term. Site
  Banner renamed `messages` → `alerts` for this reason.
- `…CommunityComponent` is not a required suffix. `SiteBannerCommunityComponent`
  used it to distinguish an experiment from legacy `SiteBannerComponent`.
- Mutually exclusive library modes belong on a `oneof` or a sealed factory Spec,
  not independent optional fields that can be combined illegally. Interstitial
  background is either full-bleed image or solid + bottom image — not both.
- Comment fields that look similar (`backgroundImageUrl` overlaps copy;
  `bottomImageUrl` never does).

## Requiredness lives in the factory

Proto fields stay `optional`. The Community API's required props belong on the
Kotlin Spec (`title`, `description`, `buttonLabel`, `onClick`, `variant` with
no silent default). Do not invent combinations the library forbids (custom
colors on a non-CUSTOM variant).

## Dual-write after ship

If clients already consume a field, do not change its type in place. Add the
new field and dual-write (`InterstitialModalComponent.description` stayed
`SDUIText` when `bodyRichTexts` landed). Confirm no live client reads the field
before a breaking rename.

## Shapes to copy

| Example                                                   | Why                                                             |
| --------------------------------------------------------- | --------------------------------------------------------------- |
| `components/community/promo_banner_component.proto`       | Almost all `string` + custom CTA                                |
| `components/community/interstitial_modal_component.proto` | `string` title/CTA; `SDUIText` only where the library allows it |
| `components/community/split_image_banner_component.proto` | `string` title, simplified CTA, library `BackgroundVariant`     |
| `components/community/site_banner_component.proto`        | Custom CTA; `conductorToken` per alert; `string` title          |
| `components/community/header_component.proto`             | `SDUIText` because Community Header actually styles those slots |
| `components/slate/marketing_modal_component.proto`        | Mix: `string` eyebrow/title, `SDUIButton`s, logo/aspect enums   |
