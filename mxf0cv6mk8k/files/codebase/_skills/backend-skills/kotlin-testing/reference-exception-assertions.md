# Exception assertion reference

> **Keep in sync with:** `core/core-test-infrastructure/src/main/kotlin/com/faire/api/ApiExceptionTestUtils.kt`
> and `GrpcApiExceptionUtils.kt`

All extensions live in package `com.faire.api` (import the specific function you need).

## Decision tree

Start with `assertThatThrownBy { ... }`.

```text
assertThatThrownBy { ... }
│
├─ HTTP/WebAction or ApiException path?
│   ├─ Match status only → isBadRequest(), isNotFound(), isUnauthorized(), ...
│   ├─ Match status + exact Throwable.message → isBadRequest("exact"), isNotFound("exact"), ...
│   ├─ TypedServiceException → isServiceException(type) or isUnwrappedTypedServiceException<E>(type)
│   ├─ Localized user message → hasLocalizedMessage(LocalizedMessage(...)) or localizedMessageEquals(...)
│   ├─ ApiError proto fields → hasField, hasEntityTokens, hasServiceErrorCode, hasApiErrorStatusCode
│   └─ No dedicated helper for domain type → isInstanceOf<DomainException>()
│
├─ gRPC path?
│   ├─ Exact message → isGrpcInvalidArgument("msg"), isGrpcNotFound("msg"), isStatus(status, msg)
│   └─ Message with dynamic values → same helpers, interpolate in the test: isGrpcNotFound("$productToken not found")
│
├─ Standard JVM exception?
│   └─ Use dedicated helper: isIllegalArgumentException(), isIllegalStateException(), ...
│
└─ Asserting cause chain?
    └─ hasCauseInstanceOf<T>(), hasRootCauseInstanceOf<T>()
```

## Anti-patterns

| Avoid                                            | Prefer                                     | Why                                                 |
| ------------------------------------------------ | ------------------------------------------ | --------------------------------------------------- |
| `.isInstanceOf(Foo::class.java)`                 | `.isInstanceOf<Foo>()`                     | Reified helper in `com.faire.api`; idiomatic Kotlin |
| `.isInstanceOf(BadRequestException::class.java)` | `.isBadRequest()`                          | Handles `ApiException` wrapper + status code        |
| `.isBadRequest().hasMessageContaining("x")`      | `.isBadRequest("exact message")`           | Exact match catches message regressions             |
| `.hasMessageContaining(...)`                     | `.hasMessage("exact")` or message overload | Use string interpolation for dynamic values         |
| Raw AssertJ for HTTP status                      | Faire status helper                        | Clearer failure messages; wrapper-aware             |

## Message assertion rules

**Always assert the exact message.** Use overloads that take `message: String` (`isBadRequest("...")`,
`isIllegalArgumentException("...")`, AssertJ `.hasMessage("...")`, gRPC `isStatus(..., grpcMessage)`).

When the message includes dynamic values (tokens, IDs, timestamps), build the expected string in
the test with string interpolation — do not fall back to `hasMessageContaining` or other `*Containing`
helpers.

```kotlin
// Good — interpolate the dynamic value into the expected message
assertThatThrownBy { action.read(retailerToken) }
    .isNotFound("$retailerToken not found")

// Bad — substring match avoids verifying the full message shape
assertThatThrownBy { action.read(retailerToken) }
    .isNotFound()
    .hasMessageContaining("not found")
```

Avoid `hasMessageContaining`, `hasLocalizedMessageContaining`, `isGrpcInvalidArgumentContaining`,
`isStatusContaining`, and similar `*Containing` helpers in new tests. Prefer exact-match
alternatives; use `hasLocalizedMessage(LocalizedMessage(...))` for localized user-facing errors.

| Prefer (exact)                                                            | Avoid (contains)                                        |
| ------------------------------------------------------------------------- | ------------------------------------------------------- |
| `isBadRequest(message)`, `isNotFound(message)`, status overloads          | `hasMessageContaining`                                  |
| `hasMessage(message)` (AssertJ + overloads)                               | `hasLocalizedMessageContaining`                         |
| `hasLocalizedMessage`, `localizedMessageEquals`                           | `hasDebugMessageContaining`                             |
| `hasServiceErrorCode`                                                     | `hasApiErrorMessage`                                    |
| `isGrpcInvalidArgument(msg)`, `isGrpcNotFound(msg)`, `isStatus(..., msg)` | `isGrpcInvalidArgumentContaining`, `isStatusContaining` |
| String interpolation for dynamic segments                                 | `hasLocalizedTitleContaining`                           |

