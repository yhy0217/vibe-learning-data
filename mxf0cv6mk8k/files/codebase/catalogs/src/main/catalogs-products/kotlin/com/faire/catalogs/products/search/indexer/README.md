# Brand product search-index routing

When a brand product is written, we have to refresh its search-index document. This package decides **how** and
**when** that happens, and makes sure each write is indexed exactly once.

`SearchIndexSyncPolicy` is the single source of truth: every call site asks it instead of re-deriving the rules.
Changing routing behavior? Change it there.

## When the refresh runs

A write is refreshed either synchronously (in-request, right after commit) or asynchronously (later, through a
durable work record on the `brand-product-search-index` post-transaction work queue). The write's _source_ decides:
sources in `ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES` go synchronous (`indexesSynchronously`). The async
work record doubles as the fallback when a sync refresh fails (see below).

## The two routes

Every write takes exactly one, unless a bulk writer defers its scopes, as described below.

1. **Work record**: `CatalogBrandProductSearchIndexEventListener` sees every insert, update, and delete of an entity
   the index document is built from, so no writer can skip it. It reports each changed product and its scopes to
   `BrandProductSearchIndexRefreshScheduler`, which hands the product to `BrandProductSearchIndexWorkPublisher`. The
   publisher records one FULL refresh per product just before the transaction commits, however many of the product's
   rows the write touched. Nothing is recorded if the transaction rolls back. The listener only fires inside a
   Hibernate flush, so a write reported without a read-write transaction to join fails instead of dropping its refresh.
2. **Synchronous**: for a sync source, a full refresh runs right after commit (`ProductWriteService` →
   `CatalogsBrandProductSearchIndexRefresher`), and the listener stands down.

A bulk writer can also leave scopes to the nightly products index rebuild with
`SearchIndexSyncContext.withDeferredScopes`. The listener stands down for those scopes and nothing refreshes them
until the rebuild, so use it only for rows the rebuild reads. `DraftPublishReadinessBackfill` does this for
`PUBLISH_READINESS`, since a full run would otherwise queue one refresh per draft.

A work record is always FULL. The queue coalesces a product's pending records down to the newest one, which is only
safe when every record re-derives the whole document from current state.

Each work record carries an origin that tags the durable-work metrics: `product_create` when the transaction inserted
the product, `product_update` for any other write the listener reports, and `sync_fallback` when a failed sync refresh
falls back to a work record. The transaction that creates a product also inserts its options, which report as
updates, so the publisher records that product's one refresh as the create.

## Why it never double-indexes

The only overlap is between the listener and the synchronous route, and a transaction-scoped hand-off covers it:
`ProductWriteService` declares the scopes its sync refresh will handle in `SearchIndexSyncContext`
(`withSynchronousScopes`), and the scheduler only schedules when `asyncListenerScopes`, the changed scopes minus
those, is non-empty.

## The fallback

The sync refresh runs _after_ commit, so it can fail (e.g. Elasticsearch is down) once the product is already
saved. When it does, it writes a FULL work record in a fresh post-commit transaction instead of dropping the update.
It's best-effort and not atomic with the product write.

## Where things live

- `SearchIndexSyncPolicy`: the router (`indexesSynchronously`, `asyncListenerScopes`).
- `SearchIndexSyncContext`: the transaction-scoped hand-off for synchronously refreshed and deferred scopes.
- `ProductWriteService`: declares the sync scopes for a synchronous write.
- `CatalogBrandProductSearchIndexEventListener`: the async listener; reports each changed product and its scopes.
- `BrandProductSearchIndexRefreshScheduler`: schedules the async refresh as a work record.
- `BrandProductSearchIndexWorkPublisher`: records work records, one per product per transaction.
- `CatalogsBrandProductSearchIndexRefresher`: runs the sync refresh and its fallback.
