# Clean up a Faire setting

1. **Establish the intended permanent behavior.** Check effective production
   values by audience, traffic, and live overrides — a declaration default, an
   expired `notifyAfter`, or a concluded experiment flag (`CONCLUDE` ≠ cleanup)
   is not proof of the branch to keep. Use [exposure](exposure.md) to verify
   effective values and check both per-identifier bucket overrides and per-env
   manual overrides (`isManualOverride`). If meaningful cohorts still differ or
   overrides remain active, get a rollout/override decision before collapsing
   branches.
2. **Audit all definitions and consumers across surfaces.** Search definitions,
   generated accessors, reads, assignments, tests, E2E overrides, and live
   overrides (using Settings MCP tools such as `query_setting_metadata`,
   `fetch_setting_configuration`, and `find_setting_usages` when available).
   Consult each affected repo's [platform skill](platform-skills.md)
   (`faire-settings-backend`, `faire-settings-frontend`,
   `faire-settings-android`, or `faire-settings-ios`) for local search paths,
   removal order, commands, and platform exceptions. A search in one repo cannot
   prove there are no other clients.
3. **Check mobile compatibility before touching server contracts.** If mobile
   clients read or could read the setting (including backend-only cleanup PRs
   that drop `serializeToClients` or delete a mobile-exposed setting), load
   [settings-mobile](settings-mobile.md) and confirm shipped-version safety
   (e.g., Settings MCP `check_mobile_release_readiness` when available) and
   evidence requirements first.
4. **Remove in safe, rollback-safe cross-client order.** Inline the chosen
   surviving behavior, remove obsolete consumer branches and assignment calls,
   and keep test coverage of the remaining behavior. Remove client reads before
   deleting a server contract or `serializeToClients` entry they depend on.
   **Removing serialization (`serializeToClients`) _must_ be done in a
   rollback-safe manner:**
   - Do not drop `serializeToClients` in the same PR or deploy as code changes
     that may need to be rolled back independently, or while any active or
     rollback-reachable client build still depends on the serialized value.
   - Verify that if a client or server deploy rolls back (or an older supported
     mobile build remains in the field), the client's fallback default already
     matches the permanent production value; otherwise keep `serializeToClients`
     live and remove it in a separate follow-up PR once no rollback-reachable or
     supported client relies on it.
   - Remove obsolete FSL and declarations in the owning framework's order after
     serialization and consumer removals are safe.
5. **Validate and report.** Run targeted settings checks and consumer tests,
   plus the [review checklist](review.md) for removal order, surviving-branch
   correctness, and cross-client compatibility. Report the retained behavior,
   consumers and overrides checked, release/PR ordering, and any unchecked or
   unresolved compatibility dependencies.
