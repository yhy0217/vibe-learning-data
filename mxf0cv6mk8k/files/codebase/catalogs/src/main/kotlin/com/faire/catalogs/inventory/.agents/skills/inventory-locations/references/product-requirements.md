# Inventory locations product requirements

The keywords **MUST**, **MUST NOT**, **SHOULD**, **SHOULD NOT**, **MAY**, and **IFF** are interpreted as described
in RFC 2119 and RFC 8174, with their special meaning only when written in ALL CAPITALS.

## Unmapped location on first brand insert

When catalogs first inserts the brand replica (`isUpdate` is false), it MUST create exactly one location for the
brand with no shipping origin, display name `brand`, and `managedBy` `BRAND`. A later update of the same brand MUST
NOT create another location.

Every brand MUST have exactly one BRAND location, from the moment its replica exists. Brands that existed before this
rule got theirs from a one-off backfill. No path adds a second one: the unmapped location is only created when the
brand has no location. FAIRE locations are created separately (see below), and only for brands whose replica, and so
whose BRAND location, already exists.

A brand MUST have at most one unmapped location. Creating it MUST return the existing unmapped location when there
is one, and MUST fail when the brand already has any mapped location. Unmapped locations MUST use `managedBy`
`BRAND`.

## Remapping a location

Remapping points an existing location at a different shipping origin. It MUST NOT change the display name or
`managedBy`: a location's `managedBy` is set when it is created and never changes. The from-origin MAY be null, which
selects the brand's unmapped location.

- Remap MUST fail IFF the destination origin already has a location, or the from-location belongs to another
  brand.
- When the from-origin and the destination are the same, remap MUST change nothing.
- When no location matches the from-origin, remap MUST do nothing.

## Shipping-origin replica

Catalogs MUST keep one `brand_shipping_origins` row per origin token, including non-default, `FAIRE`-managed, and
soft-deleted origins. Each row MUST record `sourceVersion` from `BrandShippingOriginEvent.version`,
`sourceCreatedAt` from `BrandShippingOriginEvent.createdAt`, and `managedBy` from
`BrandShippingOriginEvent.managedByEnum`.

An event MUST be applied IFF no replica exists for its token OR its version is greater than or equal to the
replica's `sourceVersion`. An older event MUST NOT change the replica and MUST NOT enqueue the reconcile job.

The consumer MUST NOT create or remap locations itself. It MUST enqueue `SyncInventoryLocationsToDefaultShippingOriginJob`
once per brand per batch of applied writes, including non-default, `FAIRE`, and delete writes. The job decides what
to change from the replica's current state, never from the triggering event.

## Reconciling the BRAND location

The job MUST run in a primary transaction and read the catalogs replica, not a shipping RPC. IFF the catalogs brand
replica does not exist yet, the job MUST retry; exhausting retries dead-letters it.

The live BRAND default is the replica row that is not deleted, is the default, and has `managedBy` `BRAND`, picking
the newest `sourceCreatedAt` and then the highest token. IFF there is no live BRAND default, including when only a
`FAIRE` default is live, the job MUST NOT create or change the BRAND location.

When a live BRAND default exists, the job MUST remap the brand's BRAND location, mapped or unmapped, onto it. The job
MUST NOT create a location and MUST NOT touch a FAIRE location.

- IFF the brand has no BRAND location, which the creation rules above rule out, the job MUST throw and MUST NOT
  create or change any location.
- IFF the brand has more than one BRAND location, the job MUST throw and MUST NOT change any location.
- IFF the live BRAND default already has a location other than the BRAND one, the job MUST throw and MUST NOT change
  any location.

A soft-deleted origin MUST NOT unmap a location; without a live BRAND default the job leaves the pointer as it is.

## FAIRE location

The live FAIRE default is chosen the same way as the live BRAND default, with `managedBy` `FAIRE`. Enrolling a brand
in Fulfilled by Faire makes the Faire warehouse origin its live FAIRE default, so the replica write for that origin is
the creation signal for every enrollment path.

After reconciling the BRAND location, the job MUST create a FAIRE location IFF all of these hold:

1. `ENABLE_FBF_MULTI_LOCATION_261026` is on for the brand.
2. A live FAIRE default exists.
3. The brand has no FAIRE-managed location.
4. No location is mapped onto the live FAIRE default.

The new location MUST be mapped onto the live FAIRE default, with display name `Faire` and `managedBy` `FAIRE`.
Creating it MUST NOT write inventory rows. The job MUST NOT remap or delete an existing FAIRE location; a FAIRE origin
that is soft-deleted and later restored keeps its location.

`InternalFindOrCreateFaireInventoryLocation` applies the same rules on demand:

- IFF the setting is off, it MUST return no token, without checking that the brand exists.
- Otherwise it MUST reject a brand the catalogs replica does not have yet.
- It MUST return the brand's FAIRE location when one exists, MUST otherwise create it on the same terms as the job,
  and MUST return no token when conditions 2 or 4 fail.

## Reading a brand's locations

`InternalGetInventoryLocations` MUST return every location for the brand, each with its token, display name,
shipping origin token (absent for an unmapped location), and `managedBy`, ordered by display name and then token.
WHEN the request sets `managedBy`, it MUST return only those locations. It MUST reject `MANAGED_BY_UNKNOWN`, MUST
return an empty list when nothing matches, and MUST NOT create or change locations.

## Invariants

- At most one location per brand has no shipping origin. A partial unique index on `brand_token` enforces it.
- A non-null `brand_shipping_origin_token` belongs to at most one location. A unique index enforces it.
- Every brand has exactly one BRAND location, and zero or one FAIRE location. The database does not enforce one
  location per `(brand_token, managed_by)`. The creation rules above keep both true: BRAND is created with the brand
  replica and only when the brand has no location, FAIRE only for a brand that already has its BRAND location and no
  FAIRE one, and no path changes a location's `managedBy`. A brand therefore never has a FAIRE location without a
  BRAND one.
