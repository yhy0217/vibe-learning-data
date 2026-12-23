---
name: estimate-resource-cost
description: >
  Estimate monthly infrastructure costs for Redis caches, DynamoDB tables, and
  CockroachDB tables using Faire's cost models. Use whenever someone asks what a
  cache, table, or data service will cost, wants to size or budget one, or asks
  whether a design is expensive, including casual phrasings that never say
  "estimate" or "cost".
metadata:
  product_area: AI_TOOLS
  id: dc6cfea5-c779-4de3-a819-67a8450bfffe
  version: 2
---

# Resource Cost Estimator

This skill walks users through estimating the monthly cost of a Redis cache, DynamoDB table, or CockroachDB table using Faire's cost models. The scripts in `${CLAUDE_SKILL_DIR}/scripts/` encode the pricing formulas — run them directly rather than computing by hand.

## Step 1: Identify the resource type

Ask the user which type of resource they want to estimate if it isn't already clear:

- **Redis cache** → `${CLAUDE_SKILL_DIR}/scripts/redis_cache_cost.py`
- **DynamoDB table** → `${CLAUDE_SKILL_DIR}/scripts/dynamo_table_cost.py`
- **CockroachDB table** → `${CLAUDE_SKILL_DIR}/scripts/cockroach_table_cost.py`
- **Anything else** → not currently supported (see below)

If the user mentions something other than these three (e.g., S3, Elasticsearch, Kafka, MySQL), let them know:

> "Cost estimation for [resource type] isn't supported yet. For help sizing or budgeting this, ask in the **#platform-talk** Slack channel — the platform team can point you in the right direction."

## Step 2: Collect the parameters

Each resource type needs different inputs. Some users will know these numbers cold; others will need help working them out. Meet them where they are.

### Redis cache

| Parameter            | What it means                                                         |
| -------------------- | --------------------------------------------------------------------- |
| `--avg-key-bytes`    | Average length of a Redis key string in bytes (1 ASCII char ≈ 1 byte) |
| `--avg-value-bytes`  | Average serialized size of a cached value in bytes                    |
| `--live-keys`        | Max number of keys alive in memory at once                            |
| `--current-size-gib` | Current size of the cache in GiB (used to pick the pricing tier)      |

**Deriving `live-keys`:** This equals `write_rate_per_sec × ttl_seconds`. For example, if a cache writes 100 keys/sec with a 1-hour TTL, then `live_keys = 100 × 3600 = 360,000`. Help the user calculate this if they give you a write rate and TTL instead.

If the user doesn't know their write rate or TTL, help them estimate from:

- **Existing service traffic:** Check Datadog metrics for the upstream call rate or for a similar Redis cache the service already runs.
- **Expected user behavior:** How often does a typical user action trigger a cache write? Multiply by expected MAU/DAU.
- **Comparable services:** If a sibling service already runs a cache for a similar purpose, start from its observed write rate and adjust for scale differences.

**Deriving `current-size-gib`:** Redis has different pricing tiers per GiB rate. The tiering depends on the combined size of the existing cache plus the new allocation:

For a brand-new cache with no existing footprint, pass `--current-size-gib 0`. For an existing cache being expanded, pass its current size so the script picks the right tier. An existing cache's size can be found in Datadog.

### DynamoDB table

| Parameter          | What it means                                         |
| ------------------ | ----------------------------------------------------- |
| `--avg-item-bytes` | Average serialized size of one DynamoDB item in bytes |
| `--total-items`    | Total number of items stored in the table             |
| `--reads-per-sec`  | Average strongly-consistent read throughput           |
| `--writes-per-sec` | Average write throughput                              |

Pricing is on-demand (us-east-1). Capacity units are rounded up per item, so even a small item costs at least 1 RCU per read and 1 WCU per write.

### CockroachDB table

| Parameter               | What it means                                   |
| ----------------------- | ----------------------------------------------- |
| `--avg-row-bytes`       | Average size of one row in bytes                |
| `--total-rows`          | Total number of rows stored                     |
| `--peak-reads-per-sec`  | Peak read QPS (capacity is provisioned to this) |
| `--peak-writes-per-sec` | Peak write QPS                                  |

CockroachDB costs include storage (with 3× replication), Request Units (RUs), and compute provisioned to peak QPS.

**Parameter estimation tips** — offer these proactively when the user seems unsure:

- **Item/row/value size:** Serialize a representative object to JSON and check its byte length. For protobuf, use the encoded size. Add ~50–100 bytes overhead for metadata per item in DynamoDB.
- **Throughput:** Check Datadog or look at existing service metrics. For a new service, reason from the upstream call rate.
- **Total items/rows:** Derive from retention period × write rate if the table isn't built yet.

## Step 3: Run the script

Once you have all the parameters, run the appropriate script using `${CLAUDE_SKILL_DIR}/scripts/`, as shown in the examples below.

**Redis example:**

```bash
python3 "$CLAUDE_SKILL_DIR/scripts/redis_cache_cost.py" \
  --avg-key-bytes 40 \
  --avg-value-bytes 200 \
  --live-keys 360000 \
  --current-size-gib 5.0
```

**DynamoDB example:**

```bash
python3 "$CLAUDE_SKILL_DIR/scripts/dynamo_table_cost.py" \
  --avg-item-bytes 512 \
  --total-items 50000000 \
  --reads-per-sec 500 \
  --writes-per-sec 100
```

**CockroachDB example:**

```bash
python3 "$CLAUDE_SKILL_DIR/scripts/cockroach_table_cost.py" \
  --avg-row-bytes 512 \
  --total-rows 50000000 \
  --peak-reads-per-sec 500 \
  --peak-writes-per-sec 100
```

## Step 4: Present the results

Show the script output to the user as-is — it already has a clean breakdown.

If the user's numbers seem off (e.g., 10 GB Redis cache for what sounds like a low-traffic service), flag it and ask them to double-check their inputs before relying on the estimate.

The pricing rates are embedded in the scripts. If you suspect prices have changed, check the comments at the top of the relevant script file.

Close every response with this disclaimer:

> **Note:** These are ESTIMATES for ballpark analysis purposes and will not perfectly match your actual bill. Pricing may also be out of date - update this script if you notice discrepancies. If you need precise numbers but don't know how to calculate it, ask in **#platform-talk**.
