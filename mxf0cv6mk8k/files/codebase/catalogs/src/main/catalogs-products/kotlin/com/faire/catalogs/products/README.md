# Product read/write services

This package exposes product create / update / delete / read through a small, fixed set of
services. Two rules keep the set predictable:

1. **One write choke point.** Every product write goes through `ProductWriteService`.
   `ProductManager` is an `internal` transactional detail behind it, not a public entrypoint.
2. **Two classes of write side-effect, two homes.** Work that must be atomic with the write is
   recorded _inside_ the transaction; work that must run _after_ the write commits runs in a
   post-commit stage. See [Side-effects](#side-effects-two-classes).

## The service matrix

|         | Read                      | Write                      |
| ------- | ------------------------- | -------------------------- |
| Generic | `ProductReadService`      | `ProductWriteService`      |
| Brand   | `BrandProductReadService` | `BrandProductWriteService` |

- **`ProductWriteService`** — the generic write choke point. Delegates the transactional write to
  `ProductManager`, then runs generic post-commit (Class-2) side-effects. Every ingress
  (brand portal, RPC / CRUD, bulk editor, shop-integration, external API, FBF defaults) reaches
  product writes through here.
- **`BrandProductWriteService`** — the brand-portal write specialization. Owns brand ingress
  (ownership checks, input sanitization, default brand price, custom-merchandising build) and
  brand-only post-commit side-effects (wire-cache warming, manual-product-creation milestone,
  translation-override response enhancement), then delegates the write to `ProductWriteService`.
  These effects are brand-only by design and must not leak onto the non-brand ingresses.
- **`ProductReadService` / `BrandProductReadService`** — the read twins; `BrandProductReadService`
  is the brand-portal read specialization over the generic reader.
- **`ProductManager`** — `internal`. The transactional write: validate, mutate the product graph,
  produce the response product (including synchronous taxonomy fill), and record Class-1 outbox
  work — all inside one transaction. Not called directly outside this package.

## Side-effects: two classes

A product write triggers follow-on work. Every piece of that work belongs to one of two classes,
and the class decides where it lives.

### Class 1 — transactional (outbox)

Work that must be **atomic with the write**: it happens if and only if the write commits, and rolls
back with it. Recorded **inside** `ProductManager`'s transaction, so the business rows and the
follow-on work commit or roll back together.

- Mechanism today: in-transaction domain events (`eventPublisher.publish`) and transactional jobs.
- Going forward: the durable `post_transaction_work` outbox records the work in the same
  transaction (`publishEntityWork(session, …)`) and a worker executes it after commit with
  retry / dead-letter / idempotent redelivery. (Developed separately; not yet carrying product
  work.)
- Examples: `ProductCreationEvent` / `ProductUpdateSourceEvent` / `ProductOptionCreationEvent`,
  taxonomy-type prediction (async job), inventory-signal recompute, variation-attribute
  regeneration.

> Some Class-1 work today fires in `ProductManager`'s `Phase.POST_TRANSACTION_WORK` on the request
> thread just after commit. That keeps the "only if the write succeeded" intent but is neither
> atomic nor durable (a crash between commit and publish drops it). Moving that work onto the
> durable outbox is the going-forward plan, tracked separately.

### Class 2 — post-commit synchronous

Work that must run **after** the write commits, **outside** the transaction, on the request thread —
typically because it touches an external system that cannot participate in the DB transaction. It
can observe success / failure and is best-effort. Owned by `ProductWriteService`'s post-commit
stage.

- Example: the synchronous brand-facing search index refresh (`maybeRefreshIndexSynchronously`),
  which issues an Elasticsearch write for immediate freshness once the product commits.
- Durability: not guaranteed on this path. The async `@RecomputeBrandProductSearchIndexOnUpdate`
  Hibernate listener reindexes on any product mutation regardless of ingress, and is the durable
  safety net behind the synchronous refresh.

## Where does my new side-effect belong?

- Must it roll back if the write fails? → **Class 1.** Record it in the transaction
  (`ProductManager`), via the outbox.
- Does it touch an external system / can it not run inside a DB transaction, and is post-commit
  best-effort acceptable (with a durable async fallback)? → **Class 2.** `ProductWriteService`'s
  post-commit stage.
- Is it specific to brand-portal writes (must not run for RPC / bulk / shop-integration / FBF)? →
  **`BrandProductWriteService`.**
- Is it shaping the returned product (e.g. synchronous taxonomy fill)? → that is response
  production, and stays in `ProductManager`.
- Is it a read? → `ProductReadService` / `BrandProductReadService`.

## Known exception: in-session writes

`InternalProductManager` (bound as `InSessionProductUpdater`) writes a product **inside a caller's
existing transaction** instead of through `ProductWriteService`. It therefore skips the Class-2
synchronous refresh (relying on the async listener) and commits its product events atomically with
the caller's unrelated writes. This is a deliberate escape hatch for a few internal callers;
bringing it under `ProductWriteService`'s contract is tracked separately.
