---
name: conductor-debug
description: >
  Diagnose why a Conductor campaign, banner, modal, or carousel slide is not showing (or why a
  different one is showing instead) for a given user and surface. Use when someone says a Conductor
  component "isn't appearing", "shows on staging but not prod", "shows the wrong banner", "rotates
  randomly", "keeps coming back after dismissal", or asks how to debug, trace, or explain Conductor
  eligibility, enrollment, triggers, prioritization, or rendering. Trigger keywords: "conductor
  not showing", "banner not showing", "modal not showing", "why is this banner", "conductor debug",
  "conductor eligibility", "conductor priority", "campaign not rendering".
paths:
  - backend/backend-conductor/**
  - comms-planner/comms-planner-conductor/**
metadata:
  id: 7b3e8e3d-9245-4ce8-aa86-fa59ac26b74f
  version: 3
  product_area: CONDUCTOR
---

# Debugging Conductor: "why isn't my campaign showing?"

Conductor is designed to **fail toward silence**: almost every stage that rejects a component
drops it without logging why. Do not guess from reading the config alone. Work the stages below
in order, gather evidence at each one, and stop at the first stage that explains the symptom.

For authoring and migrating configs, see the `conductor-campaign-config` skill. For the exact
queries, log searches, and code locations used below, see
[references/signals-and-queries.md](references/signals-and-queries.md).

## Before you start: pin down the case

Collect these first. Most dead ends come from debugging a different request than the one that
failed.

| Fact                                                                     | Why it matters                                                                                                          |
| ------------------------------------------------------------------------ | ----------------------------------------------------------------------------------------------------------------------- |
| Environment (prod, staging, new staging / staging2)                      | Toggles and Admin overrides differ per env                                                                              |
| User token and retailer token of the test user                           | Eligibility, enrollment, dismissals, and milestones are per user                                                        |
| Surface (`ConductorSurface`) and page                                    | One page can host several surfaces; each is a separate fetch                                                            |
| Platform: web desktop, mobile web, iOS/Android app, in-app webview       | `REQUEST_PLATFORM`, `USER_AGENT_OS`, `IN_APP_WEBVIEW`, `viewPorts`, app version, and client renderer support all differ |
| Campaign class name (config) or campaign token (Admin) and `featureName` | Needed to find rows, priorities, and frontend mappings                                                                  |
| When it last worked, and what changed (deploy, toggle flip, config edit) | Most incidents are regressions from a deploy or setting change                                                          |

## Pipeline at a glance

A component reaches the screen only if it passes **every** stage:

1. **Campaign is live**: config registered and synced, or an Admin campaign; not overridden by
   another source; inside `startAt`/`endAt`; not suspended.
2. **User has a component row**: `ENROLL_ALL_USERS` campaigns use one global row; for
   `ENROLL_USERS_INDIVIDUALLY` campaigns, a trigger (or a manual enroll) must have created a
   per-user row.
3. **Row is current**: not dismissed, component `startAt <= now < endAt`, no global per-user
   dismissal key.
4. **Targeting matches**: `campaignVertical` (store type, Insider membership state, POS cohort or
   type).
5. **Eligibility passes**: every `eligibilityConditions` entry is true AND no
   `ineligibilityConditions` entry is true. This includes feature toggles, experiment arms,
   platform and app version, and seen-count caps.
6. **Wins prioritization** on the surface (weight config, or intelligent prioritization), and
   survives `limit`.
7. **Renders on the backend**: data hydration succeeds, the renderer returns content, and the
   content type is valid for the surface.
8. **Frontend fetches, keeps, and renders it**: the surface is mounted, the client wins its own
   arbitration (modals, top banners), and the client has a renderer for the component and its
   fields.

The backend side is `RealConductor.getComponentsBySurface` → `renderComponentsBySurface` in
`backend/backend-conductor`. Enrollment is `enrollByTrigger` → `doEnrollUsersInCampaign` →
`createComponentForUser`.

## Triage, ordered by how often each cause has been the culprit

### Step 1: Does the backend return it at all?

Split frontend from backend before anything else.

- Get the raw response of `GET /api/conductor/component?surface=<SURFACE>` for the test user.
  Check whether `component.sdui_component.view_layout` is present and which
  `conductor_campaign_id` / feature it carries. If you can drive a browser (for example with the
  frontend `browser-control` skill), load the page as the test user and capture the request.
  Otherwise ask the reporter to copy the response from the browser network tab.
- Or use the SDUI Visualizer's Conductor tab (frontend `core/sdui/src/conductor/ConductorVisualizer`).
  Pick the surface and it reports "Layout available" or "No layout" for the current user.
- On app surfaces, `layout` calls the monolith via `/internal/conductor/get-components-by-surface`,
  so there is no browser request to inspect. Use the Datadog request logs for that endpoint, or
  reproduce on web if the surface exists there.

**Returned by the backend but not visible** → go to Step 2 (frontend).
**Not returned, or a different component returned** → go to Step 3.

### Step 2: Frontend drops (renderer, arbitration, mounting)

This is the most common category. Check, in order:

1. **Surface not fetched.** The hook (`useConductorComponent`) only fetches for logged-in
   retailers, and only when the consumer passes `enabled`. The bottom sheet is fetched only on
   mobile. Responses are cached with `staleTime: Infinity` until invalidated, so a reload may be
   needed after enrollment.
2. **Lost client-side arbitration.**
   - Site-wide modals compete with non-Conductor modals in `useGetHighestPriorityModalType`, using
     either a hardcoded list or `GET /api/conductor/message-priorities/PROMO_MODAL_CALCULATOR_BACKEND`
     (mode chosen by the setting `PROMO_MODAL_PRIORITIZATION_MODE_260130`). A feature name present in
     the `SITE_WIDE_MODAL` priorities but missing from `PROMO_MODAL_CALCULATOR_BACKEND` (or vice
     versa) produces inconsistent ordering.
   - Site-wide top banners are mapped from feature name to `PromoBannerType` in
     `mapConductorToPromoBanners.ts`. **Unmapped feature names become `BANNER_TYPE_UNKNOWN` and are
     silently dropped** by `siteBannersConsts.ts`.
   - Post-order banners use their own selection with message priorities.
3. **No renderer for the component or field on this client.** A missing SDUI _component_
   renderer returns `null` without logging (`SDUIComponentRenderer.tsx`). Native apps may not
   support newer proto fields (styling, icons) even when web does. Verify on each target platform.
4. **Outer gates.** Some surfaces sit inside a frontend experiment or depend on other content.
   For example, the orders-page banner carousel requires tracking/review cards, and the homepage
   carousel needs at least 2 eligible slides. Look for a colocated frontend spec next to the
   surface's renderer.
5. **Server-component fetch errors.** Some RSC call sites (for example category hubs) wrap the
   fetch in `executeSafe` and return nothing on error.

### Step 3: Prioritization: another component won

If the backend returns a _different_ component on the surface, or the result alternates between
reloads:

- Priorities are per surface and per country in `ConductorCommonCountryConfiguration.kt`
  (`ConductorFeaturePrioritiesConfiguration`), keyed by `featureName`. **A feature missing from
  the map gets priority 0.0, and ties are broken randomly**, so it rotates with every other
  unlisted feature. `SITE_WIDE_TOP_BANNER` has no priorities map, so every eligible top banner
  rotates.
- Surfaces in the comms-planner setting `INTELLIGENT_PRIORITIZATION_ENABLED_SURFACES` may be
  ordered by the ML prioritizer for users in the treatment arm, including pinned slots,
  exploration, and **suppression of the whole surface** when scores fall below the threshold.
  Only decisions for shown features are recorded. Use the comms-planner request logs to confirm
  that your feature was a candidate (see "Intelligent prioritization" in the reference file).
- To confirm that your component is eligible and only losing on priority, set the configuration
  setting `CONDUCTOR_FEATURE_NAME_OVERRIDE` to your `FeatureName` for the test user. It moves an
  **already eligible** component to the front. If it still does not show, the problem is
  earlier than prioritization.
- Other campaigns can suppress yours explicitly through their own eligibility conditions (for
  example the Insider trial-countdown banner hides the EU auto-enroll banner). Check the colocated
  feature guides under `comms-planner-conductor-configs/.agents/skills/`.

### Step 4: Eligibility failed

Eligibility only returns a Boolean. Evaluate each condition for the test user by hand.

1. **A setting the condition uses is missing.** If a toggle or experiment setting referenced by
   `FEATURE_TOGGLE_ELIGIBILITY` / `EXPERIMENT_SETTING_ELIGIBILITY` doesn't exist at runtime
   (renamed, deleted, or not on the deployed classpath), the condition is false for everyone and
   the component is hidden. **Always check Datadog for Conductor warnings about the setting
   first** (see the reference file). One past incident hid 11 components for 4+ days while
   these warnings fired.
2. **Toggle or experiment value for this user and env.** Toggles are often on in staging and
   off in prod. `EXPERIMENT_SETTING_ELIGIBILITY` requires the user to be in the expected arm, and
   it is evaluated last, so the user is only bucketed if every other condition passed.
3. **Platform and device.** `REQUEST_PLATFORM`, `USER_AGENT_OS`, app version, `viewPorts`, and
   `IN_APP_WEBVIEW` ineligibility. A site-wide modal is often ineligible inside webviews.
4. **User state conditions** (order history, Insider, Faire Pay, store type, POS cohort, country,
   language). Check the test user's actual state, not what you think it is.
5. **Seen caps.** `COMPONENT_SEEN_X_TIMES`, `COMPONENT_NOT_SEEN`, and not-seen-in-last-X-hours
   read UserMilestones, which the client records on view. Milestones can be **shared across
   campaigns**, so viewing another campaign can exhaust yours. Find the milestone name in the
   template's condition (`componentTrackingMilestone`), then check the user's count in
   `USER_MILESTONES` (see the reference file). To reset it for testing, an admin can delete the
   milestone with `DELETE /api/user/milestones/{user_token}?retailer_milestone=<MILESTONE>`.
6. **Targeting (`campaignVertical`)** is checked before eligibility: the template's store type,
   Insider membership state, or POS cohort must match the user.

### Step 5: Enrollment or trigger never happened

Applies to `ENROLL_USERS_INDIVIDUALLY` campaigns.

- Query the user's rows in `conductor_components` (see the reference file). **No row** means
  the trigger never enrolled them.
- Triggers are event consumers in `backend/backend-conductor/.../event_consumers/` (offer created,
  sign-up, terms limit increased, offer near expiry, and so on). `matchTrigger` also filters on
  offer names, sources, and POS cohort. Confirm that the event fired for this user _after_ the
  campaign started, and that its attributes match the trigger.
- Enrollment silently skips users when the campaign has ended, or when frequency rules block
  creation (an undismissed row already exists, or no `allowUnlimitedCreations` after a previous
  user dismissal).
- To test rendering independently of the trigger, force-enroll the test user from the Admin
  tool's Enroll action (`POST /api/conductor/campaigns/enroll`).

### Step 6: Dismissed or expired

- A row with `dismissed_at` set is excluded. Check `dismissed_reason`:
  - `USER_DISMISSED`: the user (or a test) dismissed it.
  - `CRITERIA_NO_LONGER_MET`: auto-dismissed when render-time data was invalid and the campaign has
    `dismissInvalidComponents = true`. This is **permanent** for that row.
  - `UNENROLLED` / `CAMPAIGN_STOPPED`: removed by unenrollment, or the campaign was stopped or
    its components were replaced by an edit.
- Component `start_at` / `end_at` come from campaign start plus `startDelayMillis` and
  `displayDurationMillis`. A short display duration expires the row.
- Global per-user dismissal keys (behind `CONDUCTOR_GLOBAL_PER_USER_DISMISSAL_260818`) live in
  the Dynamo `conductor_user_state` table and hide related components across campaigns.

### Step 7: Campaign not live, or propagation lag

- **Config not deployed or not synced.** Configs live in comms-planner, which deploys
  separately from the monolith. The monolith caches config campaigns for **10 minutes**
  (`ConductorConfigCampaignCache`). A config that references monolith code not yet in prod fails
  to render.
- **Admin override still active.** If an Admin campaign has `config class` set to your config
  class, the Admin copy wins over the code config. Check the campaign's config mode in
  `admin2/eng/conductor/campaigns`, or look for live rows in `CONDUCTOR_CAMPAIGNS` (expected to
  be empty now that campaigns are in Config Mode; see the reference file).
- **Dates.** `startAt` in the future, a narrow window, or a timezone mix-up (most configs use
  UTC; some use Eastern).
- **Edits to campaigns with enrolled users** propagate through async jobs, and have taken days in
  the past. Compare the component row's `version` and `updated_at` with the campaign.
- **New `FeatureName`**: the frontend may also need a `web-api` bump before it recognizes a
  new feature name.

### Step 8: Backend render failure

- Renderer exceptions, content that doesn't fit the surface, and missing component data are
  logged as Conductor warnings or errors. Search them as described in the reference file.
- Many renderers simply `return null` when the hydrated data is missing (for example no active
  offer), with no log. Read the renderer for your component type and check its early returns
  against the user's data.

## Reporting back

When you hand back a diagnosis, state:

1. The stage that dropped the component, and the evidence (query result, log line, response).
2. Stages you ruled out, and how.
3. The fix, and who owns it (campaign author, frontend surface owner, or Conductor platform).
4. Anything you could not verify (for example app-only behavior you could not reproduce).

If you get stuck, ask in `#conductor-messaging-system` with the facts from "Before you start"
and the stages you have ruled out.
