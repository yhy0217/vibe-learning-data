---
name: datadog-metric-terraform
description: Write or edit datadog_metric_tag_configuration Terraform resources following Faire's file routing conventions and HCL patterns. Use when onboarding a new metric, adding/removing percentiles, or excluding/including tags.
version: 1.0.0
metadata:
  product_area: PLATFORM
---

# Datadog Metric Terraform Configuration

Write or edit `datadog_metric_tag_configuration` Terraform resources following Faire's file routing conventions and HCL patterns.

## When to Use

- Onboarding a new Datadog metric into Terraform tag management
- Adding or removing percentiles on an existing metric
- Excluding or including a tag from a metric's configuration
- Any modification to `datadog_metric_tag_configuration` resources

## Required Inputs

- **metric_name**: fully-qualified Datadog metric name (e.g. `faire.checkout.order_placed`)
- **metric_type**: one of `gauge`, `count`, `distribution`, `rate`
- **action**: one of `onboard_metric`, `add_percentiles`, `remove_percentiles`, `exclude_tag`, `include_tag`
- **is_integration_metric** (optional, default `false`): whether this is a Datadog integration metric
- **tag_name** (required for `exclude_tag` / `include_tag`): the tag to add or remove

## Directory Layout

```bash
PLATFORM_CONFIGS="${REPO_ROOT:-$(git rev-parse --show-toplevel)}"
METRIC_TAGS_DIR="$PLATFORM_CONFIGS/infra/terraform/platform/datadog-metric-tags"
FRONTEND_METRIC_TAGS_DIR="$PLATFORM_CONFIGS/infra/terraform/web_platform/frontend-datadog-metric-tags"
```

`REPO_ROOT` is set by the SamurAI runtime after cloning. When testing locally, set it manually: `export REPO_ROOT=/path/to/platform-configs`.

## Resolve & Check: Determine Managed State

Search **both** metric tag directories for an **exact** match on the metric name. The metric name always appears as a quoted string in HCL — search with surrounding quotes to avoid false positives:

```bash
grep -rl '"<metric_name>"' "$METRIC_TAGS_DIR" "$FRONTEND_METRIC_TAGS_DIR" --include="*.tf"
```

If more than one file matches, read each to confirm the match is for `metric_name = "<metric_name>"` and not an incidental string (e.g. a comment). Discard false positives.

**Routing based on results:**

| Found? | Action           | Outcome                                                            |
| ------ | ---------------- | ------------------------------------------------------------------ |
| Yes    | `onboard_metric` | Skip — metric already managed. Use a targeted edit action instead. |
| Yes    | any edit action  | Use `existing_file` for targeted edit                              |
| No     | `onboard_metric` | Proceed with new block creation                                    |
| No     | any edit action  | Automatically switch to `onboard_metric` flow                      |

## File Routing Decision Tree (New Metrics Only)

Skip this section if editing an existing metric — use the file where the block already lives. Run the `Resolve & Check` grep above first.

`$METRIC_TAGS_DIR` contains 8 peer stacks, each a Spacelift project. Routing is by **semantic bucket**, not alphabetical range.

### Frontend metrics

If the first segment of the metric name is `nx`, OR the second segment is `nx` (e.g. `faire.nx.frontend.*`): → `$FRONTEND_METRIC_TAGS_DIR/frontend_metrics.tf`. Stop.

### Backend metrics — bucket selection

Look at the metric prefix and pick the bucket. The list is exhaustive; if a metric prefix is genuinely new (not already managed in any stack), default to `platform/` and call out the new prefix in the PR description so future metrics in the same family route consistently.

