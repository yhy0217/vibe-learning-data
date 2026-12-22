# Protos

## Proto Definition

- Never use `required` field
- Never modify an existing field number because it breaks the binary serialized objects and messes up the cache.
- Never reuse a field number because it breaks backward-compatibility with other binaries that consume this proto.
  - Instead, annotate the old field with `deprecated = true` and introduce a new field.
- When adding a new field, you can group it with similar fields for consistency, but if
  that makes the tag numbers out of order, always add the following comment at the
  bottom. Always update the comment as new fields are being added to avoid merge
  conflicts where two developers use the same tag number.

```protobuf
/**
 * The tags are out of order. All tag numbers must be unique. When adding fields, also
 * update the field below and the tag number.
 * See [Protocol Buffers](https://www.notion.so/faire/Protocol-Buffers-Protos-ba527d2f70c34ab983b8d0417c6a56ac
 * #6a792ceb9d37498795a117e712b9e7e7) for details.
 * The last tag added was `[yourNewField]`. The next tag number is [nextTagNumber].
 */
```

## Field Naming

Proto field names must always use **camelCase** (e.g., `brandToken`, `createdAt`, `monthlyBudget`),
never snake_case. This intentionally deviates from the standard protobuf convention of snake_case in
order to maintain consistency with Kotlin code style across the codebase.

`buf.yaml` is configured to allow this by disabling the `FIELD_LOWER_SNAKE_CASE` lint rule.

```protobuf
// Good
message Order {
  optional string brandToken = 1;
  optional int64 createdAt = 2;
  optional bool isEligibleForReturn = 3;
}

// Bad — do not use snake_case
message Order {
  optional string brand_token = 1;
  optional int64 created_at = 2;
  optional bool is_eligible_for_return = 3;
}
```

## Validation Annotations on Request Protos

When defining or adding fields to proto request messages, add field-level validation
annotations from `faire/proto-extensions/validation.proto`. These are enforced at runtime
by the input validation framework when the endpoint uses `@EnableInputValidation`.

```protobuf
import "faire/proto-extensions/validation.proto";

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
  // 1: an order line needs at least one unit.
  optional int32 quantity = 4 [(faire.validation.minValue) = 1];
}
```

Guidelines:

- Required string fields should have `notNull` plus a `maxLength` bound
- Repeated fields and maps should have `maxSize` to prevent abuse
- Token fields should always have `(.faire.common.tokenType)`. Add `notNull` if the token must be provided
- Numeric fields should have `minValue` / `maxValue` where appropriate
- Nested message fields inherit validation recursively -- annotate their inner fields too
- Derive each bound from a limit you can name (a sibling field's bound, a column width, a product cap, an
  existing constant) and state the source in the PR description; do not pick a round number

See `protos/src/main/proto/faire/proto-extensions/validation.proto`
for the full list of available annotations.

On the Kotlin endpoint, add one of:

- `@EnableInputValidation` -- blocks invalid requests with 400 Bad Request (preferred)
- `@DisableInputValidation` -- explicitly disables validation (use when the endpoint handles its own validation or not needed)

Every Misk service gets the framework from `FaireMiskServiceModule`, and the monolith installs it
for every endpoint already. Test injectors built without `FaireMiskServiceModule` must install
`OwnedTokenModule` and `ValidationModule()` themselves.

See the `endpoint-input-validation` agent skill for details.

## Creating Proto Instances

- Always use named parameters when creating instances of protos and use the `copy` method
  instead of `newBuilder()`. This results in code that is cleaner with fewer distractions which is also more efficient.
  - One exception is in our search code, where we'll keep using builders for our response
    classes. The code gradually builds up responses to search requests across many steps.
    In this case, we're worried about the memory usage implications of using `copy`.
- Always use named parameters, even when specifying just a single field so that future proto changes are safe.

```kotlin
// Good
Person(
  name = "Bob",
  age = 3,
)

// Bad
Person("Bob")

// Bad
Person.Builder()
  .name("Bob")
  .age(3)
  .build()

// Good
bobPerson.copy(age = 30)

// Bad
bobPerson.newBuilder()
  .age(30)
  .build()
```

## Proto Enums

The proto implementation of enums in iOS has a couple major problems to be mindful of:

### Sibling Namespacing

"Sibling" protos share a namespace for their constants. That means that the following code
would not compile in the iOS proto compiler:

```proto
message BrandOrder {
  enum State {
    FOO = 1;
  }
  enum Type {
    FOO = 1;
  }
}
```

Therefore, a global (top-level) enum should never be added, as these conflicts would be
inevitable. Enums (and any other messages for that matter) should always be scoped
within the inner-most possible context where they make sense.

That means most global enums should actually be nested within the appropriate entities
(like State and Type inside Brand Order on the previous example).

If that still causes conflicts, or a "global" enum is really needed, the following pattern
should be used:

```proto
message BrandOrder {
  message StateEnum {
    enum State {
      FOO = 1;
    }
  }
  message TypeEnum {
    enum Type {
      FOO = 1;
    }
  }
}
```

### The 0-value in enums

As per Proto (at least proto3; it is unclear on proto2) spec, [every enum MUST have a
0-valued field to represent unknown values](https://developers.google.com/protocol-buffers/docs/proto3#enum).
There is some contention about this rule, but is one that iOS relies on.

While it will not outright break if the 0-constant is missing, there are two significant
practical consequences:

- when deserializing a value that is not included, it becomes the unknown entry. if the
  zero entry doesn't exist, it breaks at runtime. if it is something else, that value
  is wrongly used instead, which could cause even more severe issues
- if the enum is used as a key in a `map`, it must have the unknown entry, otherwise the
  map won't compile

For those reasons, and combined with the namespacing issue above, there is a rule
mandating the inclusion of a zero-valued entry, that must be called
`<ENUM_NAME>_UNKNOWN`. For more details check the comments on `EnumZeroConstantTest`.
