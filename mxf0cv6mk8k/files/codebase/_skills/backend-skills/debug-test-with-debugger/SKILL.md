---
name: debug-test-with-debugger
description: >
  Drive the IntelliJ debugger over a Bazel test to diagnose a failure from live runtime state,
  then fix it. Use when a test fails for reasons static reading cannot settle, when the user says
  "debug this test", "step through it", "set a breakpoint", "what is this value at runtime",
  "run it under the debugger", or when a hypothesis needs a real value rather than a guess.
  Requires IntelliJ running with the project open. For diagnosing from test logs alone without a
  live process, use debug-test-failure instead.
disable-model-invocation: true
metadata:
  product_area: BACKEND_TEST_INFRA
  id: 4d429c40-6e82-4c7e-888f-48e6c154bd1b
  version: 4
---

# Debug a Bazel test with the IntelliJ debugger

Diagnose a test failure by suspending the real process and reading real values, instead of
inferring behavior from source. The loop is: write a run configuration, set breakpoints, launch,
inspect, refine, fix, re-run.

## Prerequisites

- IntelliJ is running with the repo open, and the project is Bazel-imported (the JetBrains Bazel
  plugin). Confirm with `mcp__intellij__get_run_configurations`; a Bazel config shows
  `description: "Run a target with Bazel"`.
- If the IDE is not reachable, stop and say so. Do not silently fall back to `bazel test` — the
  point of this skill is runtime state.

If the `mcp__intellij__*` tools are missing entirely, the IDE's MCP server is not wired up rather
than the IDE being down. Point the user at
[JetBrains' MCP server docs](https://www.jetbrains.com/help/idea/mcp-server.html) to enable it
(Settings | Tools | MCP Server), which also shows the port it is listening on. On Claude Code,
registering it is one command:

```bash
claude mcp add --transport http intellij http://127.0.0.1:$PORT/stream
```

Substitute the port IntelliJ reports. The tools appear after the MCP connection is re-established.

## Step 1: Write a run configuration

`xdebug_start_debugger_session` with `filePath` + `line` **does not work** for Bazel targets. It
fails with "No run configuration could be created". The gutter arrow in the IDE comes from the
Bazel plugin, whose producers that API cannot reach. Do not waste calls retrying it.

Instead write the config yourself. Derive three values from the test file path:

| Field          | How to derive                                                                                        |
| -------------- | ---------------------------------------------------------------------------------------------------- |
| `<bsp-target>` | `@//<dir of the test file>:<target name>` — read the target name from that directory's `BUILD.bazel` |
| `testFilter`   | `<fully.qualified.ClassName>#<method name>` for one test, or just `<ClassName>` for the whole class  |
| `name`         | Anything short; you will address the config by this name                                             |

Backticked Kotlin method names work verbatim, spaces and all.

```xml
<component name="ProjectRunConfigurationManager">
  <configuration name="MyTest one method" type="BazelRunConfigurationType">
    <bsp-state handler-provider-id="JvmTestHandlerProvider" check-visibility="true">
      <bsp-target>@//core/core-persistence/src/test/kotlin/com/faire/persistence:persistence_test</bsp-target>
      <handler-state testFilter="com.faire.persistence.SerializableValueTest#copy with a second typed field throws" />
    </bsp-state>
    <method v="2">
      <option name="KotlinCoroutineLibraryFinderBeforeRunTaskProvider" enabled="false" />
      <option name="BuildScriptBeforeRunTaskProvider" enabled="false" />
    </method>
  </configuration>
</component>
```

Write it to `.idea/runConfigurations/agent-debug-<Name>.xml`. Always use the `agent-debug-` filename prefix: it marks the file as yours to delete and makes leftovers greppable.

Two gotchas that will silently give you wrong results:

- **IntelliJ does not re-read a config file you overwrite in place.** It keeps serving the version
  it already loaded, so you will run a stale filter and misread the outcome. To change any field,
  write a **new filename** and delete the old file.
- **The config list lags one call behind the write.** Call `get_run_configurations` once after
  writing; the new name appears and is then runnable. Running before that listing fails with
  "Run configuration with name ... not found".

Everything new under `.idea/` is already gitignored, so these files will not dirty
`git status` — the configs committed to that directory are tracked only because they predate the
ignore rule. Delete yours in Step 5 anyway; a stale config silently runs the wrong filter later.

## Step 2: Set breakpoints

Use `xdebug_set_breakpoint` with a project-relative path and a 1-based line. The result echoes
`lineText` — check it matches the line you intended before launching.

Prefer the narrowest probe:

- **Suspending breakpoint** (default) when you need to explore the frame interactively.
- **Logpoint** — `logExpression` plus `suspendPolicy: NONE` — when you only need a value or a
  reachability count across many hits. Read them with
  `xdebug_control_session(action=DRAIN_EVENTS).tracepointOutputsTail`. Keep the expression
  side-effect free.
- **`condition`** to isolate one case in a loop or one test among many sharing a code path.

Put the breakpoint in the production code under test, not the assertion line, when the question is
"what did the code compute". Put it in the test when the question is "what did the fixture set up".

## Step 3: Launch and inspect

```text
xdebug_start_debugger_session(configurationName: "<name>")
xdebug_control_session(action: "WAIT_FOR_PAUSE", timeout: 120000)
```

Integration tests on `FairePersistenceTestRule` start in-process MySQL and are slow to first
suspend; allow a generous timeout.

Once paused:

- `xdebug_get_frame_values(depth: 1)` for the frame snapshot. `depth: 0` is often too shallow to
  be useful and `depth: 2+` floods context — start at 1.
- `xdebug_get_stack` when you need the caller chain.
- `xdebug_evaluate_expression` to test the hypothesis directly. Evaluating the exact boolean the
  code branches on (`version > parentVersionAtPublishTime`) settles a question faster than reading
  the operands and reasoning about them.
- `xdebug_get_value_by_path` to drill into a nested field without re-dumping the frame.

Do not reuse a `frameIndex` after any step or resume.

## Step 4: Iterate

`RESUME` then `WAIT_FOR_PAUSE` to reach the next hit — the same breakpoint catches other tests that
share the code path, which is often how you find the contrasting case.

**`RESUME` times out when no enabled breakpoint remains.** That is the call waiting for a pause
that will never come, not a failure. Confirm with `xdebug_get_debugger_status`; `state: "running"`
means the test is finishing normally.

Add, move, or narrow breakpoints as the hypothesis sharpens, and re-run. Each Bazel run is cached,
so repeat runs of an unchanged target are fast.

## Step 5: Fix and clean up

Apply the fix, then re-run the same configuration to confirm — `execute_run_configuration` without
a debugger is enough for a pass/fail check, and its output includes the Bazel command and per-test
TeamCity events, so you can verify the filter actually scoped to what you meant.

Before finishing, always:

1. `xdebug_control_session(action: "STOP")` on any session still alive.
2. `xdebug_remove_breakpoint(owner: "agent")` — this removes only your breakpoints and leaves the
   user's untouched. Never remove `owner: "user"` breakpoints without asking.
3. Delete the scratch configs you wrote:
   `rm -f .idea/runConfigurations/agent-debug-*.xml`

Report the runtime evidence that settled the diagnosis — the values observed and where — not just
the fix.