## Worked examples

### WebAction bad request with exact message

```kotlin
import com.faire.api.isBadRequest
import org.assertj.core.api.Assertions.assertThatThrownBy

// Good
assertThatThrownBy { action.create(invalidRequest) }
    .isBadRequest("email is required")

// Bad
assertThatThrownBy { action.create(invalidRequest) }
    .isInstanceOf(BadRequestException::class.java)
    .hasMessageContaining("email")
```

### Domain exception with no dedicated helper

```kotlin
import com.faire.api.isInstanceOf
import org.assertj.core.api.Assertions.assertThatThrownBy

// Good
assertThatThrownBy { service.renew(token) }.isInstanceOf<CannotRenewAccessTokenException>()

// Bad
assertThatThrownBy { service.renew(token) }
    .isInstanceOf(CannotRenewAccessTokenException::class.java)
```

### TypedServiceException

```kotlin
import com.faire.api.isUnwrappedTypedServiceException
import org.assertj.core.api.Assertions.assertThatThrownBy

assertThatThrownBy { linker.relink(retailer) }
    .isUnwrappedTypedServiceException(IntegrationAppException.Type.RETAILER_ALREADY_LINKED)
    .hasLocalizedMessage(LocalizedMessage("integration_app_exception.retailer_already_linked"))
```

### gRPC invalid argument

```kotlin
import com.faire.api.isGrpcInvalidArgument
import org.assertj.core.api.Assertions.assertThatThrownBy

assertThatThrownBy { action.getProducts(limit = 5) }
    .isGrpcInvalidArgument("Limit must be within [10, 250]")
```

### Message with dynamic values

```kotlin
val retailerToken = Token.generate<RETAILER>()

// Good — exact message with interpolated token
assertThatThrownBy { action.read(retailerToken) }
    .isNotFound("$retailerToken not found")

// Bad — substring match skips the dynamic part of the message
assertThatThrownBy { action.read(retailerToken) }
    .isNotFound()
    .hasMessageContaining("not found")
```

---

## Function catalog

### Reified type helpers

| Function                                       | When to use                                                | Example                                                              |
| ---------------------------------------------- | ---------------------------------------------------------- | -------------------------------------------------------------------- |
| `isInstanceOf<T>()` on `AbstractAssert`        | Assert any value's type without `::class.java`             | `assertThat(result).isInstanceOf<Permanent>()`                       |
| `isNotInstanceOf<T>()` on `AbstractAssert`     | Assert value is not a given type                           | `assertThat(result).isNotInstanceOf<Temporary>()`                    |
| `isInstanceOf<T : Throwable>()`                | Domain/custom exception with no status helper              | `assertThatThrownBy { ... }.isInstanceOf<FooException>()`            |
| `hasCauseInstanceOf<T>()`                      | Direct cause is expected type                              | `.hasCauseInstanceOf<SQLException>()`                                |
| `hasRootCauseInstanceOf<T>()`                  | Root cause is expected type                                | `.hasRootCauseInstanceOf<IOException>()`                             |
| `isUnwrappedTypedServiceException<E, T>(type)` | Typed `ServiceException` thrown directly (not via wrapper) | `.isUnwrappedTypedServiceException<IntegrationAppException>(Type.X)` |

### HTTP status matchers

All status helpers match **both** the JAX-RS/Misk exception type **and** `ApiException` with the
matching status code. Message overloads assert **exact** `Throwable.message` via `hasMessage` (or
`isEqualTo` for `isBadRequest(message, ...)`).

