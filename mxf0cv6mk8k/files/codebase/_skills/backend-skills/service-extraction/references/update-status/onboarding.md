# Onboarding a new service

To add a new service's `SERVICE_EXTRACTION.md` to the auto-update flow:

1. Add the config block at the top of the file (before any prose):

   ```markdown
   <!-- service-extraction-config
   service-root: <service>
   # Optional fields — only include the ones that apply to this service:
   # monolith-modules:
   #   - backend/backend-<service>-thing
   # migrating-entity-base-classes:
   #   - Db<Service>MigratingEntity
   # sot-setting-prefix: <SERVICE>_SERVICE_AS_SOURCE_OF_TRUTH_
   -->
   ```

   Do **not** add a package-level `domains` section or `service-domain-package`
   config. Owned product areas and authoritative data live in
   `SERVICE_BOUNDARY.md`.

2. For each section you want auto-managed, wrap the existing content in markers. For
   example, to auto-manage the features list:

   ```markdown
   ### Features

   <!-- BEGIN auto-generated: features -->

   - **Insider** — Insider free-shipping membership for retailers.

     _Modules in the service:_ `retailers-insider`, `retailers-insider-api`.

   <!-- END auto-generated: features -->

   ### Service Infrastructure

   <!-- BEGIN auto-generated: service-infrastructure -->

   - `retailers-client` — Strongly-typed RPC client for retailers.
   - `retailers-persistence` — Core retailer entities.

   <!-- END auto-generated: service-infrastructure -->
   ```

   Don't change the curated prose; just insert the markers. The first run of the skill
   will confirm the existing content matches what the codebase says (zero-drift
   verification).

3. Sections without markers are simply ignored. Opt in incrementally; you don't have
   to wrap everything at once.

4. If `service-root` is `backend`, leftover `backend-*` modules are
   not Orders features. Do not wrap them in `features`. See
   [`occupancy-is-not-ownership.md`](occupancy-is-not-ownership.md).
