# Value shapes for a new XP's settings

Part of `taktile-xp-settings` Step 3.

Every pre-production environment gets the staging value, written out three times: `staging`,
`staging2` and `prerelease`. `staging2` would inherit `staging`, but `prerelease` inherits
**production** when it has no block of its own, so without it the XP would be off there. Writing
all three keeps later staging-only changes (`taktile-xp-go-live`'s staging mode) a one-line edit
per block.

```kotlin
setting(TaktileLimitIncreaseSetting.TAKTILE_<XP>_WORKFLOW) {
    staging { singleValue { "<slug>" } }
    staging2 { singleValue { "<slug>" } }
    prerelease { singleValue { "<slug>" } }
    production { singleValue { "<slug>" } }
}

setting(TaktileLimitIncreaseSetting.TAKTILE_<XP>_XP_<yymmdd>) {
    staging {
        abTest(controlValue = false, treatmentValue = true) {
            traffic = ONE_HUNDRED_PERCENT
            treatmentRatio = ONE_HUNDRED_PERCENT
            ending = SettingConfiguration.TerminationReason.EXPERIMENT_CONCLUDED_TREATMENT
        }
    }
    staging2 { /* same block as staging */ }
    prerelease { /* same block as staging */ }
    production {
        abTest(controlValue = false, treatmentValue = true) {
            traffic = ZERO_PERCENT
        }
    }
}

setting(TaktileLimitIncreaseSetting.TAKTILE_<XP>_SEND_CONTROL_TO_TAKTILE_<yymmdd>) {
    staging { singleValue { true } }
    staging2 { singleValue { true } }
    prerelease { singleValue { true } }
    production { singleValue { false } }
}

setting(TaktileLimitIncreaseSetting.USE_TAKTILE_<XP>_DECISION_<yymmdd>) {
    staging {
        segments {
            testSegment("override-enabled") { directValue { true } }
            testSegment("override-disabled") { directValue { false } }
            default { directValue { true } }
        }
    }
    staging2 { /* same block as staging */ }
    prerelease { /* same block as staging */ }
    production { singleValue { false } }
}
```

The `/* same block as staging */` lines stand for a full copy of the staging block; write it out,
never leave the comment in the file. The optional per-XP kill switch has the same shape as the USE
gate.

**Why the gate uses segments in staging.** Ops test single retailers in staging with Admin's Setting
Override page, which sets a retailer to a named bucket. A `singleValue` has no bucket, so an
override on it is silently ignored. The two `testSegment`s give Ops `override-enabled` and
`override-disabled` to pick from, while every other retailer still gets the `default`. The XP arm
already has `control` and `treatment` buckets from its `abTest`. Keep every per-retailer setting on
`RetailerToken` (never `NoIdentifier` or an `InSession` type, which jobs cannot see), and never set
`allowedOverrideEnvironments` on the definition.

The staging `ending` line is required, not decoration. FSL validation rejects a live experiment
with all traffic in one bucket unless `ending` says it concluded (`CustomExperiment.kt`). Add the
non-50/50 `treatmentRatio` line to the **production** block only.

Staging is 100% Treatment, so a Control case needs a per-retailer override (the test retailer set to
`control` in Admin). Tell the caller the override bucket names; `taktile-xp-go-live` explains them
to Ops.
