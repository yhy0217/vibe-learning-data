# Create or change a Faire setting

1. **Choose the right mechanism.** Establish what needs to vary: behavior,
   audience, platform, environment, and lifetime. Use a temporary toggle for
   rollout, an experiment for measured variants, or configuration for a lasting
   tunable value. Use a constant when runtime control is unnecessary, and a
   secret config mechanism for credentials.
2. **Locate definition, FSL config, and consumers.** Consult the owning repo's
   [platform skill](platform-skills.md) (`faire-settings-backend`,
   `faire-settings-frontend`, `faire-settings-android`, or
   `faire-settings-ios`) for local declaration files, DSL/generator syntax,
   commands, and platform-only rules. A mobile declaration can be a consumer of
   a server setting, not a second definition of its audience.
3. **Check mobile serialization/consumption from any repo.** Inspect
   `serializeToClients` (`RETAILER_ANDROID`, `RETAILER_ANDROID_STARTUP`,
   `RETAILER_IOS`, `BRAND_ANDROID`, `BRAND_IOS`) and client consumers. If iOS or
   Android clients read or receive the setting, also load
   [settings-mobile](settings-mobile.md) before changing key names, value types,
   enums/protos, defaults, or `serializeToClients`.
4. **Preserve current production behavior on deploy.** A new feature **must
   always start off** in production (`false` / control / no-op behavior) on
   deploy; a kill switch around an existing feature **must** start at the value
   that preserves current production behavior. Keep the setting name, value
   type, identifier, and existing client behavior compatible. Any setting value
   naming a new code constant (enum, proto value, or string variant) **must** be
   deployed in every service and client that reads the setting **before** that
   value is applied in FSL or live config. When an incompatible change is
   needed, stage a new setting and migrate consumers before removing the old
   one.
5. **Configure environments and exposure cleanly.** Configure intended
   environments explicitly, including the default path. Staging and prerelease
   **must** match production upon rollout completion (staging must not stay off
   while production turns on; see [rollout](rollout.md)). Keep bucket selection
   separate from recording experiment exposure; count control and treatment at
   the same real exposure point.
6. **Test for the launch path and both branches.**
   - Set the setting's test default (such as `defaultTestValue` on backend
     toggles/experiments) to the **expected final rollout value** by default so
     existing test suites continuously exercise the launch path instead of only
     the legacy path.
   - Add targeted, isolated tests covering both branches (on/off or
     control/treatment), missing/unseeded values, and any mixed-version or
     old-client path using the owning repo's checks. Keep branch-specific tests
     in separate test cases rather than tangling both branches inside shared
     test setup so losing-branch tests delete cleanly later.
7. **Review and report.** Run the [review checklist](review.md) on the diff.
   Report definition and FSL locations, audience and client exposure, initial
   values, test default, assignment point (if any), and validation.

## Design for clean cleanup

**Clean cleanup is worth more than a small initial insertion.** Prefer code and
test structure that makes future removal mechanical over minimizing the initial
diff:

- **Refactor first to create a clean seam.** When existing code is hard to flag
  cleanly, refactor it into a clear boundary (interface, strategy, or extracted
  helper) _before_ adding the setting — even in a preparatory PR part of the
  stack. The code is usually cleaner afterward and removing the flag later stays
  mechanical.
- **Isolate reads at clear branch boundaries.** Put the setting check at a
  single entry point, strategy/delegate boundary, or small wrapper rather than
  scattering repeated inline reads across helpers.
- **Avoid compounding flags with unrelated logic.** Do not bury a setting check
  inside complex compound boolean expressions or interleaved state mutations
  where removing the flag requires untangling unrelated business rules.
- **Keep old and new code paths separable.** Separate helpers, fixtures, and
  tests for the legacy vs new path so deleting the losing branch and inlining
  the winner is a straightforward deletion rather than a risky rewrite.

Do not apply a live setting change as part of a code change. For staged ramp and
monitoring planning, load [rollout](rollout.md).
