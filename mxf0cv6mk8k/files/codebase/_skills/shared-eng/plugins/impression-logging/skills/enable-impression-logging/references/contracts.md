# Impression logging: shared contracts

This file is the sequence, skill names, and gates. Skills that cite it must
not restate it. Changing it means revisiting those skills.

Do not web-search for the files named here. Open the path.

## Skill names

| Skill                                                                                   | Repository                                        | Purpose                                                                 |
| --------------------------------------------------------------------------------------- | ------------------------------------------------- | ----------------------------------------------------------------------- |
| `enable-impression-logging`                                                             | this plugin                                       | Cross-repo orchestrator                                                 |
| `enable-impression-logging` (entry point)                                               | backend, frontend, ios, android `.agents/skills/` | Hands off to this skill                                                 |
| `create-event-logging` / `-product` / `-brand`                                          | backend `.agents/skills/`                         | Impression recording at request time                                    |
| `surface-view-performance-tracker`, `android-tile-tracking`                             | android `.agents/skills/`                         | Surface then tiles; tile skill refuses if the parent surface is unknown |
| `enable-surface-tracking`, `enable-product-tile-tracking`, `enable-brand-tile-tracking` | ios `.agents/skills/`                             | Surface then tiles; same refusal                                        |
| `enable-tile-tracking-frontend`, `create-pete-event`                                    | frontend `.agents/skills/`                        | Surface and tiles in one skill; PETE only when a new event is needed    |
| `validate-impression-logging`                                                           | this plugin                                       | Staging validation of one container's impression logging                |

Registry and canonical mappings have no extra skill. The orchestrator authors
them in `datascience` and `cdm` at the paths below.

## Authoritative files

Read these. Do not `gh search` or fetch GitHub Contents to rediscover them.

| Artefact                                      | Repository  | Path                                                                                                                                                |
| --------------------------------------------- | ----------- | --------------------------------------------------------------------------------------------------------------------------------------------------- |
| Surface enum                                  | backend     | `protos/protos-logging-surfaces/src/main/proto/faire/logging/surface.proto`                                                                         |
| New product/brand container and variant enums | backend     | `protos/protos-logging-surfaces/src/main/proto/faire/logging/{product,brand}_surface_container.proto` and `{product,brand}_container_variant.proto` |
| Legacy product container enum                 | backend     | `protos/protos-indigofair/src/main/proto/indigofair/data_core.proto` (`enum ProductTileContainer`)                                                  |
| Surface registry                              | datascience | `airflow/dags/discovery/surface_map/config/surface_definitions.yaml`                                                                                |
| Backend path → CPI surface                    | cdm         | `airflow/dags/canonical/impressions/sql_products_vnext/impressions_fill.sql`                                                                        |
| Viewport key → the same CPI surface           | cdm         | `airflow/dags/canonical/impressions/sql_products_vnext/events_fill.sql`                                                                             |
| CPI `(cs, cc)` → VPC surface and container    | cdm         | `airflow/dags/bronze_layer/prv_discovery/cpi_to_vpc_placement/udf.sql` (`cpi_to_vpc_surface` and `cpi_to_vpc_container`)                            |
| Cutover switch times                          | cdm         | `airflow/dags/canonical/impressions/factory_combined.py` (`VERSION_SURFACE_SWITCH_TIMES`)                                                           |
| Brand click-volume exclusion                  | cdm         | `airflow/dags/canonical/impressions/sql_brands_combined/checks/surfaces_have_clicks.sql`                                                            |

## Orchestrator step sequence

Each step names the gate that must pass before the next begins.

Before step 0, reconstruct every gate from the request, Linear project, open
and merged pull requests, and repository state. Mark every gate already
satisfied and continue from the first incomplete one. Evidence of later work
does not waive an earlier missing gate, but it does mean the later step is not
repeated when the sequence reaches it.

Agreed surface, containers, variants, platforms, and analytics partner live
on the enum task in the Linear project. That ticket is the contract store.
Other tickets in the project (IC tickets, missing-repository tickets) are
work items; they do not replace the enum task.

When work proceeds without an in-scope repository, the enum task also carries
the Workspace note defined in `references/linear.md`; the corresponding
missing-repository ticket is the durable work item. Resume from those records,
not chat memory.

Do not write to Linear until the user confirms the draft. Follow
`references/linear.md`.

0. Intake and contract. Record agreed names on one enum task whose work is
   adding the proto enums. Step 1 uses this same task. One tile may carry
   a product container and a brand companion; those are two agreed names,
   not one.
   Gate: enum task holds the agreed names. Tag the analytics partner when
   known so they are aware and can flag a name that is off. Do not wait
   for them to approve the strings.
1. Container and variant enums, protos. The proto pull request and nothing
   else, on the enum task from step 0. Clients pull these values in step 4.
   A product container goes into the legacy enum as well as the new one,
   for the reason in "Legacy and new run together". Brand containers go
   into the new brand enum only; there is no legacy brand container enum.
   If the Surface value is new, add it to `surface.proto` as well. Gate:
   naming convention tests pass and it is merged.
2. Data foundations. Add the registry entry in datascience. For product
   impressions, author the CDM mappings in `references/canonical.md` for
   every key that is already known. Do not guess missing keys. A path
   already used by another surface needs a disambiguating predicate.
   Gate: config validation passes, the registry entry is in alphabetical
   position, and every mapping that can be authored from the contract is
   present. Depends on step 1 only, so it runs alongside steps 3 and 4 rather
   than ahead of them.