| Bucket directory | Metric prefixes routed here                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| ---------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `pete/`          | `faire.pete.*` only                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| `runnable/`      | `faire.runnable.*` only                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| `finance/`       | `faire.brand_orders.*`, `faire.checkout.*`, `faire.transaction.*`, `faire.risk.*`, `faire.shipments.*`, `faire.carts.*`, `faire.cart_*`, `faire.retailers.*`, `retailers.*`, `faire.real_shipping_cost_estimator.*`, `faire.brand_shipping_windows_per_estimate_call`, `faire.shop_integration.*`, `faire.product*`, `faire.brand*`, `faire.apparel_retailer.*`, `faire.logged_out_page.*`, `faire.signup.*`, `faire.login*`, `faire.auth.*`, `faire.session_data_lookup.*`, `session.*`, `faire.anti_abuse.*`, `faire.RetailerOfflineIdDynamoBackedDataProvider`, `faire.RetailerHistoricEngagementProductDataProvider`, `faire.PreScrapedRetailerProfilesDynamoBackedDataProvider`, `faire.stripe_tax_api.*`, `faire.easypost_client.*`, `faire.insider.*`, `faire.seo.*`, `faire.layout.*`, `faire.brand_page_ranker.*`                                                     |
| `search-ai/`     | `faire.search.*`, `faire.ads*`, `faire.inference*`, `faire.knowledge_graph.*`, `faire.queryContextRealTimeInference`, `faire.query_transformer.*`, `faire.query.*`, `faire.recommendation.*`, `faire.post_order_recommender.*`, `faire.post_ranking_cache.*`, `faire.brand_page_search_suggestions`, `faire.deep_learning.*`, `deep_learning.*`, `xgboost.*`, `pmml.*`, `brand_similarity_score`, `faire.vendor_matching.*`, `faire.encoding_serializer.*`, `faire.layout_compiler.*`, `faire.audience_profile.*`, `FeaturesComputeJobHandler*`                                                                                                                                                                                                                                                                                                                                |
| `platform/`      | `faire.event.*`, `faire.flare.*`, `faire.producer_runtime.*`, `faire.http.*`, `faire.servlet.*`, `faire.executors.*`, `faire.weighted_task_executor.*`, `faire.concurrency.*`, `faire.aws.*`, `faire.web*`, `faire.kafka.*`, `faire.firehose.*`, `confluent_cloud.*`, `faire.config_vars.*`, `faire.devx.*`, `faire.settings.*`, `faire.ratelimit.*`, `faire.external_api.*`, `faire.enigma_graphql_client.*`, `faire.firecrawl.*`, `faire.filter.*`, `faire.fairesync.*`, `faire.hive.*`, `faire.integration.*`, `faire.jobs.*`, `faire.nexus.*`, `faire.next.*`, `faire.operation.*`, `faire.request.*`, `faire.application.*`, `faire.action_scope.*`, `faire.trunk.*`, `faire.slo.*`, `faire.instagram.*`, `faire.ai.bridge.*`, `faire_geo_ip_address_lookup_success_failure_count`, `misk.*`, `executor.*`, `backfila.*`, `leases.*`, `jetty.*`, `netty.*`, `sync_task.*` |
| `data-stores/`   | `faire.cache.*`, `faire.caffeine.*`, `faire.redis.*`, `faire.redis_only_cache.*`, `faire.elasticsearch.*`, `faire.scylla.*`, `faire.dynamodb.*`, `faire.dynamo_setting_change_events.*`, `faire.persistence.*`, `faire.hikari.*`, `faire.wire_cache`, `faire.loading_cache.*`, `lettuce.*`, `RealDynamoDBClient.*`, `SettingsCache*`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| `ci-test/`       | `testing.*`, `test.*`, `buildkite.*`, `buildbuddy_*`, `sandbox_client_wait_sandbox_duration`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| `marketing/`     | `faire.comms_planner.*`, `faire.comms.*`, `faire.email.*`, `faire.messenger.*`, `faire_direct.*`, `faire.crm.*`, `braze.*`, `faire.brand_orders.emails.*`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |

### Within the chosen bucket directory

```bash
ls "$METRIC_TAGS_DIR/<bucket>/"
# main.tf  tofu_backend.tf  tag_rules.tf  percentiles.tf  locals.tf  ...
```

- If `metric_type == "distribution"` AND `action == "add_percentiles"`: append to `percentiles.tf`.
- Otherwise: append to `tag_rules.tf`.
- The exception is `pete/`, where everything historically lives in `pete_metrics.tf`. Append there for `faire.pete.*` metrics.
- If your block needs a shared tag list local that already exists in the bucket's `locals.tf`, reference it. **Never create a new local.** If you need new shared tags, inline them.

**The correct resource block content is the top priority.** If in doubt, append to the most appropriate existing `.tf` file rather than creating anything new.

## Resource Label Derivation

Replace ALL non-alphanumeric characters (`.`, `-`) with `_`, then lowercase the entire string.

