# Validation Checklist

- [ ] Sender file imports `com.faire.comms_planner.braze.eventsender.BrazeEventSender` (not the monolith one)
- [ ] Module binding uses `CommsPlannerBrazeEventConfiguration` (or plain `BrazeEventConfiguration` from comms-planner if last event)
- [ ] The `BUILD.bazel` target holding the sender has the `comms_planner_braze_client` dependency if needed
- [ ] Test classes include `BackendBrazeModule` in `FaireBackendTestRule.Builder().extraModules(...)` (if tests exist)
- [ ] Tests assert via `TestEventBus.listPublishedEvents<SendBrazeEventRequest>()` (if tests exist)
- [ ] No remaining references to the monolith `BrazeEventSender` import in the migrated sender file
- [ ] Detekt passes on changed files
- [ ] Tests pass for the affected project