3. Backend recording. Delegate to `create-event-logging` / product / brand.
   Gate: every agreed container has a recording call, and sign-off checks 1
   (agreed names in the enums) and 2 pass after that recording is written
   and before the backend PR opens.
4. Client boilerplate. Delegate to the client skills in the table; do not
   reimplement. Refresh published proto artefacts from step 1 (never a
   hand-written enum; merged is not enough). Add the declarations that
   name the surface. Where that client has no layout payload, also name
   the containers. Do not attach them to a view. Depends on step 1 only.
   Gate: the new value resolves in that client and the platform builds.
   Then create each platform IC's tickets, pointing at the enum task and
   which skill to invoke.
5. Client implementation. Developer-owned; this skill does not write view
   code. Blocking for step 6 because validation needs real impressions. The
   step 4 tickets are the handoff. Gate: SDUI, container definitions arrive
   non-null on the layout response; when there is no layout payload, the
   step 4 declaration matches intake. Either way, both the legacy and the
   new events are emitted. Resume at step 6.
6. Validation and release. No launch PR. Run `validate-impression-logging`
   against staging streams for each container agreed at intake, and record
   its report on the enum task. Gate: the report has no blocking issues.
   Canonical tables are not asserted here.
7. Canonical activation. The mapping code was authored in step 2. Once the
   real cutover date is known, add the surface to
   `VERSION_SURFACE_SWITCH_TIMES` as described in `references/canonical.md`
   (do not add a specific key when a family wildcard already covers the
   same date). Gate: the surface resolves against that entry and real
   traffic is observed on all platforms. A CASE branch without a
   switch-time entry still gets the rows filtered out.
   For a brand surface, add the `surfaces_have_clicks.sql` exclusion in
   the same cdm pull request as the switch-time edit. Clicks lag
   impressions, so the check fails without that mute.
8. Steady-state proof. Do not author mappings here. Gate: for a product
   surface, a parity read after cutover calls the step 2 CPI-to-VPC UDFs
   as described in `references/canonical.md` and gets real VPC surface and
   container values rather than null. For a brand surface, remove the
   `surfaces_have_clicks.sql` exclusion once click volume has ramped. Write
   those dates on the Linear project rather than holding the launch open.

## Where a container definition comes from

Client event slots, name changes from legacy to typed, and native vs SDUI
pipe rules: `references/event-fields.md`. Do not restate them here.

SDUI: the layout response carries the definition; the client forwards it.
A null is a backend gap. Escalate it, do not fill it in.

When there is no layout payload, the client skill declares the value in
step 4. Do not invent a client table to cover an SDUI null.

UNKNOWN means resolution failed. EMPTY means no variant applies. A tile
carrying UNKNOWN is a broken SDUI path, not a missing layout payload.

## Legacy and new run together

The Data org is migrating off the legacy events, so during migration a client
emits both: the legacy impression and interaction events, and the new bookend
ENTER, DWELL and LEAVE events. Emitting only the new events breaks continuity
for consumers that have not migrated yet; emitting only the legacy ones leaves
the surface invisible to the new schema. Neither is a half-done launch that can
be finished later, because the gap is unrecoverable for the period it exists.

The same applies to the product enums. A product container value goes into
both ProductSurfaceContainer and the legacy ProductTileContainer, and the
two carry the same name. Both are needed until the migration completes,
expected around the end of H2 2026. Brand containers exist only in the new
brand enum.

Backend-generated context events did not change between legacy and new, so
this doubling is a client concern rather than a backend one.

Source: [How to: Product Tile Logging](https://app.notion.com/p/2cd2efb5c25a807fbea4f6a6ae07c1b8),
sections **Key Tile Event Types** and **Migration Notes**.

## Sign-off validation

After writing the backend recording, run agreed-name proto coverage (check
1, including `Surface` and, for product, the legacy enum) and recording
call sites (check 2) before that PR opens. Unused-enum detection and
variant agreement (check 3) run before reporting the launch done. Check 1
closes class D; check 2 closes class C. Commands live in
`references/sign-off.md`. These checks read the enum task for expected
names, not chat history.

These are author-time agent checks, not tests: they read across repositories
and no hermetic single-repo build can. The orchestrator cannot report a
launch done until all three pass. The production backstop is
`check_all_cpi_surfaces_in_config` on the surface map DAG, which fails when
a surface reaches canonical impressions without a registry entry.

## Failure classes

Stable identifiers. Every verification gate cites the class it closes.

| Class | Description                                            | Closed by                              |
| ----- | ------------------------------------------------------ | -------------------------------------- |
| A     | Backend drops a field the client sent correctly        | Typed recorder context, backend skill  |
| B     | The identifier chain breaks                            | Backend skill, staging join query      |
| C     | Client logs a container the backend never registered   | Sign-off check 2                       |
| D     | Surface identity is wrong or unknown                   | Client skills, sign-off check 1        |
| E     | Correct events that never reach the canonical datasets | Steps 7–8, plus the existing DAG check |
| F     | Platform and infrastructure regressions                | Existing monitors and triage           |

## The registry schema does not change

Step 2 adds the new surface to `surface_definitions.yaml` with the three
fields every entry already carries. Nothing is added to the schema. The
sign-off checks read the proto and the call sites instead. The surface map
DAG already validates the YAML; this workflow does not extend it.
