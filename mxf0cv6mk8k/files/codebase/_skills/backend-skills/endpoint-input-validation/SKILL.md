---
name: endpoint-input-validation
description: Add input validation to API endpoints, RPC endpoints and proto request messages. Use when creating or modifying API endpoints (Api classes, Misk Actions, gRPC services) or adding fields to request protos.
paths:
  - protos/**/*.proto
  - core/core-validation/**
  - "**/src/main/kotlin/**/*Api.kt"
  - "**/src/main/kotlin/**/*ApiV*.kt"
  - "**/src/main/kotlin/**/*Action.kt"
  - "**/src/main/kotlin/**/*Rpc.kt"
metadata:
  id: e9e5fdcf-3a5e-44a8-a0db-2dcfc3cbc173
  version: 4
  product_area: INFRA
---

# Endpoint Input Validation

## Step 1: Add Proto Field Annotations

In the request `.proto` file, add validation annotations from
`faire/proto-extensions/validation.proto`.

```proto
import "faire/proto-extensions/validation.proto";
```

```proto
message CreateWidgetRequest {
  // 255: the widgets.name column is VARCHAR(255).
  optional string name = 1 [
    (faire.validation.validationRule) = notNull,
    (faire.validation.maxLength) = 255
  ];
  // 255: the widgets.email column is VARCHAR(255).
  optional string email = 2 [
    (faire.validation.validationRule) = emailFormat,
    (faire.validation.maxLength) = 255
  ];
  // 20: the widget editor lets a user add at most 20 tags.
  repeated string tags = 3 [(faire.validation.maxSize) = 20];
}
```

### Annotation Guidelines

- Required string fields should have `notNull` plus a `maxLength` bound
- Repeated fields and maps should have `maxSize` to prevent abuse
- Token fields should always have `(.faire.common.tokenType)`. Add `notNull` if the token must be provided
- Numeric fields should have `minValue` / `maxValue` where appropriate
- Nested message fields inherit validation recursively -- annotate their inner fields too
- Multiple rules can be stacked on one field (e.g., `notNull` + `emailFormat`)
- Every numeric bound (`maxLength`, `maxSize`, `minValue`, `maxValue`) must come from a limit you can
  name: the bound on the same kind of field elsewhere in the request or a sibling request, a column
  width, a UI or product cap, or an existing constant. Reuse that value and state its source in the PR
  description. A round number with no source (`100`, `1000`) is a guess
- If you're unclear on which validation rules to apply, or no limit exists to derive a bound from, ask
  for clarification rather than guessing

See `protos/src/main/proto/faire/proto-extensions/validation.proto`
for the full list of available annotations and `ValidationRule` enum values.

## Step 2: Add Enforcement Annotation on Endpoint

Add `@EnableInputValidation` to the endpoint method.

```kotlin
@Post("/api/example")
@EnableInputValidation
fun createExample(@RequestBody request: CreateExampleRequest): CreateExampleResponse {
    // ...
}
```

### Required Imports

```kotlin
import com.faire.validation.annotations.EnableInputValidation
```

### Applies To

- Jersey resource methods (`@POST`, `@PUT`, `@PATCH`) that accept a Wire proto `Message` parameter
- Misk action methods (`@Post`, `@Put`, `@Patch`) that accept a `@RequestBody` proto parameter
- gRPC service methods with proto request parameters

## Step 3: Confirm the Framework Is Installed

Every Misk service gets the framework from `FaireMiskServiceModule`, which installs
`OwnedTokenModule` and `ValidationModule()`, so annotating the endpoint is enough in production.
The monolith installs the framework for every endpoint already.

Test injectors that are built without `FaireMiskServiceModule` (most `Test*Module`s) must install
both themselves, or annotated endpoints are not validated in tests:

```kotlin
install(OwnedTokenModule)
install(ValidationModule())
```

`ValidationModule` alone fails at boot, because `ValidatorFactory` injects
`OwnedTokenHandlerService`.

## Turning Validation On for a Service That Was Not Validating

Annotating a service's first endpoints starts validating them on the next deploy, and validation walks
the whole request graph -- a field carrying `(.faire.common.tokenType)` is validated with no
explicit rule -- so input the service accepts today may start getting rejected with a 400.

`InputValidationRolloutSettings` decides per request whether a failure rejects the request or is
only reported. **It is read only by the Misk `RequestValidationInterceptor`.** The monolith's Jersey
readers (`WireMessageBodyReader`, `GsonMessageBodyReader`) always enforce whenever
`@EnableInputValidation` is present, so monitor mode is not available for monolith endpoints and
flipping these settings will not stop a monolith endpoint returning 400.

For a Misk service, set `INPUT_VALIDATION_MONITOR_ONLY` to true before the annotations land: failures
are then logged but nothing is rejected. `ValidationResultHandler` logs each one at
WARN with queryable fields, so in Datadog filter
`@custom_log_details.validationOutcome:MONITOR_ONLY` and group by
`@custom_log_details.validationMessageName` to see which requests would be rejected. Set the
setting back to false once that is quiet across a full traffic cycle -- low-traffic admin, seeder
and batch endpoints may only run weekly. `INPUT_VALIDATION_MONITOR_ONLY_REQUEST_MESSAGES`
holds back individual request messages once the rest of the service is enforcing.

Monitor mode does not reject, so callers never back off. To keep log ingest bounded the monitor log
is throttled per request-message type (one entry per minute per message), so you learn _which_
messages would be rejected but not how many requests are affected. If you need volume rather than
presence -- for example on a high-traffic service -- add a counter before turning monitor mode on,
rather than reading it off the logs.

For an endpoint whose validation is wrong rather than whose callers are, fix the proto annotations
or use `@DisableInputValidation` instead of leaving it in monitor mode.

## When Modifying Existing Endpoints

- **Adding new fields or a new request proto** -- add validation annotations to the new
  fields and `@EnableInputValidation` on the endpoint.
  Only annotated fields are validated, so existing unannotated fields are unaffected.
- **No proto changes** (business logic only) -- no validation changes needed.
