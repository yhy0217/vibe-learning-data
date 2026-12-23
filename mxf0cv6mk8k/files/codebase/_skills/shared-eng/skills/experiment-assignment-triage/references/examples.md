# Experiment Assignment Triage - Examples

Use these as starting points, not copy-paste truth. Always adapt the setting name,
window, surfaces, and identifier type to the specific experiment.

## 1. Check production rollout history first

At Faire, inspect the setting history before looking at click/assignment gaps:

```bash
faire api call "/api/setting/history" --env production --method POST --raw \
  --data '{"setting":"CONNECT_POS_REDIRECT_TO_ONBOARDING_260223","max_revisions":25}' \
  --out /tmp/setting-history.json

jq '.configurations[] | {
  created_at: .created_at.seconds,
  set_by: .configuration.set_by,
  manual: .configuration.is_manual_override,
  values: (.configuration.values // [])
}' /tmp/setting-history.json
```

Questions to answer:

- Was the experiment actually at `100%` for the entire analysis window?
- Did the audience change (for example `default` -> `WebOnly`)?
- Was there a gradual rollout stage change during the window?
- Was there a manual override that superseded the code config?

## 2. Get raw assignment counts from Snowflake

Assignments usually live in `analytics.kinesis.setting_assignments`:

```sql
SELECT
  bucket_name,
  COUNT(*) AS assignments,
  COUNT(DISTINCT identifier) AS distinct_identifiers
FROM analytics.kinesis.setting_assignments
WHERE setting_name = 'CONNECT_POS_REDIRECT_TO_ONBOARDING_260223'
  AND created_at >= '2026-04-13 00:00:00'
  AND created_at < '2026-04-28 00:00:00'
  AND NOT is_pretest
GROUP BY 1
ORDER BY assignments DESC;
```

Notes:

- `identifier` may be a retailer token, user token, session token, or other experiment ID.
- Do not compare assignment `identifier`s to click `USER_ID`s until you confirm the setting identifier type in code.

## 3. Discover broad PETE view taxonomy before narrowing

Start broad enough to see what containers and components are producing
impressions:

```sql
SELECT
  PARSE_JSON(TOKEN2):message_container_definition::string AS message_container_definition,
  PARSE_JSON(TOKEN2):component_type::string AS component_type,
  COUNT(*) AS impressions,
  COUNT(DISTINCT RETAILER_ID) AS distinct_retailers
FROM analytics.kinesis.events
WHERE EVENT_KEY = 'product_messaging-retailer_message_view_event-action_category_impression'
  AND PARSE_JSON(TOKEN2):feature_name::string = 'POS_INTEGRATION'
  AND CLIENT_CREATED_AT >= '2026-04-13 00:00:00'
  AND CLIENT_CREATED_AT < '2026-04-28 00:00:00'
GROUP BY 1,2
ORDER BY impressions DESC;
```

This is a discovery query only. Do not use it for final conclusions unless every
row actually belongs to the experiment.

## 4. Discover broad PETE click taxonomy before narrowing

Start broad enough to see what containers/components are in play:

```sql
SELECT
  PARSE_JSON(TOKEN2):message_container_definition::string AS message_container_definition,
  PARSE_JSON(TOKEN2):component_type::string AS component_type,
  COUNT(*) AS clicks,
  COUNT(DISTINCT USER_ID) AS distinct_users
FROM analytics.kinesis.events
WHERE EVENT_KEY = 'product_messaging-retailer_message_click_event-action_category_click'
  AND PARSE_JSON(TOKEN2):feature_name::string = 'POS_INTEGRATION'
  AND CLIENT_CREATED_AT >= '2026-04-13 00:00:00'
  AND CLIENT_CREATED_AT < '2026-04-28 00:00:00'
GROUP BY 1,2
ORDER BY clicks DESC;
```

This is a discovery query only. Do not use it for final conclusions unless every row actually belongs to the experiment.

## 5. Build an apples-to-apples click query

Narrow to the surfaces/components that actually call the assignment helper:

```sql
SELECT
  COUNT(*) AS clicks,
  COUNT(DISTINCT RETAILER_ID) AS distinct_retailers
FROM analytics.kinesis.events
WHERE EVENT_KEY = 'product_messaging-retailer_message_click_event-action_category_click'
  AND PARSE_JSON(TOKEN2):feature_name::string = 'POS_INTEGRATION'
  AND APP_IDENTIFIER = 'web-retailer'
  AND APP_OS = 'web'
  AND CLIENT_CREATED_AT >= '2026-04-15 00:00:00'
  AND CLIENT_CREATED_AT < '2026-04-28 00:00:00'
  AND (
    PARSE_JSON(TOKEN2):message_container_definition::string = 'MESSAGE_CONTAINER_SETUP_GUIDE_MODAL'
    OR (
      PARSE_JSON(TOKEN2):message_container_definition::string = 'MESSAGE_CONTAINER_ORDERS_PAGE_TOP'
      AND PARSE_JSON(TOKEN2):component_type::string = 'ORDERS_PAGE_POS_BANNER'
    )
  );
```

Checklist:

- audience scope matches the setting (`WebOnly`, geo, etc.)
- date window matches the actual rollout state
- component/container is a real assignment surface
- distinct key matches assignment semantics

## 6. Split a shared taxonomy by component type and bucket

Use this when control and treatment both log the same `feature_name` on the same
page, but one branch uses a standardized banner and the other uses a legacy
logger or companion banner.

```sql
WITH bucketed_retailers AS (
  SELECT
    r.id AS retailer_id,
    CASE
      WHEN sa.bucket_name = 'retailer-web-treatment' THEN 'treatment'
      WHEN sa.bucket_name = 'retailer-web-control' THEN 'control'
    END AS xp_bucket
  FROM analytics.kinesis.setting_assignments sa
  JOIN analytics.canonical.retailers r ON r.token = sa.identifier
  WHERE sa.setting_name = 'ORDER_CONFIRMATION_BANNER_STANDARDIZATION_260310'
    AND NOT sa.is_pretest
    AND sa.bucket_name IN ('retailer-web-control', 'retailer-web-treatment')
  QUALIFY ROW_NUMBER() OVER (PARTITION BY sa.identifier ORDER BY sa.created_at DESC) = 1
),
post_order_pos_views AS (
  SELECT
    retailer_id,
    PARSE_JSON(token2):component_type::string AS component_type
  FROM analytics.kinesis.events
  WHERE event_key = 'product_messaging-retailer_message_view_event-action_category_impression'
    AND app_identifier = 'web-retailer'
    AND app_os = 'web'
    AND client_created_at >= '2026-04-23 17:00:09'
    AND PARSE_JSON(token2):message_container_definition::string = 'MESSAGE_CONTAINER_POST_ORDER_PAGE_HEADER'
    AND PARSE_JSON(token2):feature_name::string = 'POS_INTEGRATION'
)
SELECT
  b.xp_bucket,
  COALESCE(v.component_type, 'NULL') AS component_type,
  COUNT(*) AS impressions,
  COUNT(DISTINCT v.retailer_id) AS retailers
FROM post_order_pos_views v
JOIN bucketed_retailers b ON b.retailer_id = v.retailer_id
GROUP BY 1,2
ORDER BY 1,2;
```

Interpretation:

- `USER_ACTION_BANNER` often indicates the standardized banner path.
- `COMPONENT_TYPE_UNKNOWN` can indicate a legacy benefits logger or companion banner.
- If one bucket has extra volume in a different `component_type`, inspect the
  render path in code before calling it a weighting or logging bug.

## 7. Split before vs after full rollout

If rollout changed during the analysis window, split clicks by rollout stage:

```sql
SELECT
  CASE
    WHEN client_created_at < '2026-04-13 16:32:03' THEN 'before-rollout'
    WHEN client_created_at < '2026-04-13 16:34:29' THEN 'rollout-1pct'
    WHEN client_created_at < '2026-04-14 13:20:55' THEN 'rollout-10pct'
    ELSE 'rollout-100pct'
  END AS rollout_period,
  COUNT(DISTINCT retailer_id) AS distinct_clicked_retailers
FROM analytics.kinesis.events
WHERE EVENT_KEY = 'product_messaging-retailer_message_click_event-action_category_click'
  AND PARSE_JSON(TOKEN2):feature_name::string = 'POS_INTEGRATION'
GROUP BY 1
ORDER BY distinct_clicked_retailers DESC;
```

