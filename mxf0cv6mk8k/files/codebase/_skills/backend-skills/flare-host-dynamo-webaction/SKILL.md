---
name: flare-host-dynamo-webaction
description: >
  Expose a flare-host DynamoBackedDataProvider as a REST API endpoint.
  Creates the proto definitions, Kotlin WebAction, integration test, and wires up the module.
  Use when the user asks to "expose", "wrap", or "create an API for" a DynamoBackedDataProvider
  in flare-host.
metadata:
  id: f8084c14-b1e7-4a7e-920d-d0d463f37e5d
  version: 5
  product_area: AI_TOOLS
---

# Expose a DynamoBackedDataProvider via REST API (flare-host)

This skill creates a Misk WebAction that exposes an existing `TypedDynamoBackedDataProvider`
in `flare-host` as a `GET` or `POST` endpoint — see [HTTP method](#http-method). It generates:

1. A proto file with response and value messages, plus a request message when the endpoint takes parameters
2. A Kotlin WebAction class with `toProto()` conversion
3. An integration test
4. Registration in `FlareHostCommonModule`

## Prerequisites

Before starting, you need from the user:

- **Provider class**: The fully qualified path to the `DynamoBackedDataProvider` (e.g.,
  `flare-host/src/main/kotlin/com/faire/flare_host/dynamo/CompassPdpProductAspectsDynamoBackedDataProvider.kt`)
- **URL suffix**: The API path suffix using hyphens (e.g., `compass-pdp-product-aspects`). The full URL
  will be `/api/flare-host/dynamo/{suffix}`. Always use hyphens (`-`), not underscores (`_`).
- **Proto file location**: Where to put the proto file (e.g.,
  `protos/src/main/proto/faire/compass/compass_pdp_product_aspects.proto`)

## Naming Conventions (Critical)

These conventions apply uniformly across the TableDef, data class, proto, action, and tests:

### HTTP method

Pick the method from whether the caller supplies parameters:

| Endpoint takes                                            | Method  | Request body                       |
| --------------------------------------------------------- | ------- | ---------------------------------- |
| Caller-supplied keys (e.g. `productTokens`)               | `@Post` | `@RequestBody {Name}Request`       |
| No parameters — keys derived server-side from the session | `@Get`  | None, and **no** `Request` message |

An endpoint with no parameters MUST use `@Get` with no request body, and MUST NOT define an
empty `{Name}Request` message just to have one. Do not add a parameter solely to justify a
`@Post`.

Deriving the key from the session rather than accepting it in the request is also what keeps
these endpoints free of IDOR risk — the caller cannot ask for another tenant's row. See
`AiToolsServiceAccountChecker.requireAiToolsRetailerSession()`.

### Field names: No entity-specific prefixes

Field names must be **clean and generic** — do NOT prefix with the entity name. The same
field name should be used consistently across all layers:

| Layer            | Example (correct)      | Example (WRONG)             |
| ---------------- | ---------------------- | --------------------------- |
| TableDef val     | `val name = ...`       | `val brandName = ...`       |
| Data class field | `val name: String?`    | `val brandName: String?`    |
| Proto field      | `optional string name` | `optional string brandName` |

The DynamoDB column name string (e.g., `"brand_name"`) is the only place the prefix appears.

### Proto message names: No "Get" prefix, no "Proto" suffix

- **Value message**: Same name as the Kotlin data class. No `Proto` suffix.
  `BrandData` (not `BrandDataProto`, not `GetBrandData`)
- **Request message**: `{ProviderShortName}Request`
  `CompassDataLibraryBrandsRequest` (not `GetCompassDataLibraryBrandsRequest`).
  Omit entirely for a no-parameter `@Get` endpoint — see [HTTP method](#http-method).
- **Response message**: `{ProviderShortName}Response`
  `CompassDataLibraryBrandsResponse` (not `GetCompassDataLibraryBrandsResponse`)

### Request/Response field names: Context-specific, not generic

Do NOT use generic `keys` / `entries`. Use context-specific names:

| Entity   | Request keys field | Response map field |
| -------- | ------------------ | ------------------ |
| Brand    | `brandTokens`      | `brandData`        |
| Product  | `productTokens`    | `productData`      |
| Retailer | `retailerTokens`   | `retailerData`     |

Pattern: `{entity}Tokens` for request, `{entity}Data` (or descriptive name) for response.

### Action class name: No "Get" prefix

`CompassPdpProductAspectsAction` (not `GetCompassPdpProductAspectsAction`)

### Data classes: Value type for the provider

The value type (e.g. `ChatInitialPillsRecord`, `ProductAspectsRecord`) can be **top-level** in the same file/package as the provider or **nested** inside the provider class; Kotlin allows both. Prefer top-level when creating new providers for consistency and to keep the provider class focused.

**Visibility**: Make the value data class, the provider class, and the WebAction class **internal** by default (module-private). This keeps flare-host implementation details from leaking outside the module.

```kotlin
// In the provider file: top-level record (common style), internal by default
internal data class ChatInitialPillsRecord(
    val questions: List<String>,
)

internal class CompassPdpChatInitialPillsDynamoBackedDataProvider ... :
    TypedDynamoBackedDataProvider<..., Token<PRODUCT>, ChatInitialPillsRecord>(...) {
    companion object { ... }
}
```

## Step-by-step Process

### Step 1: Analyze the Provider

Read the provider file. Extract:

- The **key type** (e.g., `Token<BRAND>`, `Token<PRODUCT>`) from the `TypedDynamoBackedDataProvider` generic parameters.
- The **value data class** (e.g., `ChatInitialPillsRecord`, `ProductAspectsRecord`) — often top-level in the same file/package as the provider, or nested in the provider class.
- All **fields** of the data class, including their Kotlin types and nullability.
- Any **nested data classes** used by the value class (e.g., `TopShopMetric` inside `BrandData`).

If the existing provider has prefixed `TableDef` val names, see
`references/tabledef-conventions.md` before proceeding.

Key type determines the token type annotation in the proto. Common mappings:

| Kotlin key type   | Proto token type |
| ----------------- | ---------------- |
| `Token<BRAND>`    | `BRAND`          |
| `Token<PRODUCT>`  | `PRODUCT`        |
| `Token<RETAILER>` | `RETAILER`       |

### Step 2: Create the Proto File

Create a `.proto` file at the specified location. Use `syntax = "proto2"` and
`package faire.compass` with `option java_package = "com.faire.compass.proto"` (or whatever
package the user specifies).

#### Field type mappings (Kotlin -> Proto)

| Kotlin type                             | Proto type                                                           | Notes                                                                                                  |
| --------------------------------------- | -------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------ |
| `String?`                               | `optional string`                                                    |                                                                                                        |
| `Long?`                                 | `optional int64`                                                     |                                                                                                        |
| `Double?`                               | `optional double`                                                    |                                                                                                        |
| `Boolean?`                              | `optional bool`                                                      |                                                                                                        |
| `Int?`                                  | `optional int32`                                                     |                                                                                                        |
| `Token<X>`                              | `optional string` with token annotation                              | Add `[(.faire.common.tokenType) = X]`                                                                  |
| `List<String>?`                         | `repeated string`                                                    |                                                                                                        |
| `Map<String, String>?`                  | `map<string, string>`                                                |                                                                                                        |
| `Map<String, NestedType>?`              | `map<string, NestedType>`                                            | Define `NestedType` message too                                                                        |
| `Country?`                              | `optional indigofair.iso3166.ISO3166Alpha3`                          | Import `faire/geography/iso3166.proto`                                                                 |
| `StateOrProvinceData?`                  | `optional indigofair.data.StateOrProvince`                           | Import `faire/geography/state_or_province.proto`                                                       |
| `LoyaltyProgramCriteria.CriteriaState?` | `optional indigofair.brand.crm.LoyaltyProgramCriteria.CriteriaState` | Import `faire/brand_loyalty/loyalty_program_criteria.proto`                                            |
| `ProductOption.OrderabilityType?`       | `optional indigofair.data.ProductOption.OrderabilityType`            | Import `faire/products/products_core.proto`                                                            |
| `Product.State?`                        | `optional indigofair.data.Product.State`                             | Import `faire/products/products_core.proto`                                                            |
| `Long?` // epoch-millis timestamp       | `optional int64`                                                     | Add `[(faire.protobuf.validation) = TIMESTAMP_MILLIS]`; import `faire/proto-extensions/protobuf.proto` |

**Important**: For enum-like types (`Country`, `StateOrProvinceData`, `CriteriaState`, etc.),
search the existing proto files in the repo for matching proto enum definitions before
falling back to `string`. Use the `Grep` tool to search for the Kotlin type name in proto files.

#### Token annotations

Token fields must have the annotation `[(.faire.common.tokenType) = TOKEN_TYPE]`.
This requires `import "faire/common/token.proto";` in the proto file.

The request tokens field (e.g., `productTokens`) must also have this annotation.

#### Proto imports needed

Always import `faire/common/token.proto` (for token annotations). Add other imports based on
field types used (see table above).

#### Examples

See `references/proto-examples.md` for a simple provider (Product Aspects) and a complex
provider with nested types and enums (Brands).

### Step 3: Update the Proto BUILD.bazel

Each proto file has a `wire_kotlin_compile` target and a matching `kt_jvm_library` `_jar`
target in the `BUILD.bazel` beside it (for Compass, `protos/src/main/proto/faire/compass/BUILD.bazel`;
copy an existing pair such as `faire_compass_brand_data`). If the proto file imports types from
other proto packages, add the imported target to the `wire_kotlin_compile` `deps` and its `_jar`
target to the `kt_jvm_library` `deps`.

Common proto dependency mappings (`//protos/src/main/proto/faire/` prefix omitted):

| Proto import                                         | `wire_kotlin_compile` dep                           |
| ---------------------------------------------------- | --------------------------------------------------- |
| `faire/common/token.proto`                           | `common:faire_common_token`                         |
| `faire/geography/iso3166.proto`                      | `geography:faire_geography_iso3166`                 |
| `faire/geography/state_or_province.proto`            | `geography:faire_geography_state_or_province`       |
| `faire/brand_loyalty/loyalty_program_criteria.proto` | `brand_loyalty:indigofair_loyalty_program_criteria` |
| `faire/products/products_core.proto`                 | `products:faire_products_products_core`             |
| `faire/proto-extensions/protobuf.proto`              | `proto-extensions:faire_proto_extensions_protobuf`  |

The `kt_jvm_library` dep is the same label with a `_jar` suffix. Keep `deps` sorted
alphabetically. For missing-dependency build errors, see [fix-bazel](../fix-bazel/SKILL.md).

### Step 4: Build Protos

Run `bazel build //protos/{proto-project}/...` (see run-bazel) to generate the Kotlin proto
classes. Verify it succeeds.

### Step 5: Create the WebAction Class

Create the action file at:
`flare-host/src/main/kotlin/com/faire/flare_host/dynamo/{ActionName}.kt`

The action class name should match the provider name without `DynamoBackedDataProvider` suffix
(e.g., `CompassPdpProductAspectsDynamoBackedDataProvider` -> `CompassPdpProductAspectsAction`).

#### Import aliasing

Since the proto value message has the same name as the Kotlin data class, use an import alias
for the proto class:

```kotlin
import com.faire.compass.proto.ProductAspectsRecord as ProductAspectsRecordProto
```

The alias should be `{DataClassName}Proto`.

#### Action structure

See `references/action-template.md` for the full scaffold — both the `@Post` variant (caller
supplies keys) and the no-parameter `@Get` variant, where the action takes no arguments and there
is no request proto because the key comes from the session instead. Live example for the latter:
`flare-host/src/main/kotlin/com/faire/flare_host/dynamo/RetailerPreviouslyOrderedProductsAction.kt`.

Note `requireAiToolsRetailerSession` (not `requireAiTools`) — it returns the
delegated retailer token from the session, so the caller cannot name another retailer.

#### `toProto()` conversion rules

Expression body functions **must** have an explicit return type (detekt rule
`SpecifyExpressionBodyFunctionReturnType`). Always write
`private fun X.toProto(): XProto = XProto(...)`, not `private fun X.toProto() = XProto(...)`.

The `toProto()` extension function maps each Kotlin data class field to its proto equivalent.
Apply these conversion patterns:

| Kotlin field type                | Proto conversion                                                                                                                             |
| -------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------- |
| `String?`                        | Direct assignment: `fieldName = fieldName`                                                                                                   |
| `Long?`, `Double?`, etc.         | Direct assignment: `fieldName = fieldName`                                                                                                   |
| `Boolean?`                       | Direct assignment: `fieldName = fieldName`                                                                                                   |
| `Token<X>?`                      | Extract id: `token = token?.id`                                                                                                              |
| `Token<X>` (non-null)            | Extract id: `token = token.id`                                                                                                               |
| `List<T>?`                       | Handle null: `fieldName = fieldName.orEmpty()`                                                                                               |
| `Map<String, String>?`           | Handle null: `fieldName = fieldName.orEmpty()`                                                                                               |
| `Map<String, String?>?`          | Filter nulls: `fieldName = fieldName?.filterNotNullValues().orEmpty()`                                                                       |
| `Map<String, NestedType>?`       | Map values: `fieldName = fieldName?.mapValues { (_, v) -> v.toProto() }.orEmpty()`                                                           |
| `NestedType?`                    | Convert: `fieldName = fieldName?.toProto()`                                                                                                  |
| `Country?`                       | Convert to enum: `fieldName = fieldName?.let { ISO3166Alpha3.valueOf(it.name) }` (import `com.faire.proto.iso3166.ISO3166Alpha3`)            |
| `StateOrProvinceData?`           | Convert to enum: `fieldName = fieldName?.let { StateOrProvince.valueOf(it.name) }` (import `com.faire.proto.data.StateOrProvince`)           |
| Kotlin enum mapped to proto enum | Direct assignment if the Kotlin field is already the proto enum type. Otherwise: `fieldName = fieldName?.let { ProtoEnum.valueOf(it.name) }` |

For each nested data class, create a separate `toProto()` extension function within the action.

#### Auth utility

Both helpers live on `AiToolsServiceAccountChecker`
(`core/core-capabilities/core-capabilities-api/src/main/kotlin/com/faire/capabilities/AiToolsServiceAccountChecker.kt`).
Inject it as a constructor param (`private val aiToolsServiceAccountChecker: AiToolsServiceAccountChecker`) —
do not recreate this class, and read it rather than trusting a copy here.

| Method                                                         | Use when                                                   | Returns           |
| -------------------------------------------------------------- | ---------------------------------------------------------- | ----------------- |
| `aiToolsServiceAccountChecker.requireAiTools()`                | The caller supplies the keys                               | `Unit`            |
| `aiToolsServiceAccountChecker.requireAiToolsRetailerSession()` | The response is scoped to the calling retailer (no params) | `Token<RETAILER>` |

Both throw `ApiException.unauthorized` when the caller is not one of the AI Tools service accounts
(`AI_TOOLS` or `AI_TOOLS_FAIRE_WORKERS`).
`requireAiToolsRetailerSession` additionally requires the session to be delegated for a
retailer, and returns that token — so a tenant-scoped endpoint never accepts a retailer token
in its request. See "Negative auth tests" under Step 9 for the required test coverage.

#### Pick the key source before the endpoint shape

If the Dynamo key _is_ the caller's own tenant token — one row per retailer, keyed by the retailer
token — it MUST come from the session via `requireAiToolsRetailerSession()`, and the endpoint MUST be
the no-parameter `@Get`. The caller has nothing to choose, so accepting the token in the request buys
no expressiveness and costs the scoping: `requireAiTools()` only checks _which service account_ is
calling, not _which retailer_, so a `@Post` taking `retailerTokens` lets any retailer-delegated
session read any other retailer's row.

The `@Post` + `{Name}Request` shape is for keys the caller has to pick out of a set. Owning the
entities does not change that — a retailer naming one of their own hundreds of orders or carts is
exactly what the request field is for. What it does add is a second obligation: when the rows are
tenant-owned, `requireAiTools()` alone is not enough, and the action has to establish that the named
entities belong to the caller before returning them.

### Step 6: Register in FlareHostCommonModule

Add to `flare-host/src/main/kotlin/com/faire/flare_host/FlareHostCommonModule.kt`:

1. Import the new action class
2. Add `install(WebActionModule.create<YourNewAction>())` inside the `configure()` method

Keep the `install(WebActionModule.create<...>())` lines grouped with the other dynamo actions.

### Step 7: Update flare-host BUILD.bazel deps (if needed)

If the new proto's `_jar` target is not already a dependency, add it to `deps` in
`flare-host/src/main/kotlin/BUILD.bazel`:

```python
"//protos/src/main/proto/faire/compass:faire_compass_<name>_jar",
```

Also add it to the integration test package's `BUILD.bazel`
(`flare-host/src/integrationTest/kotlin/com/faire/flare_host/apps/compass/dynamo/actions/BUILD.bazel`).

### Step 8: Build and Compile

Run:

```bash
bazel build //flare-host/...   # see run-bazel
```

Fix any compilation errors. Common issues:

- Missing imports (add them)
- Nullability mismatches (see conversion rules above)
- Missing proto dependency (add it to the `BUILD.bazel` deps; see Steps 3 and 7)

### Step 9: Create Integration Test

Create at:
`flare-host/src/integrationTest/kotlin/com/faire/flare_host/dynamo/{ActionName}Test.kt`

#### Test structure

See `references/test-template.md` for the full scaffold: the standard `@Post` test class (empty
case, populated case, missing-key case) and the negative auth tests for a no-parameter `@Get`
endpoint.

#### Negative auth tests (no-parameter `@Get` endpoint)

A no-parameter `@Get` derives its key from the session, so both auth rejections in
`requireAiToolsRetailerSession` need coverage: a non-`AI_TOOLS` caller, and `AI_TOOLS` with no
delegated retailer. Live example:
`flare-host/src/integrationTest/kotlin/com/faire/flare_host/dynamo/RetailerPreviouslyOrderedProductsActionTest.kt`.

Use the `isUnauthorized("exact message")` extension from `com.faire.api`. Do **not** use
`isInstanceOf(UnauthorizedException::class.java)` — it misses the `ApiException` wrapper and
produces an unhelpful failure message when the exception is rethrown.

#### Test naming conventions (detekt)

The injected `TestSessionDataProvider` member must be named `sessionDataProvider`
(strip the `Test` prefix per the `TestClassInjectedMemberMustFollowNamingConventions` detekt rule).

#### Test value construction

When constructing test data class instances:

- Use `Token.generate<TOKEN_TYPE>()` for token fields
- Use `null` for nullable fields that are complex types (Country, enums, nested objects) unless testing those specifically
- Use simple placeholder strings, numbers, booleans for primitive fields
- For `Map` fields, use `mapOf("key1" to "val1")`
- For `List` fields, use `listOf("item1")`

When constructing expected proto values in assertions:

- Token fields: use `key.id` (the string value)
- `map` proto fields are non-nullable — use `mapOf()` if the Kotlin value is null, or provide the expected map
- `repeated` proto fields are non-nullable — use `listOf()` if the Kotlin value is null, or provide the expected list
- All other optional fields can be `null`

### Step 10: Run Detekt

Run:

```bash
./trunk fmt
bazel build //flare-host/... --config=remote_cache
```

Detekt auto-correct is disabled in Bazel (`DETEKT_FLAG_AUTO_CORRECT = False` in
`detekt.configs.bzl`). Use `./trunk fmt` for formatting, then `bazel build` the
flare-host tree to confirm Detekt targets are clean.

### Step 11: Run Integration Tests

Run:

```bash
bazel test //flare-host/src/integrationTest/kotlin/com/faire/flare_host/dynamo/...   # see run-bazel
```

Fix any test failures and re-run.

## TableDef Naming Convention

Applies only if you are also creating or fixing the provider's `TableDef` — i.e. a new provider,
or an existing one whose `TableDef` val names are entity-prefixed. Skip this if the provider
already exists and its `TableDef` val names are already clean. See
`references/tabledef-conventions.md` for the convention and example.

## Checklist

Before completing, verify:

- [ ] Method matches the endpoint shape: `@Get` with no request body when there are no parameters, `@Post` otherwise
- [ ] No empty `{Name}Request` message exists just to give a `@Post` a body
- [ ] Proto file created with correct field types, token annotations, no "Get" prefix, no "Proto" suffix
- [ ] Proto field names match data class field names (no entity-specific prefixes)
- [ ] Request uses context-specific token field name (e.g., `productTokens`, not `keys`)
- [ ] Response uses context-specific map field name (e.g., `productAspects`, not `entries`)
- [ ] Proto `BUILD.bazel` has all needed dependencies
- [ ] `bazel build //protos/... --config=remote_cache` succeeds
- [ ] Value data class is defined (top-level or nested in the provider; top-level preferred for new code)
- [ ] Action class created with `toProto()` conversion, `@UserSession`, and `aiToolsServiceAccountChecker.requireAiTools()`
- [ ] Action uses `results.entries.associate { (token, record) -> token.id to record.toProto() }` (not `results.map { ... }.toMap()`)
- [ ] Action class has no "Get" prefix
- [ ] Action registered in `FlareHostCommonModule`
- [ ] Integration test created: the 3 standard cases for a `@Post`; for a no-parameter `@Get`, a populated
      case, an empty case, and the two auth rejections
- [ ] Test uses context-specific request/response field names
- [ ] Test sets up `AI_TOOLS` service account session in `@BeforeEach`
- [ ] `bazel build //flare-host/...` succeeds
- [ ] Detekt passes, including the type-resolution targets (see [fix-detekt](../fix-detekt/SKILL.md))
- [ ] Integration tests pass
