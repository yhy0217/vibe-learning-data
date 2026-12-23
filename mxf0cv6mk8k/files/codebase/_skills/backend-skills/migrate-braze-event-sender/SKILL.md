---
name: migrate-braze-event-sender
description: >
  Use to migrate a single BrazeEventSender (Braze Event) from the monolith backend-braze-api framework to the comms-planner-braze-client framework, or list remaining unmigrated braze events.
  Other requests that should trigger are "migrate a braze event sender", "move this braze event to comms-planner", "list unmigrated braze events", "what braze events still need migrating",
  "migrate the next braze event in backend-open-with-faire".

metadata:
  id: 7a3e1d4f-8c92-4b5a-a1d3-6f8e2c9b4d7a
  version: 2
  product_area: BRAZE
---

# Migrate BrazeEventSender to comms-planner-braze-client

Migrate a single Braze event sender from the monolith's `com.faire.backend.braze.eventsender`
framework to the `com.faire.comms_planner.braze.eventsender` framework.

## Two modes

### Mode 1: List remaining unmigrated events

When the user asks to see what remains, search the codebase to find all monolith
`BrazeEventConfiguration` bindings:

```text
Pattern: "com.faire.backend.braze.eventsender.BrazeEventConfiguration"
Glob: "**/*.kt"
Path: backend/
Output mode: files_with_matches
```

Then for each file found, count the `BrazeEventConfiguration.builder<` calls
(not generic `.builder<` calls, which include unrelated bindings) to show how
many events remain per module. Present results as a table grouped by module.

To find already-migrated events, search the codebase for the comms-planner configuration
(excluding its own definition and test files):

```text
Pattern: "CommsPlannerBrazeEventConfiguration"
Glob: "**/*.kt"
Path: backend/
```

### Mode 2: Migrate a single event

If the user identifies a specific event (by `BrazeEventName`, sender class name,
or parameters class name), proceed directly. Otherwise, ask the user which event
to migrate.

Only migrate **one event sender per change**. If the user asks to migrate all
events in a module, acknowledge the one-at-a-time constraint and offer to
migrate them one at a time, starting with the first event.

**Working with inline code:** When the user provides Kotlin code snippets
directly in their message, use that code as the source material. Do not search
the codebase for those files — produce the migrated version directly from the
provided code.

**Working without inline code:** When the user names a module or event but does
not provide code, always search the codebase to locate the relevant files.
Never assume the codebase is unavailable — attempt the search.

## Background

Both frameworks share `BrazeEventParameters`, `BrazeCompilationResult`, and
`BrazeEventProperties` from the comms-planner-braze-client package. The sender's
`compile()` method body does not change during migration. The migration is
primarily an import swap.

The key difference: the monolith sender calls `BrazeClient.sendUserEvent()`
in-process, while the comms-planner sender publishes a `SendBrazeEventRequest`
via `EventPublisher` over Kafka.

## Step-by-step migration

### Step 1: Locate all files for the target event

Find these files:

1. **Sender class** — the class extending `com.faire.backend.braze.eventsender.BrazeEventSender`
2. **Parameters class** — the `BrazeEventParameters` data class (often in the same file as the sender)
3. **Guice module** — the file containing the `BrazeEventConfiguration.builder<...>()` binding for this event
4. **Tests** — any test files that assert on this event via `FakeBrazeClient`

Search the codebase to find the sender:

```text
Pattern: "class <SenderClassName>"
Glob: "**/*.kt"
```

Search the codebase to find the module binding:

```text
Pattern: "BrazeEventName.<EVENT_NAME>"
Glob: "**/*Module.kt"
```

Search the codebase to find tests:

```text
Pattern: "BrazeEventName.<EVENT_NAME>"
Glob: "**/integrationTest/**/*.kt"
```

### Step 2: Update the sender file

Read the sender file. Change exactly one import:

**Before:**

