# Preview link encoding and presentation

Run from the backend repo root. Encode **each** JSON file that Step 5 wrote;
never pass the web gzip to the app previews or the app gzip to the web
visualizer. The app payload goes to both Android and iOS.

## Pre-flight (once, before any session)

```bash
bash .agents/skills/sdui-component-visualizer/tools/preflight-revyl.sh
```

Exit 0 prints `ready`. Exit 3 means the Revyl CLI is not authenticated:

- **Interactive:** rerun with `--login`, show the user the approval URL it
  prints, and wait for it to finish before starting sessions.
- **Non-interactive / bots:** `REVYL_API_KEY` must be set. Do not run
  `--login`; report the failure and stop.

Exit 1 names the missing tool or app ID. A `warn:` about headless Chrome means
skip the local web render check; the web link is still required.

The iOS preview also needs the Faire CLI (`faire`) and staging admin access
(`E2E_ADMIN_EMAIL` / `E2E_ADMIN_PASSWORD` on Cloud agents, or `faire auth --env new_staging`
elsewhere): the iOS app ignores `faire-sdui://` links until a user is signed in, so the
script seeds a staging retailer and signs in as it. Without that, iOS exits 6.

## Shared payload (no platform split)

Each `preview-revyl.sh` call takes about a minute, so run both platforms in the
background, writing to temp files, then `wait` on each PID so you get its exit
code. Do **not** use `VAR=$(... &)` — backgrounding inside `$()` is invalid in
zsh. A non-zero exit means that platform has no session: handle it per the
exit codes in Script notes, and never present a Revyl line for it.

```bash
TOOLS=.agents/skills/sdui-component-visualizer/tools
ENCODED=$($TOOLS/encode-payload.py .scratchpad/sdui-viewlayout-preview.json)
bash $TOOLS/preview-revyl.sh .scratchpad/sdui-viewlayout-preview.json --platform android --encoded "$ENCODED" > /tmp/sdui_android.json 2>/tmp/sdui_android_err.txt &
ANDROID_PID=$!
bash $TOOLS/preview-revyl.sh .scratchpad/sdui-viewlayout-preview.json --platform ios --encoded "$ENCODED" > /tmp/sdui_ios.json 2>/tmp/sdui_ios_err.txt &
IOS_PID=$!
WEB_URL=$(bash $TOOLS/preview-web.sh .scratchpad/sdui-viewlayout-preview.json --encoded "$ENCODED" 2>/dev/null)
printf '%s' "$WEB_URL" > .scratchpad/sdui-web-url.txt
wait $ANDROID_PID; ANDROID_EXIT=$?
wait $IOS_PID; IOS_EXIT=$?
echo "android exit=$ANDROID_EXIT ios exit=$IOS_EXIT"
cat /tmp/sdui_android.json /tmp/sdui_ios.json
bash $TOOLS/verify-preview-url.sh .scratchpad/sdui-web-url.txt
bash $TOOLS/verify-preview-url.sh .scratchpad/sdui-deeplink-android.txt   # only if ANDROID_EXIT is 0
bash $TOOLS/verify-preview-url.sh .scratchpad/sdui-deeplink-ios.txt       # only if IOS_EXIT is 0
```

## Platform split (product/brand grids, `isMobileApp` branches)

```bash
TOOLS=.agents/skills/sdui-component-visualizer/tools
APP_ENCODED=$($TOOLS/encode-payload.py .scratchpad/sdui-viewlayout-preview-app.json)
WEB_ENCODED=$($TOOLS/encode-payload.py .scratchpad/sdui-viewlayout-preview-web.json)
bash $TOOLS/preview-revyl.sh .scratchpad/sdui-viewlayout-preview-app.json --platform android --encoded "$APP_ENCODED" > /tmp/sdui_android.json 2>/tmp/sdui_android_err.txt &
ANDROID_PID=$!
bash $TOOLS/preview-revyl.sh .scratchpad/sdui-viewlayout-preview-app.json --platform ios --encoded "$APP_ENCODED" > /tmp/sdui_ios.json 2>/tmp/sdui_ios_err.txt &
IOS_PID=$!
WEB_URL=$(bash $TOOLS/preview-web.sh .scratchpad/sdui-viewlayout-preview-web.json --encoded "$WEB_ENCODED" 2>/dev/null)
printf '%s' "$WEB_URL" > .scratchpad/sdui-web-url.txt
wait $ANDROID_PID; ANDROID_EXIT=$?
wait $IOS_PID; IOS_EXIT=$?
echo "android exit=$ANDROID_EXIT ios exit=$IOS_EXIT"
cat /tmp/sdui_android.json /tmp/sdui_ios.json
bash $TOOLS/verify-preview-url.sh .scratchpad/sdui-web-url.txt
bash $TOOLS/verify-preview-url.sh .scratchpad/sdui-deeplink-android.txt   # only if ANDROID_EXIT is 0
bash $TOOLS/verify-preview-url.sh .scratchpad/sdui-deeplink-ios.txt       # only if IOS_EXIT is 0
```