| Function                          | HTTP status              | Message overload                                                               |
| --------------------------------- | ------------------------ | ------------------------------------------------------------------------------ |
| `isBadRequest()`                  | 400                      | `isBadRequest(message)`, `isBadRequest(message, field?, entityToken?)`         |
| `isMultipleBadRequest()`          | 400                      | `isMultipleBadRequest(message)`, `isMultipleBadRequest(message, entityTokens)` |
| `isUnauthorized()`                | 401                      | `isUnauthorized(message)`                                                      |
| `isForbidden()`                   | 403                      | `isForbidden(message)`                                                         |
| `isNotFound()`                    | 404                      | `isNotFound(message)`                                                          |
| `isMultipleNotFound()`            | 404                      | `isMultipleNotFound(message)`                                                  |
| `isConflict()`                    | 409                      | `isConflict(message)`                                                          |
| `isGone()`                        | 410                      | —                                                                              |
| `isPreconditionFailed()`          | 412                      | —                                                                              |
| `isUnprocessableEntity()`         | 422                      | —                                                                              |
| `isTooManyRequests()`             | 429                      | `isTooManyRequests(message)`                                                   |
| `isInternalServerError()`         | 500                      | `isInternalServerError(message)`                                               |
| `isNotImplemented()`              | 501                      | —                                                                              |
| `isUnavailable()`                 | 503                      | `isUnavailable(message)`                                                       |
| `isUpgradeRequired()`             | 426                      | —                                                                              |
| `isSessionException()`            | 403 (session-specific)   | —                                                                              |
| `isIncorrectWriteModeException()` | 403                      | `isIncorrectWriteModeException(message)`                                       |
| `isUnauthorizedException()`       | 401                      | —                                                                              |
| `isExternalException()`           | `ExternalException` type | `isExternalException(message)`                                                 |
| `isNoSuchElement()`               | `NoSuchElementException` | `isNoSuchElement(message)`                                                     |

```kotlin
// Status only
assertThatThrownBy { action.read(id) }.isNotFound()

// Status + exact message
assertThatThrownBy { action.create(req) }.isBadRequest("email is required")

// Bad request with ApiError field and entity token
assertThatThrownBy { action.update(req) }
    .isBadRequest("invalid field", field = "email", entityToken = brandToken)
```

### JVM exception helpers

| Function                       | Message overload                      | When to use                      |
| ------------------------------ | ------------------------------------- | -------------------------------- |
| `isIllegalArgumentException()` | `isIllegalArgumentException(message)` | Input validation failures        |
| `isIllegalStateException()`    | `isIllegalStateException(message)`    | Invalid state transitions        |
| `isNullPointerException()`     | —                                     | Unexpected null dereference      |
| `isArithmeticException()`      | —                                     | Division by zero, overflow       |
| `isIllegalCurrencyException()` | —                                     | Invalid currency code            |
| `isPersistenceException()`     | —                                     | Hibernate/JPA persistence errors |

```kotlin
assertThatThrownBy { validator.validate(input) }
    .isIllegalArgumentException("name must not be blank")
```

### Service / typed exception helpers

| Function                                                                                                | When to use                                                                                                   |
| ------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------- |
| `isServiceException(type)`                                                                              | Exception is `ServiceException` or wrapped in `EndpointExceptionWrapper`; assert `TypedServiceException.Type` |
| `isOktaSSOException(type, passedInURI)`                                                                 | Okta SSO redirect failures                                                                                    |
| `isParameterizedServiceException(type, vararg expectedArgs)`                                            | Service exception with localized format args                                                                  |
| `localizedMessageEquals(localizedMessage)`                                                              | `EndpointExceptionWrapper` → compare `ServiceException.localizedMessage` key + args                           |
| `hasLocalizedMessage(localizedMessage)` on `AbstractThrowableAssert<*, E>` where `E : ServiceException` | Direct `ServiceException` with exact localization key + args                                                  |

```kotlin
assertThatThrownBy { action.link(retailer) }
    .isServiceException(IntegrationAppException.Type.RETAILER_ALREADY_LINKED)

assertThatThrownBy { action.signIn() }
    .localizedMessageEquals(LocalizedMessage("user_validation.brand_signup_on_shopify_retailer_app"))
```

### ApiError / EndpointExceptionWrapper field assertions