```kotlin
import com.faire.backend.braze.eventsender.BrazeEventSender
```

**After:**

```kotlin
import com.faire.comms_planner.braze.eventsender.BrazeEventSender
```

No other changes are needed in the sender file. The `compile()` method, the
parameters class, and all other imports remain the same.

### Step 3: Update the Guice module

Read the module file. Determine how many monolith `BrazeEventConfiguration`
bindings remain in this module (including the one being migrated).

**If this is NOT the last monolith event in the module:**

Add the comms-planner import alias if not already present:

```kotlin
import com.faire.comms_planner.braze.eventsender.BrazeEventConfiguration as CommsPlannerBrazeEventConfiguration
```

Change the migrated event's binding from `BrazeEventConfiguration` to
`CommsPlannerBrazeEventConfiguration`:

```kotlin
install(
    CommsPlannerBrazeEventConfiguration
        .builder<YourEventParameters>()
        .eventName(BrazeEventName.YOUR_EVENT_NAME)
        .senderClass<YourBrazeEventSender>()
        .buildModule(),
)
```

**If this IS the last monolith event in the module:**

- Remove the monolith import: `import com.faire.backend.braze.eventsender.BrazeEventConfiguration`
- If the alias import exists, replace it with a plain import:

  ```kotlin
  import com.faire.comms_planner.braze.eventsender.BrazeEventConfiguration
  ```

- Rename all `CommsPlannerBrazeEventConfiguration` references back to `BrazeEventConfiguration`

### Step 4: Update build dependencies (if needed)

Find the `BUILD.bazel` target that
contains the sender or module file being changed and add the
comms-planner-braze-client dependency to its `deps`:

```python
"//comms-planner/comms-planner-braze/comms-planner-braze-client/src/main/kotlin:comms_planner_braze_client",
```

Keep deps sorted alphabetically. If integration test targets also need the
dependency, add it there as well.

### Step 5: Update tests (if they exist)

Search for tests that reference the event name or sender class. If tests exist:

**Verify `BackendBrazeModule` is an extra module.** The test class's
`FaireBackendTestRule` declaration must include `BackendBrazeModule` in its
`.extraModules(...)` call. Without it, the Guice bindings for the comms-planner
sender framework (e.g., `BrazeEventSenderModule`, `BrazeRecipientResolver`) will
be missing and the test will fail with injection errors.

Search the codebase for the `FaireBackendTestRule` setup in the test file. If
`BackendBrazeModule` is not already listed, add it:

```kotlin
// Single extra module
val rule: FaireTestRule = FaireBackendTestRule.Builder()
    .extraModules(BackendBrazeModule)
    .build()

// Multiple extra modules — add BackendBrazeModule alongside existing ones
val rule: FaireTestRule = FaireBackendTestRule.Builder()
    .extraModules(
        BackendBrazeModule,
        SomeOtherModule,
    )
    .build()
```

Also add the import if not present:

```kotlin
import com.faire.backend.braze.BackendBrazeModule
```

**Add imports** (if not already present):

```kotlin
import com.faire.comms_planner.braze.eventsender.SendBrazeEventRequest
import com.faire.core.event.TestEventBus
import com.faire.vendor.braze.BrazeEventProperties
import com.google.gson.Gson
```

**Add injection** (if not already present):

```kotlin
@Inject
private lateinit var testEventBus: TestEventBus

@Inject
private lateinit var gson: Gson
```

**Replace assertions.** Change from `FakeBrazeClient` to `TestEventBus`,
deserializing the JSON to assert on typed properties:

Before:

```kotlin
val event = brazeClient.getAndRemoveEvents(BrazeEventName.YOUR_EVENT).single()
val data = event.properties!!.yourData!!
assertThat(data.someField).isEqualTo(expectedValue)
```

After:

```kotlin
val events = testEventBus.listPublishedEvents<SendBrazeEventRequest>()
    .filter { it.eventName == BrazeEventName.YOUR_EVENT }
assertThat(events).hasSize(1)
val properties = gson.fromJson(events.single().propertiesJson, BrazeEventProperties::class.java)
assertThat(properties.yourData!!.someField).isEqualTo(expectedValue)
```

For empty-event assertions (event was skipped / not sent):

```kotlin
assertThat(
    testEventBus.listPublishedEvents<SendBrazeEventRequest>()
        .filter { it.eventName == BrazeEventName.YOUR_EVENT },
).isEmpty()
```

If the test class has other events that are still on the monolith framework and
use `FakeBrazeClient`, leave those assertions alone — only change assertions for
the event being migrated.

If no tests exist for this event, note it but do not create new tests. The
existing `BrazeEventSenderFrameworkTest` in comms-planner already covers the
framework behavior.

### Step 6: Lint and verify

1. Run detekt on changed files:

   ```bash
   ./tools/hooks/pre-commit-or-push-hook.sh commit
   ```

   Or if files are not staged, run project-level detekt with
   `bazel build //<project>/...` (see run-bazel; detekt lint targets run via bazel build).

2. Run unit tests for the affected project:

   ```bash
   bazel test //<project>/...   # see run-bazel
   ```

3. If integration tests were modified, run them:

   ```bash
   bazel test //<project>/src/integrationTest/... --test_filter="<TestClassName>"   # see run-bazel
   ```

## Troubleshooting

### Guice injection errors at test startup

**Symptom:** Test fails with `CreationException` or `No implementation for ... was bound`
mentioning `BrazeEventSenderModule`, `BrazeRecipientResolver`, or
`EventPublisher<SendBrazeEventRequest>`.

**Cause:** The test's `FaireBackendTestRule` is missing `BackendBrazeModule` in
`.extraModules(...)`. The comms-planner sender framework bindings are installed by
`BackendBrazeModule`, which is not part of the default test module set.

**Fix:** Add `BackendBrazeModule` to the test rule as shown in Step 5.

### Test fails with "expected 1 event but found 0"

**Symptom:** `assertThat(events).hasSize(1)` fails because `listPublishedEvents`
returns an empty list for `SendBrazeEventRequest`.

**Cause:** The sender import was updated but the module binding still uses the
monolith `BrazeEventConfiguration` instead of the comms-planner one, so the event
is dispatched through `FakeBrazeClient` (the old path) instead of `TestEventBus`.

**Fix:** Verify the module binding was updated per Step 3.

### Test fails with FakeBrazeClient assertion after migration

**Symptom:** An existing `brazeClient.getAndRemoveEvents(...)` assertion fails because
the event no longer appears in `FakeBrazeClient`.

**Cause:** The event now routes through `TestEventBus` but the test assertion was
not updated to use `listPublishedEvents<SendBrazeEventRequest>()`.

**Fix:** Update the assertion per Step 5. Only update assertions for the migrated
event; leave assertions for other still-on-monolith events unchanged.

### Compilation error: unresolved reference `CommsPlannerBrazeEventConfiguration`

**Symptom:** Build fails with an unresolved reference after changing the module binding.

**Cause:** The import alias was not added, or it was added to the wrong file.

**Fix:** Add the alias import to the module file containing the binding:

```kotlin
import com.faire.comms_planner.braze.eventsender.BrazeEventConfiguration as CommsPlannerBrazeEventConfiguration
```

### Bazel build failure: unresolved import

**Symptom:** `bazel build` fails with an unresolved import for
`com.faire.comms_planner.braze.eventsender.BrazeEventSender` or related classes.

**Cause:** The `BUILD.bazel` target for the changed file is missing the
`comms_planner_braze_client` dependency.

**Fix:** Add the dependency to the correct `BUILD.bazel` target per Step 4.

## Reference files

See [references/reference-files.md](references/reference-files.md).

## Validation checklist

See [references/validation-checklist.md](references/validation-checklist.md).