## Web render check (local only)

The web preview does not use Revyl; its deliverable is the staging
`sdui-visualizer?payload_gzip=...` URL. To check that the layout renders,
capture a local screenshot and read it. Do not publish or link this image.
Skip this step when pre-flight warned that no headless Chrome is available.

```bash
bash $TOOLS/screenshot-web.sh "$WEB_URL"   # writes .scratchpad/sdui-preview-web.png
```

A blank or error page means the web payload is wrong; fix it before
presenting links.

## Script notes

**`encode-payload.py`** (run through `uv`) normalizes the file against the
backend layout protos in this checkout, then encodes it. It unwraps a single
`{"view_layout": …}` wrapper and rewrites every key to its snake_case proto
name, which is what the web visualizer reads (lowerCamel and other casings
are accepted). It then makes the JSON match what the backend sends clients:
fields set to `null` are dropped (an explicit `null` list crashes the web
visualizer and the Android viewer), every missing repeated or map field is
added as `[]` or `{}`, enum numbers become names, and numbers written as
strings become numbers. Missing scalars, enums and messages are left
unset, because proto2 fields have presence and the backend omits them too; a
required non-`*_UNKNOWN` enum such as `LeanProduct.state` must still be
written by hand. It does not guess at anything else: an unknown or misspelled
field, a string or array where a message is expected, a scalar where a list is
expected, a `null` list element or map value, two arms of one oneof, an
invalid enum name or number, a non-integer on an integer field, or a missing
`ViewLayout.logging_data` (mobile clients render nothing without it) exits 1
with the field path
(`Error: … ViewLayout.content[0]…header_component.title: expected object (TextElement), got string …`)
and no encoding. Fix that field in the scratchpad JSON and re-run (in
non-interactive mode, stop and report the error, as Step 6 says); do
not start previews or pass an empty `--encoded`. Any other non-zero exit, such
as `uv` missing or the first-run wheel download failing, is an environment
problem, not a JSON one. The preview scripts call it
themselves when `--encoded` is omitted, so they fail the same way.

**`preview-revyl.sh`** prints one JSON object per platform: `session_id`,
`viewer_url` (live device session), `screenshot_url` (public image),
`screenshot_path`, `screenshot_bottom_url` / `screenshot_bottom_path` (the same
screen after scrolling down; empty when scrolling changed nothing, and kept with
a `warn:` when the script cannot compare screenshots), and
`deep_link_file`. It writes the deep link file only after the viewer rendered, so
a failed platform has nothing to verify. It installs the latest build of the
Revyl app branch `SDUI_REVYL_BRANCH` (default `main`). Screenshot files are named
per session, so parallel runs never overwrite each other; pass `--tag before` /
`--tag after` to keep the deep link files of two runs of one platform apart
(`sdui-deeplink-<platform>-<tag>.txt`).

How each platform receives the payload:

- **Android** gets the deep link at launch and accepts links up to
  `SDUI_REVYL_MAX_DEEPLINK_LENGTH` (default `50000`).
- **iOS** ignores `faire-sdui://` links until a user is signed in, and drops any
  link longer than 2048 characters without showing an error. The script signs in
  first (`ios-sign-in.sh`), then sends the link when it fits
  (`SDUI_REVYL_IOS_MAX_DEEPLINK_LENGTH`, default `2048`). Longer payloads, which is
  nearly every real one, are typed into the viewer's Edit JSON editor instead
  (up to `SDUI_REVYL_IOS_MAX_JSON_LENGTH`, default `100000`).

After delivery the script checks that the viewer's Edit JSON button is on screen,
that the viewer shows no error (the viewer's warning-triangle error view on iOS,
the exact label `Rendering Error` on Android), and, on iOS, that the device log
has no decode failure. In
editor mode the screen must also differ from the empty viewer it started from.
A session that only shows the splash screen never reaches the output. Exit codes:

