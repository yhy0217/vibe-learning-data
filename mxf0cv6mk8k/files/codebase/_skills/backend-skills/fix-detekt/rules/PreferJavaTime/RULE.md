# PreferJavaTime

Use `java.time.Duration` in new code. To fix a finding, replace the Joda duration and update only its usages in the
flagged Kotlin file. Leave other Kotlin files alone: use a bridge at existing API boundaries rather than changing
callers or callees. This rule does not ask you to migrate `org.joda.time.DateTime` or other Joda types.

## Rewrite the duration

| Joda                                                            | Java                                        |
| --------------------------------------------------------------- | ------------------------------------------- |
| `Duration.millis(n)` or `Duration(n)` with a millisecond `Long` | `Duration.ofMillis(n)`                      |
| `Duration.standardSeconds(n)`                                   | `Duration.ofSeconds(n)`                     |
| `Duration.standardMinutes(n)`                                   | `Duration.ofMinutes(n)`                     |
| `Duration.standardHours(n)`                                     | `Duration.ofHours(n)`                       |
| `Duration.standardDays(n)`                                      | `Duration.ofDays(n)`                        |
| `Duration.ZERO`                                                 | `Duration.ZERO`                             |
| `duration.millis`                                               | `duration.toMillis()`                       |
| `duration.standardSeconds` / `standardMinutes`                  | `duration.seconds` / `duration.toMinutes()` |
| `duration.standardHours` / `standardDays`                       | `duration.toHours()` / `duration.toDays()`  |

Prefer the native accessors above. Check negative durations near unit boundaries before replacing an accessor:
for example, Joda reads −1 ms as zero whole seconds, but Java's `seconds` returns −1. Use the deprecated `jodaStandard*`
extensions from `com.faire.common.time` only when the caller intentionally relies on Joda's truncation toward zero.
If you cannot establish which rounding the caller expects, stop and ask for review.

For `standard*` factories, confirm the amount fits in a `Long` after scaling to milliseconds. The Java factory can
accept values that made the Joda factory throw. Stop for review if you cannot establish the input range.

## Bridge only at a Joda API

- When the resolved callee still expects a Joda duration, import `com.faire.common.toJodaDuration` and pass
  `duration.toJodaDuration()`. Use `duration?.toJodaDuration()` for a nullable argument. Keep millisecond precision at
  this boundary.
- When a legacy API still returns a Joda duration, import `com.faire.common.toJavaDuration` and convert at the
  boundary. Remove the conversion if the API already returns `java.time.Duration`.
- For existing Joda `DateTime` arithmetic, import `com.faire.common.time.plus` or `com.faire.common.time.minus` and keep
  `dateTime.plus(duration)` or `dateTime.minus(duration)`. These overloads accept `java.time.Duration`.
- If you add a bridge import, make sure the owning `BUILD.bazel` has a direct dependency on
  `//core/core-datetime/src/main/kotlin:core_datetime`.

## Verify the fix

Build the owning Bazel target and run its Detekt target. Check owning test targets if you edited test code.
Do not add a baseline entry or `@Suppress` to clear the finding. Stop and ask for review if the fix needs changes in
another Kotlin file or would change a signature used outside the flagged file. Also stop for ambiguous receivers or
callees, non-millisecond constructors or custom formatting and parsing not covered above, or if you cannot verify that
a persisted or serialized duration keeps its existing representation.
