# Inventory locations technical details

Code paths are relative to `catalogs/src/main/kotlin/com/faire/catalogs/inventory` unless noted.

## Where to work

| Change                                                   | Where                                                                                      |
| -------------------------------------------------------- | ------------------------------------------------------------------------------------------ |
| Unmapped location on first brand insert                  | `CatalogBrandEventConsumer` (catalogs-products-persistence) calling `ensureLocationExists` |
| Creating, finding, and remapping locations               | `InventoryLocationService`                                                                 |
| Shipping-origin replica and enqueueing the reconcile job | `CatalogsBrandShippingOriginEventConsumer`, `DbCatalogsBrandShippingOrigin`                |
| Live default origin lookup                               | `CatalogsBrandShippingOriginQueries.findLiveDefault`                                       |
| Reconciling the BRAND location                           | `SyncInventoryLocationsToDefaultShippingOriginJobHandler`                                  |
| Creating the FAIRE location (job and RPC)                | `FaireManagedInventoryLocationCreator`                                                     |
| On-demand FAIRE location RPC                             | `actions/InternalFindOrCreateFaireInventoryLocationAction`                                 |
| Reading a brand's locations                              | `actions/InternalGetInventoryLocationsAction`, `RealInventoryLocationReader`               |
| A brand's single BRAND location token                    | `RealBrandManagedInventoryLocationReader`                                                  |
| Location queries                                         | `InventoryLocationQueries`                                                                 |

## Data and state

- `inventory_locations` (`DbInventoryLocation`): `brandToken`, nullable `brandShippingOriginToken`, `managedBy`
  (`BRAND` or `FAIRE`, default `BRAND`), and `displayName` (`brand` or `Faire`).
  - Unique indexes cover the token, `brand_shipping_origin_token`, and `brand_token` where the origin is null.
  - `(brand_token, managed_by)` has a plain index, not a unique one.
- `brand_shipping_origins` (`DbCatalogsBrandShippingOrigin`): the catalogs replica of shipping's
  `BrandShippingOriginEvent`, with `isDefault`, `deletedAt`, `managedBy`, `sourceCreatedAt`, and `sourceVersion`.
  It is the source of truth for every location decision. The job never calls shipping.
- Inventory rows reference a location by token. This feature never writes inventory rows.

## Integrations

- **Shipping → catalogs:** `BrandShippingOriginEvent` feeds the replica. Fulfilled by Faire enrollment creates the
  Faire warehouse origin as the brand's FAIRE default, which is what triggers FAIRE location creation.
- **Brand replica:** `BrandEvent` inserts trigger the unmapped location. The reconcile job retries until the brand
  replica exists.
- **Monolith → catalogs:** `MoveFulfilledByFaireBrandToMultiLocationJobHandler` calls
  `InternalFindOrCreateFaireInventoryLocation`. Before calling, it skips a brand with the setting off or without a
  BRAND location. After calling, it skips a brand when no token comes back.
- **Shipping → catalogs:** `InternalGetInventoryLocations` is `@ShippingAccess`, so only shipping can call it.

## Settings

| Setting                            | Values             | Effect                                                |
| ---------------------------------- | ------------------ | ----------------------------------------------------- |
| `ENABLE_FBF_MULTI_LOCATION_261026` | Boolean, per brand | Gates FAIRE location creation in the job and the RPC. |

`ENABLE_FBF_MULTI_LOCATION_261026` does not affect the BRAND location. `FulfilledByFaireAdminService` writes an
override into its `fbf-enrollment-auto-enabled` segment when a brand goes from not enrolled to pre-enrolled or
enrolled, and again when a pre-enrolled brand enrolls.

