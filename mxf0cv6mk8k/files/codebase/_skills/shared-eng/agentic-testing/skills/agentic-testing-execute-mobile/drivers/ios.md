# iOS driver

How each Execute operation runs on iOS: a simulator on a Namespace Mac that you
lease from Linux and drive with the Maestro CLI. The checkout is
`<workspace_root>/ios`; `hydrate` and the `.agents/...` and `e2e/...` paths
below are relative to it.

This driver names two skills in the iOS checkout. Read them there:

- `namespace-macos-devbox`: `<workspace_root>/ios/.agents/skills/namespace-macos-devbox/SKILL.md`
- `ui-reproduction-drive-ios`: `<workspace_root>/ios/.agents/skills/ui-reproduction-drive-ios/SKILL.md`

`ui-reproduction-drive-ios` may say Brand is out of its scope. This driver
uses it only for the Devbox and Maestro setup, and supports Brand itself.

## Gate

- Supported apps: `retailer` and `brand`.
- **Open link** supports `retailer` only: the Brand app's default root drops
  custom-scheme links.
- Supported viewports: `mobile`, an iPhone and the default when the scenario
  names none, and `tablet`, an iPad. A scenario with any other `viewport`,
  such as `desktop`, is `blocked` with a reason that names `viewport`. A
  scenario with any `viewport_dimensions` is `blocked` with a reason that
  names `viewport_dimensions`: the simulator runs fixed device types, not
  arbitrary sizes.
- **Set network** supports `retailer` and `brand`, through the app's E2E
  network hook. Both apps handle its link before their ordinary link routing,
  so Brand's limit on **Open link** does not apply to it.
- The Build artifact is `<app>.app.zip`. No other input.
- The backend is prerelease: the Build is the app's Prerelease variant, and
  staging and sandbox runs are not supported yet. Under UI tests the app has no
  default backend and crashes at launch without one, so **Launch** always
  passes the prerelease URL.

## Apps

The scenario's app picks one row. Every `<bundle id>`, `<url scheme>`,
`<email var>`, `<password var>`, and `e2e/<app>/` below comes from it:

| Value          | `retailer`                      | `brand`                      |
| -------------- | ------------------------------- | ---------------------------- |
| Variant        | `Retailer_Prerelease`           | `Brand_Prerelease`           |
| Bundle id      | `com.indigofair.prerelease`     | `com.faire.brand.prerelease` |
| URL scheme     | `com.faire.retailer.prerelease` | `com.faire.brand.prerelease` |
| Email var      | `MAESTRO_RETAILER_1_EMAIL`      | `MAESTRO_BRAND_1_EMAIL`      |
| Password var   | `MAESTRO_RETAILER_1_PASSWORD`   | `MAESTRO_BRAND_1_PASSWORD`   |
| Subflow folder | `e2e/retailer/tests/subflows/`  | `e2e/brand/tests/subflows/`  |

Both apps read the URL scheme from the same `FW_RETAILER_URL_SCHEME` launch
argument, which `launch_app.yaml` sets from `MAESTRO_URL_SCHEME`. A launch that
names another app's bundle id or subflow folder drives the wrong app.

## Never

- Never call `mcp__maestro__run`, `./e2e/scripts/run_test.sh`, or anything that
  `pkill`s Maestro.
- Never run `aws` or `handoff.py` on the Mac: its egress proxy breaks SigV4. Move
  files with `devbox upload` / `devbox download`, and run `handoff.py` on Linux.
  It installs the AWS CLI when `aws` is missing; do not install it yourself.
- Never move the agent onto `runner: macos`.

## Running on the Mac

The agent loop stays on Linux. Run the raw `devbox` commands in the `env`
subshell that `namespace-macos-devbox` shows, and call the `macos-devbox.sh`
wrappers outside it.

For each piece of Mac work, write a tiny script on Linux, `devbox upload` it,
and run `macos-devbox.sh exec <name> -- bash /tmp/<script>.sh`. Every Mac script
that runs `maestro` or `simctl` starts with:

```bash
cd /Users/runner/workspaces/ios
. /tmp/ui-repro.java.env
UDID=$(cat /tmp/agentic-testing.udid)
```

`$UDID` is read **on the Mac**: never expand it in a Linux fence. Bake
Linux-only values, such as the overrides, into the uploaded
script as literals; the Mac does not have those shell variables. For the
recorder's pid, the recording, and captures, use this skill's
`/tmp/agentic-testing*` paths, never `ui-reproduction-drive-ios`'s
`/tmp/ui-repro.*` ones. The one exception is `/tmp/ui-repro.java.env`, which
`install-maestro.sh` writes and every `maestro` script sources.

