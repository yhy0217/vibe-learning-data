# Proving setting overrides applied

Start a log stream _before_ launching, and read `[E2E]` lines after:

```bash
# before the run call — capture into this scenario's run_dir (not a shared /tmp
# path: two executor processes on one Mac would otherwise steal each other's proof).
# Include --level debug: SettingsCoordinator emits via Logger.debug / debugPrint,
# and a default stream without --level debug can miss the entire proof signal.
mkdir -p "$run_dir"
xcrun simctl spawn <device_id> log stream --level debug --style compact \
  --predicate 'eventMessage CONTAINS "[E2E]" OR composedMessage CONTAINS "[E2E]"' \
  > "$run_dir/e2e-overrides.log" 2>&1 &
LOG_PID=$!
# ... run launch_app.yaml ...
kill $LOG_PID
wait $LOG_PID 2>/dev/null || true
grep '\[E2E\]' "$run_dir/e2e-overrides.log"
```

Line meanings (shared table):
`.agents/agents/references/e2e-override-log-lines.md` in the iOS checkout.

| Line / outcome                                          | Meaning                                                                                                                                                                       |
| ------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `[E2E] Override applied: KEY=value`                     | applied; proceed                                                                                                                                                              |
| `[E2E] Unknown setting: KEY, sending to backend only`   | forwarded; proceed. The key is not a known `SettingName`; only the backend gets it (`X-IF-SETTING`), and the app ignores it. Only the screen can prove the backend applied it |
| `[E2E] Unsupported setting type …`                      | type mismatch; not overridable this way                                                                                                                                       |
| `[E2E] Setting below minimum OS version: KEY, skipping` | `hasRequiredVersion` failed; not stored                                                                                                                                       |
| `[E2E] Failed to parse setting overrides JSON: …`       | malformed; the whole map was dropped                                                                                                                                          |
| no `[E2E]` lines at all                                 | token missing, UITests not set, not a DEBUG build, **or the log stream never saw `Logger.debug` output** — treat as blocked and re-check stream flags before blaming the app  |

If requested overrides are non-empty and the stream is empty, do **not** proceed: first
re-run with `--level debug` and confirm the predicate matches, then block. A green
scenario that never saw proof lines is worse than a blocked one.
