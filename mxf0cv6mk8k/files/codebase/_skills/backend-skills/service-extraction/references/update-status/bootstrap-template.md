# Bootstrap template for `SERVICE_EXTRACTION.md`

Write this to `<service>/SERVICE_EXTRACTION.md` when Step 1 bootstraps a new file.
Substitute `<service>`, `<Service>`, and `<SERVICE>` with the appropriate casings
(e.g. `crm`, `CRM`, `CRM`).

```markdown
<!-- service-extraction-config
service-root: <service>
# Optional fields — uncomment and fill in as the service adopts each pattern:
# monolith-modules:
#   - backend/backend-<service>-foo
# migrating-entity-base-classes:
#   - Db<Service>MigratingEntity
# sot-setting-prefix: <SERVICE>_SERVICE_AS_SOURCE_OF_TRUTH_
-->

# <Service> Service Extraction — Current State

> **Target state:** `SERVICE_BOUNDARY.md` (sibling file)

This document tracks the current state of the <Service> Service extraction.
It describes what lives in the service today, what still lives in the
monolith, and the known constraints that shape when remaining features can
be moved.

For what the service _should_ own long-term, see the sibling
`SERVICE_BOUNDARY.md`.

## Summary

_TODO: One short paragraph (3–5 sentences) on where the extraction stands.
Optimised for an agent or human loading this doc as orientation — keep it
high-level, no class/job/entity enumerations._

## What Lives in the Service Today

### Features

<!-- BEGIN auto-generated: features -->

_(none yet — populated by the `service-extraction` status route.)_

<!-- END auto-generated: features -->

### Service Infrastructure

<!-- BEGIN auto-generated: service-infrastructure -->

_(none yet — populated by the `service-extraction` status route.)_

<!-- END auto-generated: service-infrastructure -->

## What Still Lives in the Monolith

_TODO: List in-scope features (per `SERVICE_BOUNDARY.md`) that have not yet
been moved. One bullet per feature, one line each. Don't enumerate classes,
jobs, or entities — the loading agent will Explore for those. Detailed
blocker analysis and planned resolutions belong in the design doc, not here._

## Cross-Service Interactions

_TODO: List the other services and event streams this service currently
talks to, one line each, with a brief note on what for. Present-tense only —
describe what's wired up today. Forward-looking blockers (e.g. "OWF needs
Braze to be extracted first") belong in the design doc._

## Ordering Constraints

_TODO: List hard ordering constraints between extraction steps as terse
bullets (e.g. "Stores must not move until the Addresses service is live").
Remove this section if there are none. Rationale and rollout sequencing
belong in the design doc._
```