Use when testing WebAction/userTester calls that throw `EndpointExceptionWrapper` with an `ApiError`
response entity. Do **not** chain `isBadRequest()` (or other status helpers that match
`BadRequestException`/`ApiException`) before these helpers — they require `EndpointExceptionWrapper`.
Use `hasApiErrorStatusCode(400)` for status checks, or `isServiceException(type)` when asserting a
typed service error.

| Function                              | Match type | When to use                                                                    |
| ------------------------------------- | ---------- | ------------------------------------------------------------------------------ |
| `hasField(field)`                     | Exact      | Assert `ApiError.field_`                                                       |
| `hasEntityTokens(tokens)`             | Exact set  | Assert `ApiError.entityTokens` (any order)                                     |
| `hasServiceErrorCode(code)`           | Exact      | Assert `ApiError.serviceErrorCode`                                             |
| `hasApiErrorStatusCode(statusCode)`   | Exact      | Assert `ApiError.statusCode`                                                   |
| `hasLocalizedMessageContaining(text)` | Contains   | **Avoid** — prefer `hasLocalizedMessage(LocalizedMessage(...))`                |
| `hasDebugMessageContaining(text)`     | Contains   | **Avoid** — wrapper debug message; correct type for `EndpointExceptionWrapper` |
| `hasLocalizedTitleContaining(text)`   | Contains   | **Avoid** — prefer exact title assertion                                       |
| `hasApiErrorMessage(text)`            | Contains   | **Avoid** — prefer exact localized message assertion                           |

```kotlin
import com.faire.api.hasApiErrorStatusCode
import com.faire.api.hasField
import com.faire.api.hasServiceErrorCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.eclipse.jetty.http.HttpStatus.BAD_REQUEST_400

assertThatThrownBy { userTester.updateProduct(invalid) }
    .hasApiErrorStatusCode(BAD_REQUEST_400)
    .hasField("wholesalePrice")
    .hasServiceErrorCode("INVALID_PRICE")

// Or, when asserting a typed service error:
assertThatThrownBy { userTester.inviteUserToRetailer(null, "New", "User") }
    .isServiceException(MISSING_EMAIL_ADDRESS)
    .hasField("email")
```

### ApiException-only assertions

Use when the thrown exception is `ApiException` directly (not `EndpointExceptionWrapper`). Do not
use these helpers on WebAction wrapper throws — use the `EndpointExceptionWrapper` helpers above.

| Function                     | Match type | When to use                                                                         |
| ---------------------------- | ---------- | ----------------------------------------------------------------------------------- |
| `containsDebugMessage(text)` | Contains   | **Avoid** — `ApiException.error.debugMessage`; prefer exact assertion when possible |

```kotlin
import com.faire.api.containsDebugMessage
import org.assertj.core.api.Assertions.assertThatThrownBy

assertThatThrownBy {
    userTester.buyShipWithFaireShippingRate(brandOrderToken, rate)
}.containsDebugMessage("""{"errors":[{"field":"test_field","message":"..."}]}""")
```

### gRPC helpers

Defined in `GrpcApiExceptionUtils.kt`. Import from `com.faire.api`.

| Function                                       | Match type                                  | When to use                                                          |
| ---------------------------------------------- | ------------------------------------------- | -------------------------------------------------------------------- |
| `isGrpcException()`                            | Type                                        | Assert thrown exception is `GrpcException`                           |
| `isStatus(status, grpcMessage?)`               | Exact status + optional exact message       | General gRPC status assertion                                        |
| `isStatusContaining(status, grpcMessage?)`     | Contains                                    | **Avoid** — prefer `isStatus` with interpolated message              |
| `isGrpcInvalidArgument(grpcMessage?)`          | `INVALID_ARGUMENT` + optional exact message | Validation errors on gRPC endpoints                                  |
| `isGrpcInvalidArgumentContaining(grpcMessage)` | Contains                                    | **Avoid** — prefer `isGrpcInvalidArgument` with interpolated message |
| `isGrpcNotFound(grpcMessage?)`                 | `NOT_FOUND` + optional exact message        | Resource not found on gRPC                                           |

```kotlin
assertThatThrownBy { rpc.getProducts(request) }
    .isGrpcInvalidArgument("Limit must be within [10, 250]")

assertThatThrownBy { rpc.getProduct(token) }
    .isGrpcNotFound("$token not found")
```
