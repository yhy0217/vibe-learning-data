# Experiment Settings

Experiments record when an identifier is "assigned" a value, enabling A/B testing with measured business impact.

## Key Requirements

- **MUST** have `notifyAfter` date
- **CANNOT** use `NoIdentifier` (identifier needed for bucket hashing)
- **MUST** decide `exposeToPages` when the treatment changes web or mobile UI (see "Client Exposure"
  in `SKILL.md`)

## Identifier Selection

| Target Audience              | Identifier Type                     |
| ---------------------------- | ----------------------------------- |
| Retailers                    | `RetailerToken`                     |
| Brands                       | `BrandToken`                        |
| Logged-out users             | `SessionToken`                      |
| Retailers (session required) | `RetailerTokenInSession`            |
| Both logged-in + logged-out  | `RetailerTokenOrLoggedOutInSession` |
| Full-funnel (anon → signup)  | `SignUpSessionId`                   |

## Definition Example

```kotlin
val NEW_ALGORITHM_XP_260130: ExperimentSetting<Boolean, SessionData> by experiment(
    identifierType = SessionToken,
    docs = "A/B test new recommendation algorithm",
    defaultValue = false,           // control value
    defaultTestValue = true,        // treatment in tests
    notifyAfter = "2026-04-30",
    recordAccessInActionMetadata = true,  // for observability
)
```

## Configuration Patterns

### A/B Test (50/50 split)

```kotlin
setting(NEW_ALGORITHM_XP_260130) {
    staging {
        segments {
            testSegment("control") { directValue { false } }
            testSegment("treatment") { directValue { true } }
            default { directValue { false } }
        }
    }
    production {
        abTest(controlValue = false, treatmentValue = true) {
            traffic = ONE_HUNDRED_PERCENT  // 100% in experiment
            treatmentRatio = FIFTY_PERCENT // 50/50 split
        }
    }
}
```

### Gradual traffic rollout with `rolloutStrategy`

Use `rolloutStrategy` when you want a staged traffic rollout without opening
new commits/PR approvals for each traffic bump. After the PR is approved once, use the Settings Boss
GitHub check buttons (`Apply X% traffic`) to move between stages.

```kotlin
production {
    abTest(controlValue = false, treatmentValue = true) {
        traffic = ONE_HUNDRED_PERCENT
        rolloutStrategy(RolloutPattern.STANDARD) // 1% -> 10% -> 100%
    }
}
```

Constraints:

- Two patterns are supported: `RolloutPattern.STANDARD` (1% -> 10% -> 100%) and `RolloutPattern.GRANULAR`
  (1% -> 5% -> 10% -> 25% -> 50% -> 100%); custom stage lists are not supported.
- If `rolloutStrategy` is defined, `traffic` must be `ONE_HUNDRED_PERCENT`.
- Only one segment per setting may define `rolloutStrategy`.
- Only one setting per PR may define `rolloutStrategy`.
- For `production` and `prerelease` environments, add `rolloutStrategy` in a follow-up PR (not the initial setting CREATE PR).
- `rolloutStrategy` is also available on `partialRollout` blocks (same constraints apply).

### Start at 0% without `rolloutStrategy` (safe launch)

Use this path when you are not using the standard `rolloutStrategy` pattern; traffic increases are done manually via follow-up PR changes.

```kotlin
production {
    abTest(controlValue = false, treatmentValue = true) {
        traffic = ZERO_PERCENT
        treatmentRatio = percent(50)
    }
}
```

### Multi-variant Test

```kotlin
production {
    experiment {
        control("baseline") { value = "v1"; ratio = percent(33) }
        bucket("variant_a") { value = "v2"; ratio = percent(33) }
        treatment("variant_b") { value = "v3"; ratio = percent(34) }
        traffic = ONE_HUNDRED_PERCENT
    }
}
```

### Name Rules for Buckets and Segments

Bucket names (`control()`, `bucket()`, `treatment()`) and segment names (`audience()`, `testSegment()`) are validated against `^[a-zA-Z0-9_ .\-:≤≥]+$`. The characters `<`, `>`, and `=` are **forbidden**. Use `≤` and `≥` if comparison semantics are needed. See [fsl.md](./fsl.md) for details and examples.

### Audience Targeting

```kotlin
production {
    segments {
        audience("US Retailers") {
            criteria {
                country = Country.USA
                userType = AudienceCriteria.UserType.RETAILER
            }
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = FIFTY_PERCENT
            }
        }
        default { directValue { false } }
    }
}
```

## Lifecycle

```text
CREATE → ROLLOUT (increase traffic) → CONCLUDE (100% winner) → CLEANUP (remove code)
```

### Concluding an Experiment

When experiment concludes with treatment winning:

```kotlin
production {
    singleValue { true }  // Hardcode to winning value
}
```

## Common Identifier Types

| Type                     | Use Case                                  |
| ------------------------ | ----------------------------------------- |
| `SessionToken`           | UI/UX experiments (per-session bucketing) |
| `RetailerToken`          | Retailer feature experiments              |
| `BrandToken`             | Brand feature experiments                 |
| `RetailerTokenInSession` | Checkout/cart experiments                 |

## References

- [Experiments Documentation](https://www.notion.so/faire/7c2eda19-ee25-4c55-b477-3a601fb6e3dd)
- [Experiment Best Practices](https://www.notion.so/faire/64230eae-f0a2-4c47-8c21-4bc4a2374b2a)
