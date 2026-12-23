# Example: `AdminBrandService` decomposition

Completed breakup of `AdminBrandService`. Template for other large services —
not a checklist to re-run on brand admin.

Main caller: `AdminBrandApi`.

## Where each method went

### Moved into existing classes

| Methods                                                                                           | Destination                       | Why                                        |
| ------------------------------------------------------------------------------------------------- | --------------------------------- | ------------------------------------------ |
| `getBrandOrders`, `adjustRetailerShippingCost`                                                    | `AdminBrandOrdersService`         | Already owned brand-order admin work       |
| Exclusivity agreement reads/updates (`getExclusivityAgreements`, `updateExclusivityAgreement`, …) | `ExclusivityAgreementCRUDService` | Exclusivity program already owns this      |
| `updateBrandDefaultAddress`                                                                       | `BrandAddressService`             | Address updates already live here          |
| `softDeleteSubdomain`                                                                             | `BrandSubdomainClaimer`           | Subdomain claim/release already lives here |
| `getSalesforceDataForBrand`                                                                       | `AdminBrandSummaryService`        | Admin brand summary already lives here     |
| `markAsInboundBrand`                                                                              | `BrandAccountService`             | Brand-account lifecycle already lives here |
| `sendFailedValidationFollowUpEmail`                                                               | inlined into `AdminBrandApi`      | Thin API-only helper; no new class needed  |

### New classes (no honest existing home)

| Methods                                                                            | Destination                              |
| ---------------------------------------------------------------------------------- | ---------------------------------------- |
| Comment reads, `updateBrandCommissionRequestAbility`, `markCommissionUpdateAbuser` | `BrandCommentService`                    |
| `getBrand`, `getBrandAccessToken`, `getBrandElevateDate`                           | `AdminBrandProfileFetcher`               |
| `upsertRestrictedProductExemption`                                                 | `BrandRestrictedProductExemptionUpdater` |
| `updateBuybackDiscountPercentage`                                                  | `MakerBuybackEnrollmentUpdater`          |

## PR sequence

1. Brand-order methods → existing `AdminBrandOrdersService`.
2. Exclusivity methods → existing `ExclusivityAgreementCRUDService`.
3. Default-address updates → existing `BrandAddressService`.
4. Final: remaining methods → existing homes or the new classes above; inline the
   email helper into `AdminBrandApi`; delete `AdminBrandService`.

Move into existing classes first. Create new classes and delete the old service
last.
