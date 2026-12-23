# Android driver

How each Execute operation runs on Android: an emulator on this runner, driven
through this agent's `maestro` MCP. The checkout is
`<workspace_root>/android`; the `.agents/...` and `E2ETests/...` paths below
are relative to it.

## Gate

- Supported apps: `retailer` and `brand`.
- **Open link** supports `retailer` only: `brand` claims no links from outside
  the app.
- Supported viewports: `mobile` only, the default when the scenario names
  none. The boot script creates one phone AVD (`pixel_6`). A scenario with
  any other `viewport`, such as `tablet`, is `blocked` with a reason that
  names `viewport`, and one with any `viewport_dimensions` is `blocked` with a
  reason that names `viewport_dimensions`.
- **Set network** supports `retailer` and `brand`, off and on only: it cannot
  fail some requests.
- The Build artifact is `<app>.apk`. No other input.

## Never

Never run `run_test.sh`, `./e2e`, or anything under `E2ETests/scripts/infra/`:
`preflight.sh` runs `pkill -f maestro` and kills your MCP session. If the session
drops anyway, follow
[../references/maestro-mcp-disconnect-android.md](../references/maestro-mcp-disconnect-android.md).

## Prepare

1. Follow the `maestro-e2e-emulator` skill in the Android checkout,
   `<workspace_root>/android/.agents/skills/maestro-e2e-emulator/SKILL.md`,
   but keep animations on. Boot with:

   ```bash
   DISABLE_ANIMATIONS=0 HEADLESS=1 GPU_MODE=lavapipe ./E2ETests/scripts/run-e2e-emulator.sh
   ```

   The device is ready when `adb devices` lists it as `device`. Anything else
   is a failed **Prepare**, with the script's exit code and error.

2. Set `DEVICE_ID`, the serial `adb devices` lists (for example
   `emulator-5554`), in the shell you will record from, next to `ATTEMPT_DIR`.
3. Confirm the animation scales, which a reused emulator can still have off,
   and note the emulator log path the boot script prints:

   ```bash
   for s in window_animation_scale transition_animation_scale animator_duration_scale; do
     adb -s "$DEVICE_ID" shell settings put global "$s" 1
   done
   adb -s "$DEVICE_ID" shell settings get global window_animation_scale   # expect 1
   ```

4. Install the APK the Gate downloaded: `adb install -r <local artifact>`.

## Record

The recorder runs on the host in the background while you drive the device:

```bash
{ [ -n "$ATTEMPT_DIR" ] && [ -n "$DEVICE_ID" ] || { echo "set ATTEMPT_DIR and DEVICE_ID first" >&2; false; }; } &&
  mkdir -p "$ATTEMPT_DIR/video" && rm -f "$ATTEMPT_DIR/<scenario_id>.mp4" &&
  python3 .agents/agents/scripts/record_screen_videos.py start "$ATTEMPT_DIR/video" --device "$DEVICE_ID"
```

`video/` holds the raw segments; it is never uploaded.

## Launch

Start every attempt online. Airplane mode is a device setting, so it survives a
relaunch: an earlier scenario on a reused emulator, or attempt 1 of this one,
can leave it on, and attempt 2 starts here without **Prepare**. Run the
**Set network** check, and when it prints `1`, its `disabled` flow, then check
again for `0`. A device that stays offline is a failed **Launch**.

Clear logcat first, so the proof reads only this launch, then launch through
your app's `E2ETests/<app>/subflows/launch_app.yaml`. It merges the suite's
global overrides with the scenario's own; both apps' globals include
`SKIP_MFA_DURING_LOGIN`.

```bash
adb -s "$DEVICE_ID" logcat -c
```

```text
mcp__maestro__run
  device_id: <device_id>
  files: ["E2ETests/<app>/subflows/launch_app.yaml"]
  env:
    MAESTRO_BUNDLE_ID: <app_id>
    MAESTRO_E2E_TEST_TOKEN: agentic-<scenario_id>
    MAESTRO_SETTING_OVERRIDES: '{"SOME_SETTING_270526": true}'
```

Without `MAESTRO_E2E_TEST_TOKEN` the app logs `Not an E2E test`.

## Prove overrides

```bash
adb -s "$DEVICE_ID" logcat -d | grep '\[E2E\]'
```

No `[E2E]` lines at all is `blocked`, even when the scenario requested no
overrides: the suite's global overrides always log, so an empty logcat means the
token or the overrides never reached the app.

`Unknown setting: KEY, sending to backend only` means the app forwarded the key
to the backend, as it does for `SKIP_MFA_DURING_LOGIN`: proceed, as SKILL.md
Step 4 says.

## Sign in

Retailer signs in with `sign_in.yaml`. It fails when the sign-in screen stays
up, and dismisses nothing once it closes.

```text
mcp__maestro__run
  device_id: <device_id>
  files: ["E2ETests/retailer/subflows/sign_in.yaml"]
  env:
    MAESTRO_BUNDLE_ID: <app_id>
    MAESTRO_RETAILER_1_EMAIL: <the step's email>
    MAESTRO_RETAILER_1_PASSWORD: <the step's password>
```

Brand signs in with `login.yaml`, which also waits for Home and dismisses its
modals:

```text
mcp__maestro__run
  device_id: <device_id>
  files: ["E2ETests/brand/subflows/login.yaml"]
  env:
    MAESTRO_BUNDLE_ID: <app_id>
    MAESTRO_BRAND_1_EMAIL: <the step's email>
    MAESTRO_BRAND_1_PASSWORD: <the step's password>
```

