# Maestro MCP disconnects mid-scenario

Use this when `mcp__maestro__run` or `mcp__maestro__inspect_screen` stop responding, or fail
in a way that reads like the server is gone rather than a result from the app. It is a tooling
fault, never a `failed` scenario.

Any bare `maestro` command run against the device while MCP drives it, such as
`pkill -f maestro`, disconnects the server, and it does not recover. Switch to the CLI and
`adb` for the rest of the scenario, and do not go back to MCP.

**Actions.** Write the YAML you would have passed inline to a file and run it. Subflows take
the same variables as `-e` flags, with the literal `'{}'` for empty overrides:

```bash
maestro test "$TMPDIR/step.yaml"
maestro test E2ETests/<app>/subflows/launch_app.yaml \
  -e MAESTRO_BUNDLE_ID=<app_id> \
  -e MAESTRO_E2E_TEST_TOKEN=agentic-<scenario_id> \
  -e MAESTRO_SETTING_OVERRIDES='{"SOME_SETTING_270526": true}'
```

**Inspection.** Dump the hierarchy, right after the action for short-lived UI, and read its
`resource-id`, `text`, and `bounds` wherever the skill says `rid`, `txt`, and bounds. The
selector rules are unchanged.

```bash
adb -s "$DEVICE_ID" shell uiautomator dump /sdcard/window_dump.xml
adb -s "$DEVICE_ID" pull /sdcard/window_dump.xml "$TMPDIR/window_dump.xml"
```

**Screenshots** are unaffected: `screencap` never went through MCP.

Note the fallback in `observations`: the step it started at and what you switched to. Judge
checks as before; a check is `inconclusive` only if the fallback itself produced no evidence.
If `maestro test` and `adb` can't reach the device either, the emulator is gone: return
`blocked` with what you observed.
