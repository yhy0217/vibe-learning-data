# Conductor-specific components

Conductor types are not ordinary layout Components. Campaign config, eligibility,
hydration, and viewport timing often **replace** common SDUI knobs (`Component.style`,
`viewports`, fully styled `SDUIText`). Do not copy a layout Component and add
Conductor fields on the side.

If the type also wraps a Community/Slate component, read
`references/community-wrappers.md` first — that contract still caps what clients
can render.

## Two contracts

| Layer                    | Where                                                                                                                   | Purpose                                               |
| ------------------------ | ----------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------- |
| **Client-rendered SDUI** | `components/conductor/` (or `community/` / `slate/` if it is a library wrapper) registered on `Component.componentType` | What iOS/Android/web render.                          |
| **Campaign config**      | `sdui/conductor/conductor.proto` on `SerializableConductorComponent.component` plus `ConductorComponentType`            | What admins/campaigns store. Hydrated at render time. |

Do not reuse a Community SDUI message as campaign config. Static
`InterstitialModalComponent` on the Conductor oneof is `[deprecated]`; production
campaigns use `ConductorInterstitialAndMarketingModal` with
`ConductorTextElement` / `ConductorImageElement` / `ConductorButtonElement`.

`SerializableConductorComponent` already carries Conductor-owned fields that
layout Components usually put elsewhere. Prefer these over duplicating SDUI
wrapper fields Conductor will ignore:

- `surface`, `viewPorts` (not `Component.style` / generic viewports)
- `startDelayMillis`, `displayDurationMillis`
- eligibility / ineligibility conditions
- `onViewMilestoneFrequency`
- `UserData` placeholders resolved at hydrate time

## Campaign config matches Community flexibility, Conductor types

When wrapping a Community component, **mirror its allowed knobs** but use
Conductor hydration types:

- Copy / labels → `ConductorTextElement` (`textKey` + placeholder args +
  plurals), not `SDUIText` and not raw `string` if the campaign must localize
  or interpolate.
- Images → `ConductorImageElement` (placeholder type + `defaultImageUrl`).
- CTAs whose **chrome is not customizable** in Community →
  `ConductorTextElement` label + separate `repeated Action`, not
  `ConductorButtonElement`. Reviewers required this on
  `ConductorInterstitialModal.buttonLabel`.
- CTAs the library actually styles → `ConductorButtonElement`.
- Shared enums from the Community proto (`InterstitialModalComponent.BackgroundVariant`,
  `MarketingModalLogo`) — reuse them; do not fork.
- Overlay pattern: `HomepageBannerItemWithDynamicText` keeps a Community-shaped
  banner and overlays `ConductorTextElement` for title/CTA so localization can
  land without replacing the whole item.

Viewport pairing is Conductor-specific. Interstitial is mobile/mweb;
MarketingModal covers all viewports (and may ship **without** an interstitial).
Do not require both halves.

## Empty shells and client-owned content

Some Conductor SDUI messages are eligibility gates and are empty: backend decides _whether_ to show; clients render copy/logos/GIF from
local POS data.

- Document **why** the message is empty on the proto.
- Do not invent SDUI fields the client will ignore.
- Renderers must not require a populated payload to show the component.
- Prefer `ENROLL_ALL_USERS` + render-time eligibility when there is no
  per-user template data.

Identifier-only types (`LegacyClientBannerComponent.bannerIdentifier`) follow
the same idea: backend names the client banner, clients own the rest.

## Conductor fields on SDUI messages

Add Conductor-only fields on the **SDUI** proto only when clients need them to
round-trip Conductor behavior:

- `SiteBannerAlert.conductorToken` — which alert was dismissed.
- Dismiss / open: `Action.DismissAction.conductorComponentToken`,
  `OpenConductorModal.conductorToken`.

Do not put campaign eligibility or `UserData` on the client-rendered Component.

Several Conductor SDUI types wrap the inner message as
`OrdersPagePosBannerComponentElement { OrdersPagePosBannerComponent component }`
on `Component.componentType`. Copy that pattern when a sibling already does;
do not invent a third wrapping style.

## Registration extras

Beyond `Component.componentType` / `Tile.tileType`:

1. `ConductorComponentType` enum value.
2. `SerializableConductorComponent.component` oneof (advance the "next number"
   comment; tags in this file are already out of order).
3. Exhaustive `PeteEventBuilder.toEventComponentType` branch — no `else`.
4. Conductor renderer in `backend/backend-conductor/.../renderers/`.
5. `conductor-backend-owners` FSR.

Prefer a proto-only PR, then renderer/factory. Do not revive deprecated
Conductor types (`INTERSTITIAL_MODAL`, `IMAGE_TEXT_MARKETING_MODAL`,
`SiteBannerComponent` with deprecated elements).

## Shapes to copy

| Example                                                       | Why                                                        |
| ------------------------------------------------------------- | ---------------------------------------------------------- |
| `ConductorInterstitialAndMarketingModal` in `conductor.proto` | Hydrated twin of Community/Slate modals                    |
| `UserActionBannerComponent`                                   | Conductor SDUI with `Variant` for client-specific behavior |
| `HomepageBannerItemWithDynamicText`                           | Overlay Conductor text/images on a Community-shaped banner |
| `SiteBannerAlert.conductorToken`                              | Conductor identity on a Community SDUI type                |
