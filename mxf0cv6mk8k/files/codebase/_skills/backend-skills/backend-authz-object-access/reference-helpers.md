# Reference: Faire object-ownership helper catalog

Deep reference for `backend-authz-object-access`. The `SKILL.md` table is the quick lookup; this file
gives the exact signatures, definition sites, correct call-sites, and denial behavior so authoring and
review can name the correct helper. **Line numbers drift — re-confirm the symbol at use time.**

## How a handler gets the caller

```kotlin
val sessionData = sessionDataProvider.getOrThrow()        // core/core-session/.../SessionDataProvider.kt
val retailerToken = sessionData.retailerToken ?: throw forbidden()
val brandToken = sessionData.brandToken ?: throw forbidden()
```

## Structural scoping (prefer over per-endpoint ownership checks)

Bake access control into the service/data layer rather than relying on a per-endpoint `checkUserOf*` /
`checkEmployeeOrUserOf` (humans forget; structure doesn't):

- **Per-access-pattern Query classes** — e.g. `PublicProductQueries` / `BrandProductQueries` /
  `AdminProductQueries`, each scoping its own criteria (lifecycle state, `brandToken`); inject only the one
  matching the endpoint's access level.
- **Owner in the service signature** — `updateResourceForUser(userToken, resourceToken)`, not
  `updateResource(resourceToken)`, so no caller can reach an unscoped path.
- **RAIV (validated identifier)** — construct a typed identifier whose creation performs the access check,
  then query with it (drop-in for existing call sites; PR Faire/backend#205961).
- **Check at each service boundary** — don't trust an upstream check; it breaks under refactoring.

`SessionData` (`core/core-session/core-session-api/.../SessionData.kt`) carries the authenticated
principal's tokens: `retailerToken`, `brandToken` (and `editingAsBrandToken` / `brandOrEditAsBrandToken`),
`userToken`, `accountUserToken`. These are the _only_ trustworthy owner identities — never the
request body/path.

## Ownership / access helpers by object

### Cart / cart item — `CartAuthChecker` (the canonical scoped-load pattern)

- Defined: `core/core-carts/src/main/kotlin/com/faire/carts/v2/CartAuthChecker.kt`
- `assertCartAccess(cartToken: Token<CART>)` / `assertCartItemAccess(cartItemToken: Token<CART_ITEM>)`
- Mechanism: `loadCart(retailerToken, cartToken)` — the load is _scoped by the session retailer_, and a
  foreign cart resolves to `NO_ACCESS → ApiException.unauthorized()`. Also distinguishes inactive carts.
- This is the shape to imitate when adding a new tenant-owned object: a scoped loader, not load-then-compare.

### Brand order — `BrandOrderUtils`

- Defined: `backend/backend-orders/backend-orders-api/.../brand_orders/BrandOrderUtils.kt`
  (impl `backend/backend-orders/.../RealBrandOrderUtils.kt`)
- `checkUserIsBrandOwnerOfBrandOrder(brandOrderToken: Token<BRAND_ORDER>, sessionData: SessionData)` —
  brand-side only; resolves the order's brand and asserts the session owns it. Throws `SessionException`.
- `userIsOwnerOfBrandOrder(brandOrderToken, sessionData)` — accepts the **brand or the retailer** on the
  order (use this on endpoints reachable by both sides). Throws `ApiException.unauthorized()` (401) via
  `checkEmployeeOrUserOfAtLeastOne`, which also permits employees — so it is not a pure tenant-only gate.
- Correct call-site: `BrandOrderApi.kt` (e.g. `getConsolidationDetails`):
  `brandOrderUtils.checkUserIsBrandOwnerOfBrandOrder(token.toToken(), sessionDataProvider.getOrThrow())`.

### Shipping on a brand order — `ShippingOwnershipVerifier`

- Defined: `shipping/src/main/kotlin/com/faire/shipping/authorization/ShippingOwnershipVerifier.kt`
- `verifyOrderOwnership(brandOrderToken)` → loads the order view, then `verifyBrandOwnership(...)`
  (`sessionData.isUserOf(brandToken)`, else capabilities/employee fallback). Throws `UnauthorizedException`.
- Correct call-site: `UploadShippingDocumentsAction` calls `verifyOrderOwnership(...)` **first**. This is
  the twin of the monolith H1 fix — the same upload path in the monolith never got the check.

### Product — `ProductOwnershipChecker` and tenant-scoped finders

- `ProductOwnershipChecker.checkProductOwner(sessionData, productToken: Token<PRODUCT>)` —
  `core/core-products/core-products-api/.../ProductOwnershipChecker.kt` (impl `RealProductOwnershipChecker.kt`).
  Resolves the owning brand via `OwningBrandCache` and asserts the session owns it. Throws `SessionException`.
- Batch: `ProductQueries.findByTokensForBrand(session, productTokens, brandToken)` and
  `singleOrNullByTokenForBrand(session, productToken, brandToken, includeDeleted)` —
  `backend/backend-products/backend-products-persistence/.../ProductQueries.kt`. Tenant-scoped: a foreign
  token simply isn't returned.
- API batch guard: `ProductBatchApiHelper.ensureCurrentUserHasAccessToRequestedProducts(productTokens)` —
  `catalogs/catalogs-products/.../ProductBatchApiHelper.kt`; throws `notFound()` if any token isn't the
  caller's brand. The boolean form is `ProductOwnershipChecker.areProductsOwnedByBrand(brandToken,
productTokens)`; `OwningBrandCache.getOwningBrands(productTokens)` returns the token→brand map that
  `ProductBatchApiHelper` uses.

### Messenger conversation — `ConversationAccessChecker`

- Defined: `messenger/src/main/kotlin/com/faire/messenger/ConversationAccessChecker.kt`
- `check(conversationToken: Token<MESSENGER_CONVERSATION>)` — loads the conversation and requires the
  session's brand **or** retailer to match it. Throws `badRequest("Cannot access conversation")` — note it
  deliberately does **not** distinguish missing-vs-forbidden (no existence oracle).
- For message-keyed endpoints, resolve the message to its conversation first (`DbMessengerMessage.conversation`)
  and then call `check(...)`. Correct call-site: `ReadConversationV3Action` (also `SendMessageV3`, `ListMessagesV3`).

### Guest brand invoice — `BrandInvoiceHmacValidator`

- Defined: `backend/backend-orders/.../brand_invoices/BrandInvoiceHmacValidator.kt`
  (impl `RealBrandInvoiceHmacValidator`)
- `validateHmacTokenIfRequired(brandInvoiceToken: Token<BRAND_INVOICE>, hmacToken: String?)` — skips for
  brand/admin sessions; for guest/guest-retailer invoices requires a valid HMAC. Throws
  `ApiException.unauthorized(...)` when the HMAC is missing or invalid.
- Correct call-sites: `DraftOrdersApi.updateDraftOrder`, `.confirm`, and `.createOrUpdateCustomer` call it
  before touching the invoice.
- **Reality check:** the validator is _conditional_ — it skips brand/admin sessions and logged-in
  non-guest retailers, enforcing the HMAC only for guest/unauthenticated invoice access. It is **not** a
  substitute for a session-derived owner comparison on authenticated paths — pair it with one, as
  `DraftOrdersApi` does. (There is no `ENABLE_BRAND_INVOICE_HMAC_VALIDATION_*` flag in the code.)

### Generic brand/retailer-owned object — `SessionData`

- `checkUserOfBrand(token: Token<BRAND>)` / `checkUserOfRetailer(token: Token<RETAILER>)` — throw
  `SessionException` on mismatch.
- `isUserOf(token): Boolean` — true when the token matches the session retailer or brand/edit-as-brand.
- Or load-then-compare: `requireAuth(loaded.ownerToken == sessionToken)`.

## Finders: safe vs unsafe

| Call                                                                        | Tenant-scoped? | Use                                           |
| --------------------------------------------------------------------------- | -------------- | --------------------------------------------- |
| `ProductQueries.findByTokensForBrand(session, tokens, brandToken)`          | ✅             | preferred                                     |
| `ProductQueries.singleOrNullByTokenForBrand(session, token, brandToken, …)` | ✅             | preferred                                     |
| `EntityWithTokenIdQueries.findByToken / findByTokenOrNull / findByTokens`   | ❌             | only with an ownership check on the same path |
| `*.findMutableByToken(...)`                                                 | ❌             | same — global by token                        |

`findByToken`-family lives on `core/core-persistence/.../EntityWithTokenIdQueries.kt`. There are safe
_extract-only_ helpers (e.g. `BrandOrderQueries.getBrandTokenOfBrandOrder`) that return just the owner
token for a permission check without exposing the row — use those to _build_ a check, not to serve data.

## Footguns

- **`SessionData.checkEmployeeOrUserOf(token)` is `@Deprecated`** ("Do not use for permission checks.
  Check ownership with `isUserOf`…"). It still appears widely (and `ProductOwnershipChecker` calls it
  internally), so it is a _valid_ ownership check to recognize in review — but new code should prefer
  `isUserOf` / `checkUserOfBrand|Retailer` / a scoped loader.
- **`ImageOwnershipChecker.isImageOwnedByBrand(imageToken, brandToken)` is not a safe write gate.** It
  returns `true` when the image's `ownerToken` is `null` (legacy null-owner passthrough) and bypasses for
  Faire workers. For mutations, resolve the true owner and fail closed on null.

## Fail-closed idioms

Prefer 404/403 for an owner mismatch — 401 means "no/invalid credential," which isn't the IDOR case.

- `notFound()` — 404; **preferred for ownership mismatch** so the endpoint isn't an existence oracle.
- `throw forbidden()` — 403; for a missing expected session tenant or a denied owner.
- `SessionException` → 403 via `SessionExceptionMapper` (`checkUserOf*` / the deprecated helpers throw this).
- `requireAuth(condition)` — `core/core-endpoints/.../ApiValidation.kt`; throws `unauthorized()` (**401**).
  Fails closed, but prefer `forbidden()`/`notFound()` for a new ownership check. Some existing scoped
  checkers legitimately raise 401 (`CartAuthChecker`) or 400 (`ConversationAccessChecker`) — recognize
  those, don't flag them.

## Test assertions

From `com.faire.api.*` / `ApiExceptionTestUtils`: `isUnauthorized()` (401), `isForbidden()` (403),
`isNotFound()` (404), `isSessionException()` (403). (Cross-tenant negative-test setup is in SKILL.md.)
