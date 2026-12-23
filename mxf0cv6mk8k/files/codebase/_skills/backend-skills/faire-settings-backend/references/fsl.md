# FSL: Faire Settings Language

FSL defines runtime behavior of settings. Configuration files live in `src/settingsValues/kotlin/`.

**IMPORTANT**: New settings must ship the value that matches **current production
behavior**. For new features that do not exist yet, that means OFF everywhere.
For kill-switches on already-live behavior, that means ON everywhere. Rollout or
incident response happens in a separate PR after deploy. See `faire-settings` (`default-eng`) for
the full decision rule and [SKILL.md](../SKILL.md) for backend deploy-ordering gates.

## Hierarchy

```kotlin
setting(MySetting.MY_SETTING) {
    staging { ... }      // staging environment
    production { ... }   // production environment
}
```

## Value Allocation Options

### `singleValue` - One value for entire environment

```kotlin
staging { singleValue { false } }
```

### `directValue` - One value for a segment

```kotlin
default { directValue { false } }
```

### `abTest` - A/B experiment (50/50 shortcut)

```kotlin
abTest(controlValue = false, treatmentValue = true) {
    traffic = FIFTY_PERCENT  // % of users in experiment
}
```

### `experiment` - Custom buckets

```kotlin
experiment {
    traffic = ONE_HUNDRED_PERCENT
    control { value = false; ratio = FIFTY_PERCENT }
    treatment { value = true; ratio = FIFTY_PERCENT }
}
```

### `partialRollout` - Gradual rollout (feature toggles only)

```kotlin
partialRollout(controlValue = false, treatmentValue = true) {
    traffic = percent(10)  // 10% get true
}
```

## Segments

Segments evaluated in order - more specific first, default last.

```kotlin
segments {
    audience("US Retailers") {
        criteria {
            country = Country.USA
            userType = AudienceCriteria.UserType.RETAILER
        }
        directValue { true }
    }
    default { directValue { false } }
}
```

### Segment and Bucket Name Rules

Segment and bucket names are validated against `^[a-zA-Z0-9_ .\-:≤≥]+$`.

**Forbidden characters**: `<`, `>`, and `=` are **not allowed** (security hardening).
Use Unicode alternatives when expressing comparisons:

- `≤` (U+2264) instead of `<=` or `<`
- `≥` (U+2265) instead of `>=` or `>`

|     | Example                                                       |
| --- | ------------------------------------------------------------- |
| ✅  | `"revenue ≥ 1000"`, `"iOS ≤ 22.49"`, `"US Retailers"`, `"v1"` |
| ❌  | `"revenue >= 1000"`, `"iOS < 22.49"`, `"version=2"`           |

This applies to all name strings passed to `audience()`, `testSegment()`, `control()`, `bucket()`, and `treatment()`.

### `testSegment` - For staging overrides

```kotlin
staging {
    segments {
        testSegment("enabled") { directValue { true } }
        testSegment("disabled") { directValue { false } }
        default { directValue { false } }
    }
}
```

## Common Patterns

### Start at 0%, increase gradually

```kotlin
production {
    partialRollout(controlValue = false, treatmentValue = true) {
        traffic = ZERO_PERCENT  // then percent(10), FIFTY_PERCENT, etc.
    }
}
```

### Mobile version targeting

```kotlin
segments {
    iOS(app = ClientVersion.App.RETAILER, minimum = Version(major = 22, minor = 49, patch = 0)) {
        directValue { true }
    }
    default { directValue { false } }
}
```

### Web only (not mobile)

```kotlin
segments {
    audience("Web") {
        criteria { webClient {} }
        directValue { true }
    }
    default { directValue { false } }
}
```

### Logged-in + logged-out experiment

Use `RetailerTokenOrLoggedOutInSession` identifier, then:

```kotlin
segments {
    audience("Logged-in") {
        criteria { userType = RETAILER }
        abTest(controlValue = false, treatmentValue = true) { traffic = FIFTY_PERCENT }
    }
    audience("Logged-out") {
        criteria { userType = LOGGED_OUT }
        abTest(controlValue = false, treatmentValue = true) { traffic = FIFTY_PERCENT }
    }
    default { directValue { false } }
}
```

## Criteria Options

- **Geography**: `country`, `countryGroup`, `stateOrProvince`
- **User type**: `userType` (RETAILER, BRAND, LOGGED_OUT)
- **Client**: `webClient {}`, `iOS(...)`, `android(...)`
- **Time**: `timeRange`, `startAt`, `endAt`
- **Currency**: `currency`, `currencies`
- **Language**: `language`

## References

- [FSL Quick-start](https://www.notion.so/faire/FSL-syntax-quick-start-guide-7303f81957634f2e9cf0cd6c6da419b2)
- [Configuring Settings with FSL](https://www.notion.so/faire/9ea6da9d2f6247fcbb4b9704f71d8609)