- **2, payload too large** (Android deep link over `SDUI_REVYL_MAX_DEEPLINK_LENGTH`,
  or iOS JSON over `SDUI_REVYL_IOS_MAX_JSON_LENGTH`): tell the user, simplify
  (drop repetitive list items first, then optional metadata; keep complete
  `flow_layout` rows), and re-run until it fits.
- **4, payload hook rejected:** `SDUI_PREVIEW_PAYLOAD_HOOK`, when set, is run as
  `<hook> <payload.json> <platform>` before a session starts. Report its
  output and fix the payload.
- **5, session failed:** rerun pre-flight, then retry that platform once.
- **6, iOS sign-in unavailable:** the Faire CLI, staging admin credentials, or
  seeding failed (stderr says which). Do not present an iOS line; say why.
- **7, viewer did not render the payload:** the session was stopped. The error text
  is on stderr. Fix the payload (or retry once if it names a viewer that was not
  open) and never present a link for that platform.

An empty `screenshot_url` with a `warn:` on stderr means the session started
but the screenshot or publish failed; still present the session link.

**`preview-web.sh`:** prints a staging visualizer URL to stdout immediately
(`https://www.staging.faire.dev/sdui-visualizer?payload_gzip=...`). `--local`
uses `http://localhost:3000/sdui-visualizer?...` and may start the frontend
dev server (non-blocking). `--base-url <url>` overrides the host.

## Verify every encoding (required)

Invalid `payload_gzip` does not render: the web visualizer leaves the editor
empty, and the app SDUI viewer stays blank. `encode-payload.py` roundtrips
each file it encodes, but web and app payloads are produced separately on a
platform split. Verify the web URL file and each started platform's deep link
file from the recipes above before presenting links. When assembled markdown exists (a written reply
or Samurai answer file), run the same check on that blob or file — it
verifies every `payload_gzip` in the text. Skip this extra pass in
interactive Path B if no such file exists; do not pass a missing
`.stored_answers/` path:

```bash
bash .agents/skills/sdui-component-visualizer/tools/verify-preview-url.sh .stored_answers/answer_<task>.md
```

Exit 0 prints `ok bytes=… keys=…` per encoding. Exit 1: do not publish; re-run
`encode-payload.py` and pass `--encoded` into the preview scripts.

## Link markdown (required)

Present every link as a markdown hyperlink — never raw or truncated URLs. The
web gzip query param will be long; that is expected. Never replace it with
`...`. Use the script output as-is: fill each Revyl line from that platform's
`screenshot_url`, `screenshot_bottom_url` and `viewer_url`. Omit a screenshot
link whose URL is empty. The bottom screenshot shows the end of the content, which
is often where a change lives (buttons, footers).

```text
Preview docs: [SDUI Visualizer docs](https://www.notion.so/faire/SDUI-Visualizer-Tools-2552efb5c25a80f69d7fd6c009d64296)
Android preview: [Screenshot](https://backend.revyl.ai/api/v1/reports-v3/proof-media/...) · [Scrolled to bottom](https://backend.revyl.ai/api/v1/reports-v3/proof-media/...) · [Live session](https://app.revyl.ai/sessions/...) (Revyl sign-in; ends after 30 min idle)
iOS preview: [Screenshot](https://backend.revyl.ai/api/v1/reports-v3/proof-media/...) · [Scrolled to bottom](https://backend.revyl.ai/api/v1/reports-v3/proof-media/...) · [Live session](https://app.revyl.ai/sessions/...) (Revyl sign-in; ends after 30 min idle)
Web preview: [Web preview](https://www.staging.faire.dev/sdui-visualizer?payload_gzip=...) (no login needed)
```

App screenshot URLs are public and outlive the session; live session links
expire. When the output is rendered markdown (PR comments), embed the app
screenshots as images (`![Android preview](https://backend.revyl.ai/api/v1/reports-v3/proof-media/...)`) under the link lines.

## Adjacent-component callout

Required when siblings were included. Immediately after the preview links,
name the changed entry vs each adjacent one. Omit when the preview contains
only the primary component.

```text
This preview includes adjacent components that render next to the changed one on the client — they are sibling context, not part of the modified recommender:
- Changed: `BrandPageFaireSourceMiniShopHeaderSduiRecommender` (`HeaderComponent`)
- Adjacent: `BrandPageFaireSourceMiniShopProductGridSduiRecommender` (`GridComponent`) — same `RecommenderSource` group
```

## After presenting links

**Interactive:** ask the user to validate.

**Non-interactive:** preview links only — no JSON paste, no follow-up questions,
stop on failure. Include the adjacent-component callout when siblings were
included.