No manual backfill is needed for enrollment: `FulfilledByFaireAdminService` writes the
override when the brand pre-enrolls or enrolls, and `FulfilledByFaireEnrollmentMultiLocationMoveScheduler` enqueues
the move job for every pre-enrollment and enrollment with a 5-minute delay so the override has propagated by the time
the job checks the setting. Moving at pre-enrollment puts the FAIRE location in place before Ops turn on the warehouse
sync. A pre-enrolled brand has no Faire warehouse shipping origin yet, so the move job creates it before asking
catalogs for the FAIRE location. Enrolling after pre-enrolling writes the override and runs the move again, which is
safe because the job skips options and orders it already moved, so a brand missed at pre-enrollment is still covered.
Changes between enrolled statuses do not write the override, and off-boarding does not remove it.
Once the setting is on, new options of an enrolled or pre-enrolled FbF brand that has a FAIRE location start on
`FULFILLED_BY_FAIRE_MULTI_LOCATION`. They get no FAIRE row until the first warehouse sync resets their FAIRE on hand,
and a missing row reads as 0. New options of a brand without one keep the default strategy, and the move job later
moves them as brand-fulfilled options. The shipping warehouse inventory sync
(`FulfillmentMultiLocationContextResolver`) expects the brand to have exactly one FAIRE location whenever any of its
options use that strategy, and fails the brand's whole sync otherwise. Do not add a "missing FAIRE location" fallback
to the sync; fix the rollout instead.
While the move job moves a brand's products, `FulfilledByFaireMultiLocationProductMigrator` pauses the brand's
warehouse inventory sync in shipping, so the sync can't write the old strategy back onto options already moved. It
resumes the sync once every product has moved. If the move fails, the pause expires on its own after two hours.
When an enrolled or pre-enrolled brand drops to not enrolled, `CatalogBrandEventConsumer` publishes
`ResetFbfOffboardedBrandOptionsJob` to reset its Faire-fulfilled options. Moving between enrolled and pre-enrolled
resets nothing.

It lives in `com.faire.settings.FulfilledByFaireSetting`. In a component test, turn it on with
`settingsMutator.writeSingleValue(FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026, true)`.

## Common pitfalls

- **The BRAND location exists before anything else.** It is created with the brand replica, and both FAIRE-creation
  paths first check that the replica exists, so a brand never has a FAIRE location without a BRAND one. The reconcile
  job relies on this: it remaps the BRAND location and throws when there is none. Don't add a path that creates a
  FAIRE location before the brand replica exists, and don't add fallbacks for a brand with no BRAND location.
- **A location's `managedBy` never changes.** Remap only moves the shipping origin. Don't add a way to relabel a
  location: a FAIRE location holds Faire warehouse stock, and relabeling it would count that stock as the brand's own.
- **Breaking the one-BRAND, at-most-one-FAIRE rule.** Code relies on it: `RealBrandManagedInventoryLocationReader`
  and the job throw on two BRAND locations, and `FaireManagedInventoryLocationCreator` would return whichever of two
  FAIRE locations it reads first. A new path that creates locations MUST keep the rule.
- **Setting off looks like "no location".** With `ENABLE_FBF_MULTI_LOCATION_261026` off, the find-or-create RPC
  returns no token even for a brand catalogs does not know, instead of rejecting it. A new caller that does not check
  the setting first cannot tell the two apart.
- **Equal versions are reapplied.** An event with the same version as the replica is applied again and enqueues the
  job again. That is harmless because the job reconciles from the current state.

## How to test

Component tests cover the job, the consumer, the service, and the find-or-create RPC:

```bash
bazel test //catalogs/src/componentTest/kotlin/com/faire/catalogs/inventory/... \
  --test_filter='InventoryLocationServiceTest|SyncInventoryLocationsToDefaultShippingOriginJobHandlerTest|CatalogsBrandShippingOriginEventConsumerTest|InternalFindOrCreateFaireInventoryLocationActionTest'
```

Unmapped location on brand insert:

```bash
bazel test //catalogs/src/componentTest/catalogs-products/kotlin/com/faire/catalogs/products/fulfillment/... \
  --test_filter=CatalogBrandEventConsumerTest
```

Read RPC validation and the action:

```bash
bazel test \
  //catalogs/src/test/kotlin/com/faire/catalogs/products/inventory/... \
  --test_filter=InternalGetInventoryLocationsRequestValidatorTest
```

```bash
bazel test //catalogs/src/integrationTest/kotlin/com/faire/catalogs/inventory/actions/... \
  --test_filter=InternalGetInventoryLocationsActionTest
```

To exercise a new case end to end in a component test:

1. Seed the catalogs brand replica. That creates the unmapped BRAND location.
2. Publish a `BrandShippingOriginEvent` through `ServiceEventFixture` (BRAND or FAIRE, default or not, deleted or
   not).
3. Run the enqueued `SyncInventoryLocationsToDefaultShippingOriginJob`.
4. Assert the brand's locations: origin token, `managedBy`, and display name.

Negative cases to keep covered: the job runs before the brand replica exists (it retries), only a FAIRE default is
live (no BRAND change), no BRAND location (it throws and creates nothing), two BRAND locations (it throws), the
destination origin already has a location (it throws), an older event version (nothing changes), and the setting off
(no FAIRE location).