### Shared admin

Both apps. Each subflow waits for that app's admin impersonate screen, not Home; the
retailer one also picks password sign-in over Okta. Take both values from the environment:

```text
mcp__maestro__run
  device_id: <device_id>
  files: ["E2ETests/<retailer or brand>/subflows/admin_login.yaml"]
  env:
    MAESTRO_BUNDLE_ID: <app_id>
    MAESTRO_ADMIN_EMAIL: <$E2E_ADMIN_EMAIL>
    MAESTRO_ADMIN_PASSWORD: <$E2E_ADMIN_PASSWORD>
```

## Open link

Open the `https` link an email or push would open, on the prerelease host the
`prereleaseDebug` build claims, through Android's own link routing.

1. Approve the host for your app, then confirm it. On Android 12 and later, an
   `https` link whose host is not verified for the app opens in the browser, and
   an emulator may not have verified it. Approving it is what a user does in the
   app's "Open by default" settings:

   ```bash
   adb -s "$DEVICE_ID" shell pm set-app-links-user-selection --user cur \
     --package <app_id> true www.prerelease.faire.dev
   adb -s "$DEVICE_ID" shell pm get-app-links --user cur <app_id>
   ```

   The second command lists `www.prerelease.faire.dev` as selected or verified
   when it worked. Approve once per device, before the first link.

2. Send the app to the background and open the link in one inline flow, run as
   **Act** runs one. `openLink` sends the link with no package, so Android picks
   the app, as it does for a tap in an email:

   ```yaml
   appId: <app_id>
   ---
   - pressKey: Home
   - openLink: "https://www.prerelease.faire.dev<entry_route>"
   ```

Once the host is approved, a link that opens in the browser means the app's
manifest claims no such path: the landing check fails, with a screenshot of
the browser as its evidence.

If the approval command errors, or the host is not listed afterward, fall back
to sending the link to your package, which skips Android's routing but still
runs the app's link handling, and say in the landing check's `evidence` that
the fallback ran. `Error: Activity not started, unable to resolve Intent` then
means the app claims no such link, and the landing check fails:

```bash
adb -s "$DEVICE_ID" shell input keyevent KEYCODE_HOME
adb -s "$DEVICE_ID" shell am start -W -a android.intent.action.VIEW \
  -c android.intent.category.BROWSABLE \
  -d "https://www.prerelease.faire.dev<entry_route>" -p <app_id>
```

A command that fails before the link is sent, such as a device that went
offline, is `blocked`.

## Set network

Maestro's airplane mode, the way the repository's `E2ETests/retailer/tests/connectivity/`
tests take the device offline. It turns off the whole device's network, not only the
app's. Run one inline flow, as **Act** runs one: `enabled` for "Turn the network off.",
`disabled` for "Turn the network back on.":

```yaml
appId: <app_id>
---
- setAirplaneMode: enabled
```

Then confirm it took. `1` means offline and `0` online; any other value is a
**Set network** that did not take:

```bash
adb -s "$DEVICE_ID" shell settings get global airplane_mode_on
```

## Inspect

`mcp__maestro__inspect_screen`. Its `rid` is the id to prefer in selectors, `txt`
the text, and `b` the bounds. `a11y` is not a selector key; map it to `text:`.

## Act

One `mcp__maestro__run` call per intent: a flow written inline for that
intent, or a committed subflow under `E2ETests/<app>/subflows/`, such as
`dismiss_home_modals.yaml` for Home modals that appear late. Never a committed
test flow.

## Screenshot

```bash
adb -s "$DEVICE_ID" exec-out screencap -p > "$ATTEMPT_DIR/03_after_tap.png"
```

## Burst

```bash
start=$(date +%s%3N)
for i in 1 2 3 4 5 6 7 8 9 10 11 12; do
  now=$(date +%s%3N)
  adb -s "$DEVICE_ID" exec-out screencap -p > "$ATTEMPT_DIR/f_t$((now - start))ms.png"
done
```

## Stop recording

Stop the recorder and cut the idle stretches. A failed trim deletes its output,
so a partly encoded file is never uploaded:

```bash
{ [ -n "$ATTEMPT_DIR" ] || { echo "set ATTEMPT_DIR first" >&2; false; }; } &&
  { python3 .agents/agents/scripts/record_screen_videos.py stop "$ATTEMPT_DIR/video" > "$ATTEMPT_DIR/video/segments.txt" &&
    python3 .agents/agents/scripts/trim_join_videos.py $(cat "$ATTEMPT_DIR/video/segments.txt") -o "$ATTEMPT_DIR/<scenario_id>.mp4" ||
    { rm -f "$ATTEMPT_DIR/<scenario_id>.mp4"; false; }; }
```

Upload `<scenario_id>.mp4` only when these commands succeeded. Leave `video/`
out of the upload.

## Clean up

Nothing to release: the emulator belongs to this runner and goes away with it.
A stopped recorder is all Clean up needs, unless **Set network** turned the
network off: then run its `disabled` flow and confirm `0`, on every path, so a
later scenario on a reused emulator starts online.

## Device

`device` has `device_id` (the serial), `app_id`, and
`animations_disabled: false`, plus `variant`, `avd_name`, and `versionName`
when you know them.
