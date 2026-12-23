# Conductor debugging: signals, queries, and code map

Companion to the `conductor-debug` skill. Everything here exists today. There is no per-request
"why was this dropped" trace yet, so most stages must be checked by evidence plus reasoning.

## Datadog logs

Conductor logs are tagged `@faire.product_area:conductor`. Monolith logs come from the
`backend-web` service and comms-planner logs from `comms-planner-web`. Filter by
`env:production` or `env:staging2`, and narrow to the test user's requests where possible.

- **Start broad**: `@faire.product_area:conductor status:(warn OR error)` over the time window of
  the repro. Conductor warning and error messages are short and descriptive. To understand one,
  search `backend/backend-conductor` (or `comms-planner`) for the static part of the message and
  read the code that emits it.
- **A setting the campaign depends on**: `@faire.product_area:conductor status:warn
@settingName:<SETTING_NAME>`. Any hit means Conductor could not use that setting, so every
  condition that reads it is false.
- **Requests for app surfaces**: `@http.url_details.path:"/internal/conductor/get-components-by-surface"`.
- **Intelligent prioritization for a user**: `service:comms-planner-web
@action:PrioritizeMessagesAction @http.request.data:*<RETAILER_TOKEN>*`.

## Metrics

Conductor metrics are named `faire.conductor.*` (monolith and comms-planner). Search Datadog for
that prefix, or search the code for `"faire.conductor.` to see what each metric counts and which
tags it has. For example, `faire.conductor.view` counts components the backend served, by
surface and campaign, so a live campaign with zero views is being dropped server-side for
everyone.

## Snowflake

`ANALYTICS.PRODUCTION.CONDUCTOR_COMPONENTS` mirrors the MySQL `conductor_components` rows
(per-user and global) and is close to real time. Use it to check enrollment, dismissal, and
expiry.

`ANALYTICS.PRODUCTION.CONDUCTOR_CAMPAIGNS` holds **Admin-managed campaigns only**. Config Mode
campaigns live in code (`ConductorCampaignRegistry`) and never appear there. Since the migration
to Config Mode, the expected state is **no live rows**: Admin overrides should exist for a few
days at most. A live row means an Admin campaign or override is active and may be shadowing the
config you are debugging:

```sql
select token, name, source_campaign_class_name, feature_name, start_at, end_at, updated_at
from analytics.production.conductor_campaigns
where start_at <= current_timestamp()
  and (end_at is null or end_at > current_timestamp())
order by updated_at desc;
```

Does the user have a row, and is it dismissed or expired?

```sql
select token, conductor_campaign_class_name, conductor_campaign_token, surface, name,
       is_global, start_at, end_at, dismissed_at, dismissed_reason, version, updated_at
from analytics.production.conductor_components
where (user_token = '<USER_TOKEN>' or is_global)
  and conductor_campaign_class_name = '<CampaignClassName>'
order by updated_at desc;
```

How is a campaign's population distributed (are rows being created or auto-dismissed)?

```sql
select surface, is_global, dismissed_reason, count(*) as row_count
from analytics.production.conductor_components
where conductor_campaign_class_name = '<CampaignClassName>'
group by all
order by row_count desc;
```

Which campaigns currently have non-dismissed rows on a surface (who else competes)?

```sql
select conductor_campaign_class_name, conductor_campaign_token, is_global, count(*) as row_count
from analytics.production.conductor_components
where surface = '<SURFACE>'
  and dismissed_at is null
  and start_at <= current_timestamp()
  and (end_at is null or end_at > current_timestamp())
  and (user_token = '<USER_TOKEN>' or is_global)
group by all;
```

How many times has the user recorded a seen-cap milestone?

```sql
select um.retailer_milestone, um.count, um.count_updated_at
from analytics.production.user_milestones um
join analytics.production.users u on u.id = um.user_id
where u.token = '<USER_TOKEN>'
  and um.retailer_milestone = '<MILESTONE>';
```

Inspect a template's eligibility as stored on the row:
`COMPONENT_ELIGIBILITY_CONDITIONS_JSON` and `COMPONENT_VERTICAL` on `CONDUCTOR_COMPONENTS`.

## Intelligent prioritization

On surfaces in `INTELLIGENT_PRIORITIZATION_ENABLED_SURFACES`, the monolith calls comms-planner's
`PrioritizeMessages` RPC (`comms-planner/src/main/kotlin/com/faire/comms_planner/actions/PrioritizeMessagesAction.kt`,
backed by `IntelligentMessagePrioritizer`). It returns the ordered features plus one
`ConductorPrioritizationDecisionEvent` per candidate, carrying `chosenPool`, `selectionSource`
(`SUPPRESSED` means "do not render"), and ML scores. Shadow-suppression surfaces still report
`SUPPRESSED` on the event but render the full ordering.

How to see what happened for a user:

- **Request**: comms-planner access logs include the request body (retailer token, surface,
  candidate features). Search
  `service:comms-planner-web @action:PrioritizeMessagesAction @http.request.data:*<RETAILER_TOKEN>*`.
  If your feature is not in `candidate_features`, it was dropped before prioritization.
- **Decisions**: the monolith sends decisions to Inalytics as the typed client event
  `conductor-retailer_conductor_prioritization_decision_event-action_category_unknown`
  (`ConductorPrioritizationDecisionLogger`), but **only for features that were shown**
  (`ConductorPrioritizationDecisionFilter`). Suppressed or losing candidates are not recorded, and
  there is no known Snowflake table to query for these events.
- **Aggregate**: `faire.conductor.prioritization.*` metrics show selection sources and pools per
  surface, including suppression rates.

## Levers for testing

| Lever                                                       | What it does                                                                           | Caveat                                                         |
| ----------------------------------------------------------- | -------------------------------------------------------------------------------------- | -------------------------------------------------------------- |
| Setting `CONDUCTOR_FEATURE_NAME_OVERRIDE` (a `FeatureName`) | Moves the matching component to the front, on the surface and in `/message-priorities` | Only reorders components that are already eligible             |
| Admin tool Enroll (`POST /api/conductor/campaigns/enroll`)  | Creates a per-user component row                                                       | Skips trigger matching, so it does not prove the trigger works |
| Admin tool Suspend / Create override / Remove override      | Changes which campaign definition is live                                              | Affects all users in that env                                  |
| `?modal_identifier=<componentToken>` on web                 | Loads a specific site-wide modal component by token                                    | Bypasses selection, so it only proves rendering                |
| SDUI Visualizer, Conductor tab                              | Shows the current user's layout per surface                                            | Web only                                                       |
| Setting overrides for the test user                         | Flip feature toggles or experiment arms used by eligibility                            | The setting must exist, or the condition is false for everyone |

## Code map

Backend (`backend/backend-conductor/src/main/kotlin/com/faire/conductor/` unless noted):

| Concern                                 | Location                                                                                                                                                                       |
| --------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| HTTP API                                | `ConductorApi.kt` (`/api/conductor/...`)                                                                                                                                       |
| Server-to-server API                    | `backend/backend-monolith/.../internal_service/InternalConductorApi.kt`                                                                                                        |
| Serving pipeline                        | `RealConductor.renderComponentsBySurface`                                                                                                                                      |
| Enrollment                              | `RealConductor.enrollByTrigger`, `doEnrollUsersInCampaign`, `createComponentForUser`                                                                                           |
| Triggers                                | `event_consumers/`                                                                                                                                                             |
| Active campaign and override resolution | `RealConductorCampaignResolver.kt`                                                                                                                                             |
| Eligibility conditions                  | `ConductorComponentEligibilityChecker.kt`                                                                                                                                      |
| Prioritization                          | `ConductorComponentPrioritizer.kt`, comms-planner `IntelligentMessagePrioritizer.kt`                                                                                           |
| Surface priorities                      | `core/core-localization/core-localization-settings/src/settingsValues/kotlin/com/faire/settings/country_configuration/countries/common/ConductorCommonCountryConfiguration.kt` |
| Renderers and layout                    | `renderers/`, `renderers/ConductorLayout.kt`                                                                                                                                   |
| Config campaign cache (10 minutes)      | `ConductorConfigCampaignCache.kt`                                                                                                                                              |
| Global per-user dismissals              | `ConductorUserStateDynamoDataAccessor.kt` (Dynamo `backend.conductor_user_state`)                                                                                              |
| Campaign configs and registry           | `comms-planner/comms-planner-conductor/comms-planner-conductor-configs/`                                                                                                       |
| Settings used by eligibility            | `core/core-conductor/.../CoreConductorSetting.kt`                                                                                                                              |

Frontend (`Faire-frontend/packages/core/deprecated-retailer-visitor-shared/src/` unless noted):

| Concern                                              | Location                                                                                                            |
| ---------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------- |
| Fetch hook                                           | `features/Conductor/useConductorComponent.ts`                                                                       |
| Site-wide modal and bottom sheet                     | `components/Modals/ConductorModal/ConductorModal.tsx`                                                               |
| Modal arbitration                                    | `stores/ui/__internal__/useGetHighestPriorityModalType.ts`                                                          |
| Top banner feature mapping                           | `components/Notifications/PromoBanner/__internal__/utils/mapConductorToPromoBanners.ts`, `.../siteBannersConsts.ts` |
| SDUI component renderer (silent `null` when missing) | `components/SDUI/__internal__/SDUIComponentRenderer/SDUIComponentRenderer.tsx`                                      |
| SDUI Visualizer                                      | `packages/core/sdui/src/conductor/ConductorVisualizer/`                                                             |
| Admin tool                                           | `packages/admin/admin-eng/src/eng/conductor/` (`/admin2/eng/conductor`)                                             |