## Prepare

1. Follow `namespace-macos-devbox` the way `ui-reproduction-drive-ios` does:
   `ensure`, `create`, `hydrate` this Linux HEAD, then install the Maestro CLI
   on the Mac with that skill's `/tmp/install-maestro.sh` (Java 17 via Homebrew,
   `/tmp/ui-repro.java.env`, the `/usr/local/bin/maestro` symlink). Remember the
   box name: **Clean up** needs it.
2. Pick the simulator from the scenario's `viewport` on Linux, from the
   checkout's `.env.simulator`: `DEFAULT_SIM_IPAD_DEVICE` for `tablet`, and
   `DEFAULT_SIM_DEVICE` for `mobile` or no viewport. The runtime is
   `DEFAULT_SIM_RUNTIME` for both. An older `source_sha` may not set
   `DEFAULT_SIM_IPAD_DEVICE`; leave the device empty then, and the script
   below falls back.

   ```bash
   ( . "<workspace_root>/ios/.env.simulator"
     echo "mobile=$DEFAULT_SIM_DEVICE"
     echo "tablet=${DEFAULT_SIM_IPAD_DEVICE:-}"
     echo "runtime=$DEFAULT_SIM_RUNTIME" )
   ```

   Bake the family, device, and runtime into the uploaded script as literals,
   never as Linux variables for the Mac to expand. Boot with `simctl` only,
   never `open -a Simulator`. When the device is empty, or the Mac has no
   such device type, the script takes the first device type of that family
   the runtime supports and logs it. iPad names contain parentheses, so the
   script matches names literally and passes the name to `simctl create`:

   ```bash
   cd /Users/runner/workspaces/ios
   source .agents/skills/namespace-macos-devbox/scripts/macos-bazel-env.sh
   mkdir -p /tmp/agentic-testing
   FAMILY='<iPhone for mobile or no viewport, iPad for tablet>'
   DEVICE='<device from Linux, or empty>'
   RUNTIME='<runtime from Linux>'
   if [ -z "$DEVICE" ] || ! xcrun simctl list devicetypes | grep -qF "$DEVICE (com.apple."; then
     WANTED="$DEVICE"
     DEVICE="$(xcrun simctl list runtimes -j | python3 -c '
   import json, sys
   runtime, family = sys.argv[1:]
   for r in json.load(sys.stdin)["runtimes"]:
       if r.get("platform") == "iOS" and r.get("version", "").startswith(runtime):
           names = [t["name"] for t in r.get("supportedDeviceTypes", []) if t["name"].startswith(family)]
           if names:
               print(names[0])
               break
   ' "$RUNTIME" "$FAMILY")"
     echo "agentic-testing: '${WANTED:-unset}' is not an available $FAMILY type; using '${DEVICE:-none}'" >&2
     [ -n "$DEVICE" ] || exit 1
   fi
   SIM_NAME="DEV_${DEVICE}_${RUNTIME}"
   xcrun simctl list devices available | grep -qF "$SIM_NAME (" ||
     xcrun simctl create "$SIM_NAME" "$DEVICE" "com.apple.CoreSimulator.SimRuntime.iOS-${RUNTIME//./-}" > /dev/null || exit 1
   UDID="$(xcrun simctl list devices available | grep -F "$SIM_NAME (" |
     grep -oE '[0-9A-F]{8}-([0-9A-F]{4}-){3}[0-9A-F]{12}' | head -1)"
   [ -n "$UDID" ] || exit 1
   xcrun simctl boot "$UDID" 2>/dev/null || true
   xcrun simctl bootstatus "$UDID" -b || exit 1
   echo "$UDID" > /tmp/agentic-testing.udid
   xcrun simctl keychain "$UDID" add-root-cert /var/run/nsc/egress-proxy-ca.crt
   echo "model=$DEVICE udid=$UDID"
   ```

   The `model=` line names the device type that booted: return it as
   `device.model`.

3. `devbox upload` the zip the Gate downloaded, unzip it on the Mac, uninstall
   `<bundle id>` if present, then `xcrun simctl install "$UDID"` the `.app`.
   The same simulator build installs on an iPhone and an iPad; never rebuild
   it for a viewport.

A failed create, hydrate, Maestro install, boot, or install is a failed
**Prepare**.

## Record

`recordVideo` runs in the foreground until SIGINT, so start it detached
(`macos-devbox.sh exec -d`) as `ui-reproduction-drive-ios` does. Upload this
script and run it detached; do not put `&` in an `exec` argv:

```bash
echo $$ > /tmp/agentic-testing.record.pid
UDID=$(cat /tmp/agentic-testing.udid)
rm -f /tmp/agentic-testing/<scenario_id>.mp4
exec xcrun simctl io "$UDID" recordVideo --codec=h264 /tmp/agentic-testing/<scenario_id>.mp4
```

The `rm` matters for attempt 2: `recordVideo` does not overwrite an existing
file, so without it attempt 1's recording would be uploaded again.

## Launch and Prove overrides

The proof needs the `[E2E]` log stream running **before** the launch, so both
run in one Mac script. `launch_app.yaml` sets `UITests: true`, which sends
`SKIP_MFA_DURING_LOGIN`. Read
[../references/override-proof-ios.md](../references/override-proof-ios.md) for
why the stream needs `--level debug` and what an empty stream means.

```bash
cd /Users/runner/workspaces/ios
. /tmp/ui-repro.java.env
UDID=$(cat /tmp/agentic-testing.udid)
xcrun simctl spawn "$UDID" log stream --level debug --style compact \
  --predicate 'eventMessage CONTAINS "[E2E]" OR composedMessage CONTAINS "[E2E]"' \
  > /tmp/agentic-testing/e2e-overrides.log 2>&1 &
LOG_PID=$!
maestro --device "$UDID" test \
  --env MAESTRO_BUNDLE_ID=<bundle id> \
  --env MAESTRO_E2E_TEST_TOKEN=agentic-<scenario_id> \
  --env MAESTRO_FW_BASE_URL=https://www.prerelease.faire.dev \
  --env MAESTRO_URL_SCHEME=<url scheme> \
  --env SETTING_OVERRIDES='<setting_overrides JSON, or {}>' \
  e2e/<app>/tests/subflows/launch_app.yaml
launch_status=$?
sleep 2
kill "$LOG_PID"
wait "$LOG_PID" 2>/dev/null || true
grep '\[E2E\]' /tmp/agentic-testing/e2e-overrides.log
exit "$launch_status"
```

`MAESTRO_E2E_TEST_TOKEN`, `MAESTRO_URL_SCHEME`, and `MAESTRO_FW_BASE_URL` are mandatory.

On `retailer`, with no requested overrides, the app logs no `[E2E]` lines at
all: it sends `SKIP_MFA_DURING_LOGIN` without a log line. That is not a
failure; carry on. When overrides were requested and the stream printed no
`[E2E]` lines, first re-check the stream flags as `override-proof-ios.md` says,
then treat it as `blocked`.

On `brand`, `launch_app.yaml` adds `LOGIN_RESPONSE_HARDENING_260814: true` to
every launch, and the scenario's own value wins for that key. So the stream
always has an `[E2E]` line for it, even with no requested overrides: ignore
that line unless the scenario requested the key. No `[E2E]` lines at all is
`blocked` after the same stream re-check, whether or not overrides were
requested.

`Unknown setting: KEY, sending to backend only` means the app forwarded the key
to the backend: proceed, as SKILL.md Step 4 says.

## Sign in

```bash
cd /Users/runner/workspaces/ios
. /tmp/ui-repro.java.env
UDID=$(cat /tmp/agentic-testing.udid)
maestro --device "$UDID" test \
  --env MAESTRO_BUNDLE_ID=<bundle id> \
  --env <email var>=<the step's email> \
  --env <password var>=<the step's password> \
  e2e/<app>/tests/subflows/login.yaml
```

The Brand `login.yaml` waits for `TabBar.home` after sign-in. A Brand step
needs a brand account: retailer credentials do not sign in to the Brand app.

### Shared admin

Both apps. Each subflow waits for that app's admin impersonation sheet, not
`TabBar.home`. The retailer one also picks password sign-in over Okta, and
signs out of an admin session left from an earlier launch: `launch_app.yaml`'s
`clearState` does not end it. A checkout without
`e2e/<app>/tests/subflows/admin_login.yaml` is `blocked`.

Never bake the two values into an uploaded script. Upload this one as
`/tmp/agentic-testing-admin.sh`; it reads them from stdin:

```bash
cd /Users/runner/workspaces/ios
. /tmp/ui-repro.java.env
UDID=$(cat /tmp/agentic-testing.udid)
IFS= read -r ADMIN_EMAIL
IFS= read -r ADMIN_PASSWORD
maestro --device "$UDID" test \
  --env MAESTRO_BUNDLE_ID=<bundle id> \
  --env MAESTRO_ADMIN_EMAIL="$ADMIN_EMAIL" \
  --env MAESTRO_ADMIN_PASSWORD="$ADMIN_PASSWORD" \
  e2e/<app>/tests/subflows/admin_login.yaml
```

