# Canonical work: author early, prove later

Paths are in the Authoritative files table in `references/contracts.md`.
Do not wait for events to author deterministic mappings. Once names are
agreed and merged, and the request contract or existing implementation
provides the keys, make these changes. Never guess keys. Existing mappings
count as completed work. Gates are in `references/contracts.md`.

## Step 2: data foundations

Registry (`surface_definitions.yaml` in datascience): add the surface
alphabetically under `surfaces:` with `surface_group`,
`is_discovery_surface`, and `impression_type`. Set `impression_type`
from intake (`product` or `brand`). Ask S&A for `surface_group`; do
not invent it. Take `is_discovery_surface` from the design doc or enum
task when it is already stated; otherwise ask that yes/no once. Leave
`surface_sets.yaml` alone; membership there is a separate S&A decision.

Product canonical mappings (cdm): author every mapping whose keys are
already known from merged implementation or the agreed request contract.
Skip any mapping whose key is not known; do not guess.

- Backend-path CASE in `impressions_fill.sql`. If this path is already
  used by another surface, add a disambiguating predicate (`container_name`
  or request field). A path-only `WHEN` will reassign existing traffic.
- Viewport-key CASE in `events_fill.sql`, only once the frontend
  `parameters[0]` key is known (often not until client boilerplate).
- Both `cpi_to_vpc_surface` and `cpi_to_vpc_container` CASE lists in
  `udf.sql` for the same `(cpi_surface, normalized container)` pair.
  Container keys must be `nullif(trim(lower(container)), '')` to match
  live CPI; proto enum casing will not match. Keep the two CASE bodies
  in lockstep.

## Step 7: canonical activation

Add the surface under the published version of
`VERSION_SURFACE_SWITCH_TIMES` in `factory_combined.py` (`PUBLISHED_VERSION`,
currently `"1_2"`) once the actual cutover date is known. If a family
wildcard already covers the name (for example `HOMEPAGE%`), add a more
specific key only when this surface's cutover date differs from the
wildcard's.

For a brand surface, add the temporary `surfaces_have_clicks.sql`
exclusion in the same cdm pull request as that switch-time edit. Do not
open a second PR.

## Step 8: steady-state proof

Do not author mappings here. After cutover, for a product surface, call
`prv_discovery.cpi_to_vpc_surface` and `prv_discovery.cpi_to_vpc_container`
on `canonical.product_impressions_ext` with
`nullif(trim(lower(cpi.container)), '')` as the second argument. Alias
those results as `cpi_surface_as_vpc` and `cpi_container_as_vpc` (they
are not columns). Require non-null VPC values. Remove a brand click
exclusion only after click volume ramps, and record the dates on the
Linear project.
