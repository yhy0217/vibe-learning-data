# Faire backend caches — observability contract

Every Faire cache should emit a consistent read-path signal set so dashboards and alerts are comparable across implementations.

## Shared label vocabulary

- `CacheTier`: `IN_MEMORY`, `REDIS`, `SOURCE` (`SOURCE` is the backing loader/source of truth).
- `CacheReadResult`: `HIT`, `MISS`, `ERROR`, `TIMEOUT`.
- `CacheOperation`: `GET`, `MGET`.

## Shared metric names

- `faire.cache.read.outcome`
- `faire.cache.read.latency`
- `faire.cache.get.latency`

## Required cache signals

Every cache should emit:

- read outcome by tier (`HIT`/`MISS`/`ERROR`/`TIMEOUT`),
- read latency by tier,
- end-to-end caller-facing get latency, and
- loader status metrics.

## Dashboards

- Caches: [Datadog](https://faire.datadoghq.com/dashboard/xg2-cv3-ape).
- Redis clusters: [Redis dashboard](https://faire.datadoghq.com/dashboard/teq-m3f-f4e).