This often explains most of the apparent gap.

## 8. Join clicked retailers to assignment history

For residual gaps, compare clicked retailers to their first assignment timestamp:

```sql
WITH all_assignments AS (
  SELECT identifier AS retailer_token, MIN(created_at) AS first_assigned_at
  FROM analytics.kinesis.setting_assignments
  WHERE setting_name = 'CONNECT_POS_REDIRECT_TO_ONBOARDING_260223'
    AND NOT is_pretest
  GROUP BY 1
),
clicked_retailers AS (
  SELECT DISTINCT retailer_id
  FROM analytics.kinesis.events
  WHERE EVENT_KEY = 'product_messaging-retailer_message_click_event-action_category_click'
    AND PARSE_JSON(TOKEN2):message_container_definition::string = 'MESSAGE_CONTAINER_SETUP_GUIDE_MODAL'
    AND APP_IDENTIFIER = 'web-retailer'
    AND APP_OS = 'web'
    AND CLIENT_CREATED_AT >= '2026-04-15 00:00:00'
    AND CLIENT_CREATED_AT < '2026-04-28 00:00:00'
)
SELECT
  CASE
    WHEN a.first_assigned_at < '2026-04-13 00:00:00' THEN 'assigned_before_window'
    WHEN a.first_assigned_at >= '2026-04-13 00:00:00'
      AND a.first_assigned_at < '2026-04-28 00:00:00' THEN 'assigned_in_window'
    ELSE 'no_assignment_found'
  END AS assignment_status,
  COUNT(*) AS distinct_clicked_retailers
FROM clicked_retailers c
JOIN analytics.canonical.retailers r ON r.id = c.retailer_id
LEFT JOIN all_assignments a ON a.retailer_token = r.token
GROUP BY 1
ORDER BY 2 DESC;
```

## 9. Split residuals by device class

If a residual remains, check whether it is actually surface-specific or client-specific:

```sql
SELECT
  CASE
    WHEN user_agent ILIKE '%iPhone%' OR user_agent ILIKE '%Android%' OR user_agent ILIKE '%Mobile%'
      THEN 'mobile_web_or_webview'
    ELSE 'desktop_web'
  END AS ua_class,
  COUNT(DISTINCT retailer_id) AS clicked_retailers
FROM analytics.kinesis.events
WHERE EVENT_KEY = 'product_messaging-retailer_message_click_event-action_category_click'
  AND PARSE_JSON(TOKEN2):message_container_definition::string = 'MESSAGE_CONTAINER_SETUP_GUIDE_MODAL'
  AND APP_IDENTIFIER = 'web-retailer'
  AND APP_OS = 'web'
GROUP BY 1;
```

Webview-like heuristics can be layered on top:

```sql
CASE
  WHEN user_agent ILIKE '%FB_IAB%' THEN 'facebook_in_app_browser'
  WHEN user_agent ILIKE '% wv%' OR user_agent ILIKE '%Version/4.0 Chrome%' THEN 'android_webview_like'
  WHEN user_agent ILIKE '%iPhone%' OR user_agent ILIKE '%Mobile Safari%' THEN 'mobile_safari_like'
  ELSE 'other_mobile'
END
```

Treat these as heuristics, not canonical dimensions.

## 10. Lifecycle interpretation

Be careful with causal claims:

- **Weak claim**: "The next line after `handleOnTaskClick()` never ran."
- **Stronger claim**: "The assignment was queued asynchronously and the page lifecycle changed before the delayed send completed."

For click handlers that also close modals, call `_blank`, or navigate:

- React unmount alone usually does **not** stop the current click handler.
- Delayed or throttled assignment is the riskier mechanism.
- Mobile web and embedded webviews are the most suspicious when `_blank` is involved.

## 11. Good final summary structure

Use this shape:

1. Assignment pipeline health
2. Rollout/config explanation for expected gaps
3. Residual gap after full rollout
4. Surface + client class owning the residual
5. Best current hypothesis

Example:

```text
The assignment pipeline is healthy overall.
Most of the earlier gap is explained by rollout timing and audience scope.
After full rollout, the residual issue is concentrated on Setup Guide mobile traffic.
Current best hypothesis is delayed assignment loss during `_blank` / backgrounding lifecycle changes.
```