Then pipe them from the Linux environment over `devbox ssh`, which carries
stdin where `devbox exec` does not:

```bash
(
  eval "$(.agents/skills/namespace-macos-devbox/scripts/macos-devbox.sh env)"
  printf '%s\n%s\n' "$E2E_ADMIN_EMAIL" "$E2E_ADMIN_PASSWORD" |
    devbox ssh <name> -- bash /tmp/agentic-testing-admin.sh
)
```

## Open link

Open the link through the app's URL scheme. The Retailer app turns
`<url scheme>://<path>` into the same `https` link on its own host, so the same
link handling runs as for an email or push, without depending on the simulator
taking universal links. Join the scheme and `entry_route` with a single `:/`, so
`/year-in-review/2026` becomes `com.faire.retailer.prerelease://year-in-review/2026`.
Write this flow, upload it, and run it in one Mac script, as **Act** does. It
sends the app to the background first, so the link brings it back the way a tap
in an email does:

```yaml
appId: <bundle id>
---
- pressKey: Home
- openLink: "<url scheme>:/<entry_route>"
```

```bash
maestro --device "$UDID" test /tmp/agentic-testing/open_link.yaml
```

A green run says only that the link was sent: where it landed is the next
inspect. A run that fails before sending the link, such as a simulator that
is gone, is `blocked`.

## Set network

The app's E2E network hook, through the same links as the repository's
`e2e/retailer/tests/subflows/network_*.yaml`. Brand has no such subflows yet, but
both apps handle the link the same way, and this flow is written inline as **Act**
writes one. It fails the app's own requests as
a real outage would; video playback and web views do not go through it and stay
online. It exists only in a build compiled with `DEBUG` and launched under UI
tests, which **Launch** does. Write this flow, upload it, and run it in one Mac
script, as **Act** does. The `runFlow` accepts the system's "Open in" prompt:

```yaml
appId: <bundle id>
---
- openLink: "<url scheme>://e2e/network?<query>"
- runFlow:
    when:
      visible:
        text: "(?i).*Open in.*"
    commands:
      - tapOn: "Open"
- waitForAnimationToEnd
```

| Step                                                                                 | `<query>`                                                                          |
| ------------------------------------------------------------------------------------ | ---------------------------------------------------------------------------------- |
| "Turn the network off."                                                              | `mode=inject&code=notConnectedToInternet&scope=all`                                |
| "Turn the network back on."                                                          | `mode=online`                                                                      |
| "Make the next `<n>` requests whose path contains `<text>` fail as connection lost." | `mode=inject&code=networkConnectionLost&scope=next&path_contains=<text>&count=<n>` |
| "… fail as timed out."                                                               | the same, with `code=timedOut`                                                     |

URL-encode `<text>`. The hook has no state to read back, so the next inspect is
the check: the app is still on the screen it was on. Another screen or a web
page means the link went to the app's ordinary link handling, so this build has
no hook and the **Set network** did not take. The hook's state lives in memory:
a relaunch turns the network back on.

## Inspect and Screenshot

Pair them in one Mac script, so the dump and the frame show the same screen.
Take the screenshot first: `maestro hierarchy` takes seconds to start, and
transient UI may be gone by then.

```bash
cd /Users/runner/workspaces/ios
. /tmp/ui-repro.java.env
UDID=$(cat /tmp/agentic-testing.udid)
xcrun simctl io "$UDID" screenshot /tmp/agentic-testing/03_after_tap.png
maestro --device "$UDID" hierarchy
```

In the hierarchy, `resource-id` is the accessibility identifier, the id to
prefer (`id:`), and `text` / `accessibilityText` the text. On an iPad, split
views, sidebars, and popovers in place of sheets change the accessibility
tree: take every selector from this run's dump, never from an iPhone run of
the same screen. Bring each
screenshot back with `devbox download <name> /tmp/agentic-testing/<file>
"$ATTEMPT_DIR/<file>"`, and `Read` it on Linux. Never leave a capture only on
the box.

## Act

Write a tiny flow for the intent, starting with `appId: <bundle id>` and
`---`, upload it, and run it in one Mac script. Never run a committed flow to
act. On `brand`, navigate by taps, never a `com.faire.brand.prerelease://`
link: the Brand app's default root drops custom-scheme links.

```bash
maestro --device "$UDID" test /tmp/agentic-testing/step.yaml
```