```text
"faire.checkout.order_placed"                → faire_checkout_order_placed
"faire.search.realtimeCompositeSearcher.foo" → faire_search_realtimecompositesearcher_foo
"lettuce.command.firstresponse"              → lettuce_command_firstresponse
"faire_direct.send_time.hours_delay"         → faire_direct_send_time_hours_delay
```

## Default Tag Configuration

Differs by target file:

- **Platform metrics** (`$METRIC_TAGS_DIR/**`):
  `exclude_tags_mode = true`, `tags = ["dd_dedupe_id"]`
  Do not add, remove, or guess any other tags — this is the fixed default.

- **Frontend metrics** (`$FRONTEND_METRIC_TAGS_DIR/frontend_metrics.tf`):
  `exclude_tags_mode = false`, `tags = local.frontend_include_tags`
  This is an allowlist (include) mode. The `local.frontend_include_tags` local is already defined in that file — reference it rather than inlining tag values.
  Exception: if the metric has a unique tag set not covered by `local.frontend_include_tags`, inline the tags list instead (as done for `faire.nx.frontend.lines_of_code`).

## Writing a New Terraform Block

Always include an `import` block. Safe no-op if no tag config exists yet in Datadog — Terraform will create the configuration on first apply.

### Derived Values

**`include_percentiles`** (distribution metrics only):

- `true` if `metric_type == "distribution"` AND `action == "add_percentiles"`
- `false` if `metric_type == "distribution"` AND action is anything else
- Field omitted entirely for `gauge`, `count`, `rate`

**Guard checks** — if any fails, skip with the reason:

- `action == "add_percentiles"` AND `metric_type != "distribution"`: "Cannot add percentiles: only valid for distribution metrics"
- `action == "remove_percentiles"` AND `metric_type != "distribution"`: "Cannot remove percentiles: only valid for distribution metrics"
- `is_integration_metric == true` AND action is NOT `add_percentiles` or `remove_percentiles`: "Integration metrics are managed by Datadog. Only percentiles can be enabled or disabled."

### Terraform Block Anatomy

```hcl
# IMPORT BLOCK — always required, even for brand-new configs.
import {
  to = datadog_metric_tag_configuration.<RESOURCE_LABEL>
  id = "<METRIC_NAME>"
}

resource "datadog_metric_tag_configuration" "<RESOURCE_LABEL>" {
  # required — exact Datadog metric name string
  metric_name = "<METRIC_NAME>"

  # required — one of: "gauge", "count", "distribution", "rate"
  metric_type = "<METRIC_TYPE>"

  # required — always true (exclusion list) for new platform metrics
  exclude_tags_mode = true

  # required — sorted alphabetically; always ["dd_dedupe_id"] for new platform metrics
  tags = [
    "dd_dedupe_id",
  ]

  # conditional — distribution metrics ONLY; omit for gauge/count/rate
  include_percentiles = <true|false>

  # conditional — count and rate ONLY; omit for distribution and gauge
  aggregations {
    time  = "sum"
    space = "sum"
  }

  # conditional — gauge metrics ONLY; prevents perpetual plan diff
  lifecycle {
    ignore_changes = [aggregations]
  }
}
```

### All Metric Configuration Scenarios

#### Scenario 1 — count/rate (standard default)

```hcl
import {
  to = datadog_metric_tag_configuration.faire_checkout_order_placed
  id = "faire.checkout.order_placed"
}

resource "datadog_metric_tag_configuration" "faire_checkout_order_placed" {
  metric_name       = "faire.checkout.order_placed"
  metric_type       = "count"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]
  aggregations {
    time  = "sum"
    space = "sum"
  }
}
```

→ File: `tag_rules.tf`

#### Scenario 2 — distribution, percentiles disabled

```hcl
import {
  to = datadog_metric_tag_configuration.faire_search_bi_supply_validation_distribution
  id = "faire.search.bi_supply_validation.distribution"
}

resource "datadog_metric_tag_configuration" "faire_search_bi_supply_validation_distribution" {
  metric_name         = "faire.search.bi_supply_validation.distribution"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = false
}
```

→ File: `tag_rules.tf`
→ No `aggregations` block

#### Scenario 3 — distribution, percentiles enabled

