---
name: create-in-product-notification
description: Create a new retailer in-product notification end-to-end using the RetailerUserNotification framework (type/proto, data fetcher, wiring, settings, trigger path, and tests) with reviewer-proven best practices.
paths:
  - protos/src/main/proto/indigofair/retailer_user_notifications.proto
  - backend/backend-retailers/**/retailers/notifications/**
  - core/core-retailers/**/retailers/notifications/**
metadata:
  id: e9afbe8b-781f-4d68-b1c6-4b2dd4f1b6dc
  version: 4
  product_area: RETAILER_NOTIFICATIONS
---

# In-Product Notification Skill (Retailer)

Use this skill when adding a **new retailer in-product notification** backed by `RetailerUserNotification`.

## When to use

Trigger this skill for requests like:

- "add a new in-product notification"
- "add a new retailer notification/nudge"
- "create a new RetailerUserNotificationType"
- "show a new notification in notification center"
- "create a new dismissable notification banner in the retailer notifications tray"

Do **not** use this skill for:

- Braze/email/push-only notifications (use `braze-event-senders` or mobile push flows)
- Brand homepage banners not backed by `RetailerUserNotification`

---

## Pre-flight checklist (ask/confirm first)

1. **Audience + ownership**
   - Retailer owner only, sub-users too, or both?
   - Which product area owns this notification?
2. **UX contract**
   - Copy, style (`INFO` vs `ACTION`), priority (`NORMAL` vs `HIGH`)
   - CTA path/url, open in new tab, dismiss-on-click behavior
3. **Eligibility contract**
   - Exact business predicates (country/state, reseller status, role, lifecycle state, etc.)
   - Negative cases (who should _not_ see it)
4. **Trigger point**
   - Which event/listener/job/service creates or updates the notification?
5. **Notification identity semantics**
   - Parent token (if any), idempotence behavior, and whether "one active notification at a time" is desired
6. **Rollout plan**
   - Which settings lists should include this type in staging/prod?
7. **Design governance**
   - Ensure it is listed in the notification XP/master library process used by `be-notifications-owners`.

---

## Source-of-truth files

- Proto enum/message definitions:
  - `protos/src/main/proto/indigofair/retailer_user_notifications.proto`
- Backend type metadata:
  - `core/core-retailers/core-retailers-api/src/main/kotlin/com/faire/retailers/notifications/RetailerUserNotificationType.kt`
- Notification manager + refresh/update flow:
  - `backend/backend-retailers/src/main/kotlin/com/faire/retailers/notifications/RealRetailerUserNotificationManager.kt`
  - `backend/backend-retailers/src/main/kotlin/com/faire/retailers/notifications/RetailerUserNotificationAdapter.kt`
- Data fetcher bindings:
  - `backend/backend-retailers/src/main/kotlin/com/faire/retailers/notifications/RetailerUserNotificationModule.kt`
- Settings gates:
  - `core/core-retailers/core-retailers-settings/src/main/kotlin/com/faire/retailers/notifications/RetailerUserNotificationSetting.kt`
  - `core/core-retailers/core-retailers-settings/src/settingsValues/kotlin/com/faire/retailers/notifications/RetailerUserNotificationSettingConfigurationModule.kt`
- API surface (if needed):
  - `backend/backend-retailers/src/main/kotlin/com/faire/retailers/notifications/RetailerUserNotificationsApi.kt`

---

## Implementation playbook

### 1) Add the notification enum in proto

Update `RetailerUserNotificationType` in `retailer_user_notifications.proto`.

Rules:

- Append a **new** enum value number.
- Never reuse/renumber existing values.
- For existing types being retired, deprecate/reserve per compatibility rules.
- Keep naming explicit and feature-descriptive.

### 2) Add backend notification type metadata

Update `RetailerUserNotificationType.kt` with:

- `protoType`
- `group`
- `parentTokenType` (if applicable)
- behavior flags (for example `doNotCreateNewNotificationIfActiveEntityExist`, `notificationDismissOnClick`, `notificationOpenLinkInNewTab`, etc.)

Best practice from reviews:

- Prefer typed parent-token validation where possible.
- Avoid "skip validation" style escapes unless absolutely required by legacy constraints.

### 3) Implement a `RetailerUserNotificationDataFetcher`

Create `.../notifications/data/<YourNotification>DataFetcher.kt` implementing:

```kotlin
interface RetailerUserNotificationDataFetcher {
    fun getNotificationData(supportedInfo: SupportedInfoForNotification): RetailerUserNotificationData?
}
```

Guidance:

- Return `null` when ineligible / nothing to show.
- Build message via `StringProperties` keys (localized text).
- Set style/priority intentionally (`INFO`/`ACTION`, `NORMAL`/`HIGH`).
- Parse `supportedInfo.serializedData` deliberately; for impossible states, prefer fail-fast behavior over silent swallowing.

### 4) Bind the fetcher in `RetailerUserNotificationModule`

Add a map binding in `bindNotificationDataFetchers()`:

```kotlin
addBinding(RetailerUserNotificationType.YOUR_TYPE).to<YourNotificationDataFetcher>()
```

### 5) Wire trigger call site (critical)

Invoke notification creation/update from a real business flow (listener/service/job).

Best practice from historical PR feedback:

- Do not leave manager/fetcher "wired but unused".
- Ensure a production path actually calls the new notification code.
- Put cheap gates first (e.g., settings) before expensive DB calls.

### 6) Rollout configuration in settings

Update notification lists in `RetailerUserNotificationSettingConfigurationModule.kt`, typically:

- `ELIGIBLE_NOTIFICATIONS_TO_CREATE`
- `ACTIVE_NOTIFICATIONS_TO_SHOW`
- Optional platform-specific add-ons:
  - `ADDITIONAL_ACTIVE_NOTIFICATIONS_TO_SHOW_ON_WEB`
  - `..._ON_IOS`
  - `..._ON_ANDROID`
  - `..._ON_MOBILE_APP`

### 7) Add localization keys

Add user-facing strings to the `backend-retailers` bundle, next to the existing `retailer_user_notification.*` keys:

- `backend/backend-retailers/src/main/resources/backend_retailers/strings_en.properties`

Important:

- Do not add them to `core-localization-api`'s `strings_en.properties`; it is closed to new product strings (see `core/core-localization/core-localization-api/README.md`).
- Only edit English source manually; translation automation handles other locales.

### 8) API/proto field changes (only if needed)

If you add new notification fields (for example a new timestamp), keep names concise and consistent with existing context (for example `nudgeDismissedAt`).

Update:

- proto message field
- adapter mapping
- persistence/entity fields
- API behavior/tests

### 9) Transaction and refresh safety

Reviewer-proven rule:

- **Never call external services/HTTP inside DB transactions**.

For refresh flows, follow current pattern:

- fetch DB state in `callPrimaryReadOnly`
- compute latest data outside transaction when possible
- write back in a separate write transaction

### 10) Resolving notifications (how it is usually done)

In this framework, "resolve" usually means one of these:

1. **User-driven resolution** (notification remains valid until user action)

   - Dismiss: `RetailerUserNotificationManager.dismissNotification(...)`
   - Click/view event recording: `clickNotification(...)`, `viewNotification(...)`
   - Nudge-only dismissal (keep notification, hide nudge): `dismissNotificationNudge(...)`

2. **System-driven resolution** (business condition no longer true)

   - If you have enough context to identify specific active rows by type/parent/user:
     - `deleteNotifications(...)` / `deleteOwnerAndSubUserNotifications(...)`
   - If your notification is data-driven by a fetcher:
     - Prefer `maybeUpdateOrDeleteNotifications(...)`
     - This updates existing notifications when still relevant and deletes them when the fetcher returns `null`.

3. **Alert-banner-oriented legacy path**
   - Existing alert-banner migrations often use
     `AlertBannerOrientedRetailerUserNotificationService.resolveNotification(...)`
   - For new work, prefer direct `RetailerUserNotificationManager` flows unless you are explicitly in an alert-banner migration.

Practical guidance:

- Resolve in the **same domain flow** that determines eligibility loss (event listener/service/job).
- For owner + sub-user mirrored notifications, resolve both consistently (for example, via owner-and-sub-user manager methods).
- Keep resolution idempotent: repeated calls should not create inconsistent state.
- Add tests for both "created then resolved" and "already resolved/no-op" behavior.

---

## Testing requirements

Load `kotlin-testing` and choose unit / component / integration levels there. Do not default every
scenario to `integrationTest`.

Prefer designing fetchers and managers so eligibility and resolution are component-testable (real
collaborators, no HTTP). Keep integration coverage for true API / framework wiring only (for
example optional `RetailerUserNotificationsApiTest` or notification-center ingress smoke when
HTTP/UserTester wiring is what must be proven).

Use `RetailerUserNotificationTestHelper` (or seeders/fixtures) after the level is chosen.

---

## PR-review lessons baked into this skill

From historical notification PRs and review threads:

- Ensure **real trigger call sites** exist (not just framework wiring).
- Keep notification-method naming explicit (avoid ambiguous create/delete overload intent).
- Validate eligibility comprehensively (country/state/role/status), not just partial checks.
- Preserve important payload/state fields when copying/updating notification wire objects.
- Keep tag/product-area attribution consistent with notification ownership conventions.

---

## Validation commands (Bazel-first)

`backend/backend-retailers` has `BUILD.bazel`; prefer Bazel:

```bash
bazel build //backend/backend-retailers/src/main/kotlin:backend_retailers --config=remote_cache
bazel test //backend/backend-retailers/src/test/kotlin/com/faire/retailers/notifications:backend_retailers_test --config=remote_cache
```

For integration coverage:

```bash
bazel test //backend/backend-retailers/src/integrationTest/kotlin/com/faire/retailers/notifications/... \
  --config=faire_remote_executor --test_filter='*YourNotification*Test'
```

If proto changed, also build relevant proto targets in `protos/src/main/proto/indigofair`.

---

## Completion checklist

- [ ] New proto enum value added correctly
- [ ] New backend `RetailerUserNotificationType` entry configured
- [ ] New data fetcher implemented
- [ ] Fetcher bound in `RetailerUserNotificationModule`
- [ ] Trigger path wired to a real production flow
- [ ] Settings rollout lists updated
- [ ] Strings added to `backend_retailers/strings_en.properties`
- [ ] Tests follow `kotlin-testing` levels (unit/component for fetcher/eligibility; integration only for API/wiring)
- [ ] Bazel build/tests pass for touched targets
