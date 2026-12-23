# Triage Rules — Ads Backend

Decision tree for investigating active Ads backend alerts by root-cause category. Goal: surface causal evidence and safe recovery options quickly — never mutate incidents, settings, or deploys.

## Output principles (all categories)

- **Concise** — short bullets and links. Do not use tables. Give only the signals that prove or falsify the root cause and the real impact.
- **Scoped** — filter every Datadog query to `env:production` and the alerting `region`, `surface` / `screen`, or `retrieval_purpose`.
- **Bounded** — every query uses only the services, metrics, log signatures, and time ranges in this file, Snowflake queries within [tools-reference.md § Snowflake](tools-reference.md#snowflake), and values from the verified alert. Do not search logs, spans, or tables by other free text, or by retailer, brand, user, order, or email. Report aggregates, not raw records.
- **Actionable** — every finding maps to a concrete recommendation + link using [triage-alert.md § 7](../subskills/triage-alert.md#7-output).

## Services in scope

Confirmed from Datadog Service Catalog, PagerDuty, and `ads-server/docs/c4-diagrams/structurizr/workspace.dsl`:

| Datadog `service`                    | PD service                     | Online ads delivery role                                                                                                                                                                                                                                                       | Primary `Faire/backend` paths                                                                 |
| ------------------------------------ | ------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | --------------------------------------------------------------------------------------------- |
| `ads-server-web` (`ads-server`)      | `PORMKDU`                      | 11-stage `RunAdsAuction` & `RunShadowAuction` gRPC engine, GSP formula writes/reads (DynamoDB `ads-server.ads_impression_to_price.production`), budget-tracker cache reads (`redis.production-ads-server-sv2` + CRDB `prod-ads-server`), `ads-auction-result-events` publisher | `ads-server/ads-serving/`                                                                     |
| `ads-server-worker`                  | `PORMKDU`                      | Kafka consumers (`ads-pricing-merged-events` group `ads-server-us-east-1`, `ad-click-events`, `budget_plans_changes`), SQS job handlers, cron tasks                                                                                                                            | `ads-server/`                                                                                 |
| `search-web`                         | `PORMKDU` (ads monitors)       | Ads pipeline orchestrator: ES candidate retrieval, targeting & OOB Redis filters, `inference-web` calls, `RunAdsAuction` caller, slotting, and publisher for `ads-slotting-events`, `ads-ranker-shadow-scoring`, and `shadow-auction-candidate-events`                         | `search/src/main/kotlin/com/faire/search/ads/`, `core/core-adlib/`, `core/core-ads-slotting/` |
| `search-worker`                      | `PORMKDU` (ads monitors)       | Async shadow scoring Kafka consumers: `AdsRankerShadowScoringEventConsumer` (`ads-ranker-shadow-scoring`) and `ShadowAuctionCandidateEventConsumer` (`shadow-auction-candidate-events`)                                                                                        | `search/src/main/kotlin/com/faire/search/ads/`                                                |
| `inference-web` / `inference-worker` | `PORMKDU` (ads model monitors) | ML scoring (`pCTR`, `pCTO`, `pOV`, relevance, `AdsLogOnly`, XGBoost fallback) backed by SageMaker `ads*` endpoints, ScyllaDB feature store, and `inference` Redis _(co-owned with ML Platform & Discovery Infra)_                                                              | `inference/src/main/kotlin/`                                                                  |
| `backend-web` / `backend-worker`     | `PGSLJ51`                      | Legacy monolith endpoints, SQS jobs, and Kafka consumers tagged `@TagProductArea(ProductArea.ADS)` (`faire.oncall:ads`)                                                                                                                                                        | `backend/`                                                                                    |

## Real impact check

Run on **every** alert before recommending severity escalation or kill switches:

1. **Ads delivery & revenue**:
   - **Slotted ads ratio**: `sum:faire.ads_slots.count{env:production,outcome:ad_slotted} by {platform,screen}.as_count()` vs total `sum:faire.ads_slots.count{env:production} by {platform,screen}.as_count()` (note: `image_search_grid` and `find_similar_grid` are expanding surfaces excluded from paging SLOs unless specifically targeted).
   - **Realtime ad spend**: `sum:faire.ads.realtime_ad_spend_micro_usd{env:production} by {surface,request_region}.as_count()`.
2. **Parent request health & traffic volume**:
   - Check `trace.servlet.request.hits` and `trace.servlet.request.errors` on `search-web` and `ads-server-web` for the alerting `region` (`us-east-1` vs lower-volume `eu-central-1`) and `retrieval_purpose` (retired `product_search` / `product_search_rpc` carry only vestigial traffic).
3. **Model fallback & shadow-scoring guardrail**:
   - `pCTR`, `pCTO`, and `pOV` scoring failures fall back to default scores (`usesFallbackPrediction = true`) so auctions continue serving, and `search-worker` shadow scoring is off the synchronous request path.
   - **Do not** equate model inference errors or shadow-consumer failures with an ads outage. Recommend regional (`ENABLE_ADS_IN_SEARCH_260430`) or surface (`ENABLE_ADS_KILL_SWITCH_SURFACES`) kill switches **only** when slotted ads drop materially or ads code is breaking parent `search-web` responses.

---

## Category investigation rules

### 1. Deploy regression

**Signal**: Error rate, latency, or funnel drop starts within 30 minutes of a code release, setting flip, or experiment ramp.

1. Call `get_change_stories` (`story_types: ["deployment", "feature_flag", "configuration"]`) across `ads-server-web`, `ads-server-worker`, `search-web`, `search-worker`, and `inference-web` for `[trigger_ts - 2h, trigger_ts + 15m]`.
2. Split APM traffic by `version` (`sum:trace.servlet.request.hits{service:<svc>,env:production} by {version}.as_count()` and `trace.servlet.request.errors` / `p99` latency by `version`) to confirm whether errors/latency isolate to the new SHA.
3. Query Datadog Events via `EventsApi.searchEvents` in `execute_code` (`env:production source:change_tracking change_kind:(feature_flag OR configuration)`) for `[trigger_ts - 2h, trigger_ts + 15m]` to catch setting flips and configuration changes not tagged on APM spans.
4. Inspect recent merges via `cursor-github` (`list_commits` on `Faire/backend` for `ads-server/`, `search/src/main/kotlin/com/faire/search/ads/`, `core/core-adlib/`, `core/core-ads-slotting/`, and `core/core-ads-server/core-ads-server-settings/` — especially `AdsDeliverySetting.kt`, `AdsAuctionSetting.kt`, `AdsScoringSetting.kt`).
5. Recommend **Roll back** (Release Tool link + suspect PR) for code deploys, or **Change a setting** (Admin Settings link) for setting/XP ramps.

**Evidence bullets**: `Service / setting`, `Change time`, `Before vs after metric`, `Link` (Release Tool, PR, or Admin setting).

### 2. Latency / timeout

**Signal**: p95/p99 latency anomaly/threshold alert, stop-rate headroom breach (`faire.ads.stoprate_latency_headroom.distribution`), or `DEADLINE_EXCEEDED` spike without a broken deploy.

1. Isolate the slow stage in the online funnel (`env:production,ads_eligible:true,retrieval_strategy:ads` by `{region,retrieval_purpose}`):
   - **Retrieval**: `p99:faire.search.funnel.root.candidate_retrieval.latency.distribution` and ES server-side `p95:faire.elasticsearch.search.took{env:production,es_cluster_name:ads} by {retrieval_target}`.
   - **Ranking / Inference**: `p99:faire.search.funnel.root.ranking.latency.distribution` and `inference-web` endpoint p95/p99 (`SpansApi.aggregateSpans` `pc95` / `pc99` on `@duration` by `resource_name`).
   - **Auction**: `p99:faire.search.funnel.root.auction.latency.distribution` and `ads-server-web` `resource_name:post_/com.faire.ads_server.adsserverservice/runadsauction` (check Phase 1 bid compute vs Phase 2 Dynamo/Kinesis persistence in sample traces).
2. Check whether early-stop protection is shedding ads (`faire.ads.stoprate_latency_headroom.distribution` < 0ms means requests are hitting the deadline and dropping ads).
3. Check whether a shadow-logging or new-model ramp increased `inference-web` or ScyllaDB load; if so, recommend ramping down shadow logging first so production serving keeps headroom.
4. Distinguish per-request slowdown from a traffic spike (`trace.servlet.request.hits`) or infra pressure (reclassify to `Downstream dependency` or `Infra / capacity` if that is the root driver).

**Evidence bullets**: `Funnel stage / endpoint`, `Baseline vs current p95/p99`, `Traffic & stop-rate impact`, `Link` (APM resource / Ads Delivery Troubleshooting dashboard).

### 3. Error rate spike

**Signal**: Elevated 5xx / gRPC error rate, worker consumer/job error rate, or error log count without a matching deploy.

1. Scope the failing operation:
   - **Web / gRPC (`ads-server-web`, `search-web`, `backend-web`)**: aggregate spans (`status:error`) or `faire.servlet.request.hit{error:true}` by `resource_name`, and group error logs by `@error.kind` and `@logger.name` (`service:search-web @faire.static_product_area:ads` for search-side ads errors).
   - **Event consumers (`ads-server-worker`, `search-worker`)**: group `trace.event.process.errors` by `resource_name` (the Kafka/Kinesis stream name). Check `faire.event.consumer.batch_size_bytes` and `process_batch.duration` if large batches are timing out (`EVENT_BATCH_SIZE_OVERRIDE` lever).
   - **SQS jobs / tasks (`ads-server-worker`, `backend-worker`)**: group `faire.message.handler.hits{error:true,NOT error_type:transient}` or `faire.task.run.hits{error:true}` by `resource_name`.
2. Pull 1–2 representative error traces (`get_datadog_trace`) to confirm whether the exception originates in Ads code (classify `Error rate spike` -> `Fix needed`) or an external datastore/service (reclassify to `Downstream dependency`).
3. **Known revenue-impacting failure — pricing source event publish failures**:
   - Monitors on `ads-slotting-events` (`search-web`) or `ads-auction-result-events` (`ads-server-web`) publish failures or payload sizes approaching the 1MB Kafka limit mean GSP pricing cannot compute click charges and **lost events are not recoverable**. Check `ads-server-web` / `search-web` error logs and recent changes to auction formulas, `AdsAuctionResultEvent.kt`, or `AdsSlottingEvent.kt`.

**Evidence bullets**: `Service / resource`, `Error rate & count`, `Top exception / log signature`, `Link` (error trace + log query).

### 4. Downstream dependency

**Signal**: Degradation originates in Elasticsearch, SageMaker / `inference-web` / ScyllaDB, Kafka / Flink, CRDB / Redis / DynamoDB, or another pillar's service.

Check `#incidents` (`C03R1LUFK0R`) and PD related incidents (`browse_incidents` `action: "context", context_type: "related"`) first for a company-wide incident, then run the matching dependency check:

- **SageMaker / `inference-web` / ScyllaDB**:
  1. Query `sum:faire.sagemaker.request.count{endpoint_name:ads*,env:production} by {endpoint_name,success}.as_count()` to isolate failing `ads-*` endpoints vs `inference-web` pipeline timeouts (`faire.inference.feature_store_transformer.fetches{service:inference-web,timed_out:true}`) or `faire.inference.missing_feature`.
  2. Route by layer:
     - Endpoint 5xx / timeout / ScyllaDB feature-store latency -> escalate to **ML Platform / Discovery Infra** (note: if errors persist across endpoint redeploys, invalid feature inputs like `log1p(x <= -1)` can crash forward passes — dial down the routing XP).
     - Score distribution shift / calibration drift with healthy infra -> escalate to **Ads Data Science / model owner**.
     - Null/malformed inputs at the caller -> **Ads Backend** (`SearchAdsAuctionRunner.kt` / `AdsInferenceRequestInputBuilder`).
- **Elasticsearch (`ads` cluster)**:
  1. Check `p95:faire.elasticsearch.search.took{env:production,es_cluster_name:ads} by {retrieval_target}` and circuit breaker state `resilience4j.circuitbreaker.state{env:production,name:elasticsearch*,service IN (search-web,search-worker)}`.
  2. Cluster-wide saturation or open circuit breakers -> escalate to **Discovery Infra / Search**.
- **Kafka & Flink GSP pricing (`ads-pricing-merged-events`)**:
  1. For `Merged GSP events output rate is zero` or `consumer lag is high` (`confluent_cloud.kafka.consumer_lag_offsets{topic:ads-pricing-merged-events,consumer_group_id:ads-server-us-east-1}` > 500): compare source topic rates (`ads-slotting-events`, `ads-auction-result-events`) against sink `ads-pricing-merged-events` on the Ads Event-Driven Pricing dashboard (`b8g-vih-wg6`).
  2. Source healthy + sink zero -> Flink `ads-pricing-merging-app` issue (impacts online hourly budget deduction, though hourly Airflow DAG `ads_pricing_missing_price_reconciliation_hourly` reconciles missed click prices).
  3. Sink flowing + consumer lag climbing -> `ads-server-worker` CPU/memory bottleneck or insufficient Kafka consumer threads (`core/core-kafka/core-kafka-settings/src/settingsValues/kotlin/com/faire/kafka/KafkaEventSettingsConfigurationModule.kt`).
- **Shadow scoring Kafka consumers (`search-worker`)**:
  1. Check `sum:faire.ads.shadow_scoring.consumer{env:production} by {model_id,result}.as_count()` (`ads-ranker-shadow-scoring` -> `AdsRankerShadowScoringEventConsumer`) and `trace.event.process.*` on `shadow-auction-candidate-events` (`ShadowAuctionCandidateEventConsumer`), plus `faire.event.consumer.delay_since_publish{service:search-worker}`.
  2. `AdsRankerShadowScoringEventConsumer` intentionally logs and counts `inference_call_failed` / `kinesis_put_failed` without throwing to avoid DLQ floods. Failures isolated to one `model_id` do **not** impact live ads serving; recommend ramping down that shadow model or escalating to the model owner.
- **Datastores (CRDB, Redis, DynamoDB)**:
  - **CockroachDB (`prod-ads-server`)**: check `crdb_dedicated.sys.cpu.combined.percent.normalized{cluster:prod-ads-server}` and slow SQL spans on `ads-server.cockroachdb`.
  - **Redis (`ads-server` caches)**: check `aws.elasticache.engine_cpuutilization` / `database_memory_usage_percentage` and `"Missing budget tracker cache"` or `"Creating fallback budget plans"` logs on `ads-server`. _(Note: Redis CPU spikes above threshold indicate insufficient capacity headroom even after recovery — recommend horizontal node-group scaling rather than dismissing.)_
  - **DynamoDB (`ads-server.*`)**: check `aws.dynamodb.read_throttle_events` / `write_throttle_events` on `ads-server.ads_impression_to_price.production` and `ads-server.*budget_plans*.production`.

**Evidence bullets**: `Dependency`, `Health / lag / error metric`, `Ads serving impact`, `Owning team & link`.

### 5. Infra / capacity

**Signal**: Pod restarts, `CrashLoopBackOff`, startup failures, OOM / GC pauses, CPU saturation, replica shortfall, or worker leader-election anomalies.

1. Check Kubernetes pod health for the affected service (`ads-server-web`, `ads-server-worker`, `search-web`, `search-worker`, `inference-web`):
   - Crashloops / restarts: `kubernetes.containers.state.waiting{reason:crashloopbackoff}` and `kubernetes.containers.restarts` by `{kube_app,region,pod_name}`.
   - Startup injector errors: search logs for `"Unable to create injector"` or `"Cannot start application due to failure on service"` (blocks canary rollouts).
   - Memory / OOM / GC: `max:kubernetes.memory.usage` by `{pod_name}`, `java.lang.OutOfMemoryError` in logs, and JVM GC pause metrics (JVM GC dashboard `sm2-7qn-dau`).
   - CPU / replicas: `max:kubernetes.cpu.usage.total` by `{pod_name}` and active pod count vs `env.production*.yaml` in `Faire/platform-configs` (`infra/terraform/sox/ads/ads-server/` or `infra/terraform/sox/discovery/`).
2. **Worker leader election (`ads-server-worker`)**:
   - Check `sum:faire.cluster.is_leader{env:production,service:ads-server-worker} by {region}` and logs with `@lease.name:worker-leader-election`.
   - `< 1` = scheduled `WORKER_LEADER` cron tasks are not running (after pod roll, check missed cron tasks); `> 1` = split-brain running cron tasks multiple times (recommend pod restart via Argo Rollouts).
3. Call `get_change_stories` (`story_types: ["kubernetes", "scale", "crashloopbackoff"]`) to correlate with cluster scaling or rollout events.

**Evidence bullets**: `Service / region`, `Pod / resource signal`, `User or worker impact`, `Link` (JVM GC / pod explorer / Argo Rollouts / `platform-configs`).

### 6. Noisy / self-resolved

**Signal**: Underlying Datadog monitor currently evaluates `OK` — whether on an open PD incident whose monitor already cleared, a recovered Slack-only Datadog alert, or an unreviewed auto-resolved PD alert retained by [triage-alert.md § 2](../subskills/triage-alert.md#2-skip-resolved-or-duplicate-alerts) — and real impact checks show normal ad slotting, spend, and parent request error rates.

1. Verify current monitor status (`OK`) and compute alert duration by source:
   - **Resolved PD incident**: `resolved_at - created_at`.
   - **Open PD incident whose monitor cleared**: recovery timestamp (from the matching `Recovered:` card in `#ads-oncall-alerts` or the monitor's state-transition timestamp via `MonitorsApi.getMonitor`) minus `created_at`; if no recovery timestamp is available, report elapsed time since trigger (`now - created_at`) alongside current `OK` status.
   - **Slack-only Datadog alert**: `Recovered:` card/event timestamp minus the `Alert:`/`Warn:` trigger timestamp (`link_event_ts` or Slack message `ts`).
   - Confirm no Redis CPU capacity breach (see Redis note in § 4) or unrecoverable pricing source-event publish loss (see § 3) occurred during the blip — if either happened, reclassify to `Downstream dependency` or `Error rate spike` rather than `Noisy / self-resolved`.
2. Check recurrence over the past 7 days (`browse_incidents` `action: "list"` or `action: "context", context_type: "past"` for PD incidents; Datadog `EventsApi.searchEvents` or `#ads-oncall-alerts` search by `monitor_id` for Slack-only alerts).
3. Identify noise drivers so the recommendation prevents repeat pages:
   - Low-traffic slices triggering anomaly detectors (for example `region:eu-central-1` + `retrieval_purpose:find_similar`, or expanding surfaces `image_search_grid` / `find_similar_grid`).
   - Tight short-window thresholds (for example brief 3–5 minute consumer lag spikes just over `500` on `ads-pricing-merged-events` that drain immediately).
4. Recommend **Wait** (no immediate operational action) and, if recurring, **Fix needed** linking the monitor's Terraform definition under `Faire/platform-configs` (`infra/terraform/ads/datadog-monitors/ads-delivery/` or `advertiser-growth/`) to tune thresholds, windows, `cutoff_min`, or surface exclusions.

**Evidence bullets**: `Monitor & slice`, `Duration & current state`, `7d recurrence & delivery impact`, `Link` (Datadog monitor + Terraform `.tf` path).