```hcl
import {
  to = datadog_metric_tag_configuration.faire_transaction_run_duration_ms
  id = "faire.transaction.run.duration_ms"
}

resource "datadog_metric_tag_configuration" "faire_transaction_run_duration_ms" {
  metric_name         = "faire.transaction.run.duration_ms"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true
}
```

→ File: `percentiles.tf` (ANY metric with `include_percentiles = true` goes here)
→ No `aggregations` block

#### Scenario 4 — gauge metric (always needs lifecycle block)

```hcl
import {
  to = datadog_metric_tag_configuration.test_metric_ingestion_dedupe_positive
  id = "test.metric_ingestion.dedupe.positive"
}

resource "datadog_metric_tag_configuration" "test_metric_ingestion_dedupe_positive" {
  metric_name       = "test.metric_ingestion.dedupe.positive"
  metric_type       = "gauge"
  exclude_tags_mode = true
  tags = [
    "dd_dedupe_id",
  ]

  lifecycle {
    ignore_changes = [aggregations] # stop the perpetual diff on a deprecated field
  }
}
```

→ File: `tag_rules.tf`
→ No `aggregations` block, no `include_percentiles` field

#### Scenario 5 — Integration metric (is_integration_metric = true)

For Datadog integration metrics, Datadog owns the tag configuration. We can only manage `include_percentiles`. Use the default tag values and `lifecycle` to prevent drift.

Rules:

- Place in whichever bucket subdir the metric semantically belongs to (e.g. `aws.rds.*` → `data-stores/`, `aws.kinesis.*` → `platform/`). The `lifecycle` block — not the file location — is what marks an integration metric.
- `exclude_tags_mode = true`, `tags = ["dd_dedupe_id"]` (defaults — lifecycle prevents drift)
- Add `lifecycle { ignore_changes = [tags, exclude_tags_mode] }`
- `include_percentiles = true` for `add_percentiles`, `false` for `remove_percentiles`
- No `aggregations` block (always distribution)

```hcl
import {
  to = datadog_metric_tag_configuration.aws_rds_cpuutilization
  id = "aws.rds.cpuutilization"
}

resource "datadog_metric_tag_configuration" "aws_rds_cpuutilization" {
  metric_name         = "aws.rds.cpuutilization"
  metric_type         = "distribution"
  exclude_tags_mode   = true
  tags = [
    "dd_dedupe_id",
  ]
  include_percentiles = true

  lifecycle {
    ignore_changes = [tags, exclude_tags_mode] # Datadog manages tag config for integration metrics
  }
}
```

**For already-managed integration metrics** (`is_managed = true`): use the existing targeted edit flow — update `include_percentiles` in the existing block. The `lifecycle` block should already be present; do not modify it.

## Targeted Edits (Existing Metrics Only)

Use the Edit tool. Make exactly one change:

- **`add_percentiles`**: Set `include_percentiles = true`. Do NOT modify `tags`, `exclude_tags_mode`, or any other field. If the stack has a dedicated `percentiles.tf` and the metric lives in a different file, move the entire resource block (including its `import` block) to `percentiles.tf`. Do not create new files.
- **`remove_percentiles`**: Set `include_percentiles = false`.
- **`exclude_tag`**: Add `"<tag_name>"` to the `tags` list if not already present. Keep sorted.
- **`include_tag`**: Remove `"<tag_name>"` from the `tags` list. Never remove `"dd_dedupe_id"`.

Do not reformat or alter any other part of the file.

## Decision Trees

### include_percentiles field

```text
metric_type == "distribution"?
├── YES → include_percentiles field IS valid
│   ├── action is add_percentiles  → write include_percentiles = true  → percentiles.tf
│   └── all other actions          → write include_percentiles = false → tag_rules.tf
└── NO (gauge/count/rate) → NEVER write include_percentiles field
```

### aggregations block

```text
metric_type?
├── "count" or "rate" → ALWAYS include aggregations { time = "sum", space = "sum" }
├── "distribution"    → NEVER include aggregations block
└── "gauge"           → NEVER include aggregations block; DO include lifecycle block
```

### import block

```text
Does the metric exist in Datadog? (confirmed via get_datadog_metrics_search)
├── NO  → SKIP this change — do not create any Terraform resource.
└── YES → always include the import block
          (safe no-op if no tag config exists yet — Terraform creates it on first apply)
```
