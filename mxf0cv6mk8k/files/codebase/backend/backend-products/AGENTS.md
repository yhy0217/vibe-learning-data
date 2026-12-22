# backend-product-owners guarded — product code in `backend`

Files under `com/faire/product(s)/` in this tree are gated by the
[@Faire/backend-product-owners](https://github.com/orgs/Faire/teams/backend-product-owners)
review group: every change requires a product SME's approval before it can merge.

This guidance is for both engineers and AI agents doing design or scoping work here.
`catalogs` is the strategic home for product-domain logic. Each guarded file also
carries a `WARN:` header restating the relevant rule.

## Rules

1. **Reads serving retailer traffic are fine here.** Reading existing product data to
   serve retailer-facing surfaces (including the Product Detail Page) belongs in
   backend today — until the retailers service owns that traffic.
2. **New product-domain writes, modeling, or entities belong in `catalogs`** (or
   `core` for shared primitives), unless the data is _purely retailer-only_. If you
   add such code here, explain in the PR why it belongs in backend rather than
   catalogs.
3. **Core product entities are read-only.** For product `Db*` entities, change fields
   only to add replication fields from the source of truth. New product entities
   belong in `catalogs` unless purely retailer-only.
4. **PDP / retailer-serving endpoints:** routing brand traffic or brand-facing
   behavior through these paths will be scrutinized — explain in the PR why it belongs
   in backend rather than catalogs.

If you cannot explain why the work must live in backend, build it in `catalogs`.