## Burst

One `devbox exec` per frame is far too slow, so the loop runs on the Mac.
`maestro test` takes seconds to start and returns only after the screen
settles, so a fixed number of frames would miss the action. Run the action in
the background and take frames until it exits (at most 60), then six more for
the end state. macOS `date` has no milliseconds; use `perl`:

```bash
cd /Users/runner/workspaces/ios
. /tmp/ui-repro.java.env
UDID=$(cat /tmp/agentic-testing.udid)
ms() { perl -MTime::HiRes=time -e 'printf "%d", time * 1000'; }
frame() {
  now=$(ms)
  xcrun simctl io "$UDID" screenshot "/tmp/agentic-testing/burst/f_t$((now - start))ms.png" > /dev/null 2>&1
}
rm -rf /tmp/agentic-testing/burst /tmp/agentic-testing/burst.tar && mkdir -p /tmp/agentic-testing/burst
start=$(ms)
maestro --device "$UDID" test /tmp/agentic-testing/step.yaml &
MAESTRO_PID=$!
n=0
while kill -0 "$MAESTRO_PID" 2>/dev/null && [ "$n" -lt 60 ]; do
  frame
  n=$((n + 1))
done
for i in 1 2 3 4 5 6; do frame; done
wait "$MAESTRO_PID"
echo "maestro exit $?"
ls /tmp/agentic-testing/burst
COPYFILE_DISABLE=1 tar -C /tmp/agentic-testing/burst -cf /tmp/agentic-testing/burst.tar .
```

For a burst with no action, replace everything from the `maestro` line through
`echo "maestro exit $?"` with `for i in 1 2 3 4 5 6 7 8 9 10 11 12; do frame; done`.

Download `burst.tar` outside `$ATTEMPT_DIR`, so the tar itself is not uploaded,
then extract it into a new `$ATTEMPT_DIR/burst-<n>/` per burst, so two bursts
never overwrite each other's frames. An empty `ls` means the burst failed. The
times in the names count from just before Maestro started, and the early frames
show its startup: find the frame where the action begins, and judge the window
from there. Each frame takes as long as `simctl` does, so frames are farther
apart than on Android.

## Stop recording

SIGINT the recorder, wait until its pid has exited and the file keeps a
non-zero size for two seconds, and print `WAIT_OK` or `WAIT_FAILED`:

```bash
.agents/skills/namespace-macos-devbox/scripts/macos-devbox.sh exec <name> -- bash -lc 'pid=$(cat /tmp/agentic-testing.record.pid 2>/dev/null || true); if [ -n "$pid" ]; then kill -INT "$pid" || true; fi; for i in 1 2 3 4 5 6 7 8 9 10; do if [ -n "$pid" ] && kill -0 "$pid" 2>/dev/null; then sleep 1; continue; fi; size=$(wc -c < /tmp/agentic-testing/<scenario_id>.mp4 2>/dev/null || echo 0); if [ "$size" -gt 0 ]; then sleep 2; size2=$(wc -c < /tmp/agentic-testing/<scenario_id>.mp4 2>/dev/null || echo 0); if [ "$size2" -gt 0 ] && [ "$size2" -eq "$size" ]; then echo WAIT_OK; exit 0; fi; fi; sleep 1; done; echo WAIT_FAILED; exit 0'
```

Download `<scenario_id>.mp4` into `$ATTEMPT_DIR` only on `WAIT_OK`. Then, on
`WAIT_OK` and `WAIT_FAILED` alike, delete the recording and the pid file on the
Mac, so a later attempt whose recorder never starts finds nothing and prints
`WAIT_FAILED` instead of reusing this attempt's video:

```bash
.agents/skills/namespace-macos-devbox/scripts/macos-devbox.sh exec <name> -- rm -f /tmp/agentic-testing/<scenario_id>.mp4 /tmp/agentic-testing.record.pid
```

## Clean up

After every capture and the recording are back on Linux, expire the box:

```bash
.agents/skills/namespace-macos-devbox/scripts/macos-devbox.sh expire <name>
```

Attempt 2 reuses the same box, so expire it only after the last attempt. Its
relaunch also clears any **Set network**. A
skipped expire leaks the Mac: nobody else knows the box name.

## Device

`device` has `device_id` (the UDID), `app_id` (the app's bundle id), `variant`
(the app's Variant), `model` (the simulator device type that booted, from
**Prepare**'s `model=` line, such as `iPad Pro 13-inch (M5)`), `viewport`
(`mobile` or `tablet`), and `animations_disabled: false`.
