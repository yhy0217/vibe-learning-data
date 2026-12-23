# Sign-off checks

Timing is in `references/contracts.md`. Run every check that applies; do
not stop at the first failure. Do not fail an unused enum on clients yet;
those land in step 4.

Expected containers and variants come from the enum task, not from this
conversation.

1. **The proto covers what was agreed, and nothing dangles.** Read the
   Surface, container, variant, and legacy `ProductTileContainer` files from
   the Authoritative files table in `references/contracts.md`. Fail if the
   agreed surface has no `Surface` value, if an agreed container or variant
   has no enum value, or if a product container is missing from the legacy
   enum. Before reporting the launch done, also fail if an enum value added
   for this surface is used in no client or backend code. Closes class D.

2. **Every agreed container has a recording call site.** In the backend
   checkout, open the endpoint handler that `create-event-logging` (product
   or brand) opens for the intake endpoint. Read `recordProductTiles` and
   `recordBrandTiles` there. Do not `gh search`, and do not invent a source
   tree path. Fail naming the containers with no recording call. Closes
   class C.

3. **The variant requirement agrees across its three sources.** Read the
   variant proto; the web `buildSurfaceVariant` function in
   `packages/marketplace/marketplace-anchor/src/services/tracking/surfaceViewContext.ts`
   (owned by `enable-tile-tracking-frontend`; this check only compares
   whether a variant is required); and the case expression under
   `datascience/airflow/dags/sql_validation/definitions/discovery_product_platform/`.
   Do not `gh search`. Fail on any disagreement, quoting all three. Skip this
   check before the backend PR if those client and datascience files do not
   yet mention this surface; it is required before reporting the launch done.

These are author-time checks: stronger than review, weaker than a failing
build. They do not re-run after merge. The production backstop is in
`references/contracts.md`.

Where a contract cannot be satisfied, say what is currently true and stop.
Do not record an exception.
