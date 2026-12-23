# Web driver

How each operation of `agentic-testing-execute-web` runs. `<AT>` is the `agentic-testing` directory and `ROOT` is `workspace_root` from `run.json`. Work from `$ROOT/frontend`. `SCRIPTS` is `$ROOT/frontend/.agent-profiles/agents/__scripts__/test_executor`, the frontend's browser helpers.

Read these once, in full, before the first action:

- `$ROOT/frontend/.agents/skills/browser-control/SKILL.md`: the `/__faire-devtools` command URLs.
- `$ROOT/frontend/.agents/skills/agent-browser/SKILL.md`, then run `agent-browser skills get core --full` once.
- The feature-spec skills (`metadata.spec_kind: feature-spec`) nearest the packages the scenario exercises, as `browser-control` directs.

## Prepare

Start your own server. The script's docstring says what it does and what it prints.

```bash
START="$(python3 <AT>/scripts/setup_web.py start --apps "<the scenario's required_apps, comma-separated; its app alone without any>" --project "<the scenario's app>" --route "<the scenario's entry_route, or / without one>" --log "$WORK/server.log" --timeout 1200)" || START_FAILED=1
```

- `ready: false`, or no progress in `$WORK/server.log` for several minutes: stop it, then read the reason and the log. Most failures are intermittent local setup problems. Fix what you can without changing the PR's code or dependencies, and start once more if your time allows. If it still fails, the scenario is `blocked` with `Server start failed (<cause>): <reason>`, then `files` and `excerpt` when present, and a note with the evidence when the log points at a change in the PR. Skip the browser.
- `ready: true`: every app in `projects` is on `server_url`.
- If a page the steps open is served by an app that is not running (404, or another app's page), find the app whose `routeMatcher` claims its path (`grep -l 'group: "marketplace"' packages/*/*/hive.config.ts`), stop the server, and start it once more with that app added. Reload and note the restart in `observations`, once at most.
- If `$WORK/server.log` later shows `<app> exited with code`, stop the server, start it once more, go on, and name the restart in `observations`. From then on, use the new start's `server_url`, `projects` and `pid`. A second stop is `blocked` with `Server stopped during the run:` and that line. An error page with no such line is the product's answer.

Then open a session of your own. Source this env file before every `agent-browser` and `recording_lifecycle.sh` command:

```bash
cat >"/tmp/agent-browser-<scenario_id>.env" <<EOF
export AGENT_BROWSER_SESSION="<RUN_ID>-<scenario_id>"
export AGENT_BROWSER_RECORDING_STATE_FILE="/tmp/<scenario_id>.recording.state"
EOF
source "/tmp/agent-browser-<scenario_id>.env"
bash "$SCRIPTS/recording_lifecycle.sh" reset-context
agent-browser set viewport <W> <H>
```

The viewport is the scenario's `viewport_dimensions` when it has them. Otherwise its `viewport`: 1280x720 for `desktop`, 375x667 for `mobile`, 768x1024 for `tablet`. A scenario with neither gets 1280x720 unless its steps or `entry_state` ask for a phone or tablet: then 375x667 for a phone and 768x1024 for a tablet. Open the entry route, then **Set the test token**, run `agent-browser reload`, run **Prove the test token**, and confirm `agent-browser evaluate "window.innerWidth"` equals `<W>`. If it differs, every check is `inconclusive` with that as evidence, and you go to the skill's Step 8.

## Set the test token

The web app sends the `X-E2E-TEST-TOKEN` header only when local storage on `server_url` holds `E2E_TEST_TOKEN`, as the frontend's Playwright setup sets it. Without it, backend logs for the scenario cannot be found by its token. Set it on the open page, before the reload that loads the app:

```bash
agent-browser evaluate "localStorage.setItem('E2E_TEST_TOKEN', 'agentic-<scenario_id>')"
```

**Prove the test token** reads it back with `agent-browser evaluate "localStorage.getItem('E2E_TEST_TOKEN')"`, which must print `agentic-<scenario_id>`. Prove it after the reload, and again before the step under test, since signing in or out can clear local storage. Does it print anything else? Set it once more, reload, and prove it again. If it still differs, the scenario is `blocked`, `infra` with reason `startup`, and the `blocked_reason` `Test token not set: <what it printed>`.

## Set overrides

For each key in `setting_overrides`, open on `server_url`:

```text
/__faire-devtools/setting-override?setting=<key>&valueJson=<URL-encoded JSON value>&redirect=false
```

with the exact key and JSON value, then `agent-browser reload` before asserting.

## Prove overrides

Open `/__faire-devtools/status` and read the stored `PublicSettingsOverrides`. Every requested key must be there with its requested value. Return what the page showed as `evidence`. A key that is absent or different is `blocked`.

## Sign in

Open the sign-in command with the email and password the step gives, and `redirect=false` so a status page is left to read. A scenario whose `entry_state` says the tester is signed in with the shared admin account signs in with `$E2E_ADMIN_EMAIL` and `$E2E_ADMIN_PASSWORD` from the environment; never seed or write that login:

```text
/__faire-devtools/sign-in?email=<email>&password=<password>&next=<the scenario's entry_route, or />&redirect=false
```

Confirm `loginState` is `LOGIN_OK`, then open the route. The cookies are already set.

- `ISSUED_LOGIN_CODE` or `MFA_REQUIRED` means a code was already issued: repeat the URL with `mfaCode=123123`.
- `MFA_METHOD_SELECTION_REQUIRED` means no code exists yet, and `123123` would fail with "Invalid combination of email address, code and password". Repeat the URL with `mfaMethod=EMAIL_ADDRESS`, then once more with `mfaCode=123123`.

Any other state, or a failure, is `blocked`. Use staging or development credentials only, never production ones.

## Judge browser-only checks

Some checks pass in a person's browser and fail in the agent's. Judge them this way, and call a check you cannot judge this way `inconclusive`, never `fail`:

- **Focus trap.** Do not press Tab to prove it. Check for `[data-radix-focus-guard]` or `[role=dialog][aria-modal=true]` in the accessibility tree.
- **Focus after a modal closes.** Wait about 600 ms before reading `document.activeElement`.
- **Overlay click.** Click the overlay by selector (`[data-radix-dialog-overlay]`), never by coordinates.
- **ARIA.** Read both attributes from one element with one compound selector.
- **Something only a person can see** (an SMS, a push notification, a third-party site): `inconclusive`, with what a person should check.

## Record

Recording starts after **Sign in** and **Set overrides**, because it begins a fresh context that keeps cookies and storage, and never ends with `agent-browser close`:

```bash
WEBM="$ATTEMPT_DIR/<scenario_id>.webm"
bash "$SCRIPTS/recording_lifecycle.sh" start "$WEBM"
TEST_STARTED_AT=$(date +%s)
```

Keep it running until the last action. If it fails to start, carry on without a video.

## Inspect

`agent-browser snapshot` for the accessibility tree and its `@eN` references, and `agent-browser evaluate` for a value the tree lacks. Copy references from the latest snapshot, never from a screenshot. Before every click, fill, or assertion that may be below the fold, run `agent-browser scrollintoview <selector or @ref>` and wait about 400ms.

## Act

Use the `agent-browser` click, fill, press, and scroll commands, one per intent. Never run the frontend's own test runners (Playwright, Jest) or `agent-browser close` while recording.

## Screenshot

`agent-browser screenshot "$ATTEMPT_DIR/NN_label.png"`. For a motion check, take frames back to back and name each by elapsed time since the action, `f_t<ms>ms.png`, from a clock you read, with no `sleep`.

## Check email

`faire auth` uses the shared E2E admin account. Search for the recipient account's token (from `seeded_data`) among mail sent since `TEST_STARTED_AT`:

```bash
faire auth >/dev/null
faire api ls /api/email >/dev/null
SEARCH=$(jq -nc --arg r "$RECIPIENT_TOKEN" '{token: $r, limit: 50, sent_only: true}')
for _ in $(seq 18); do
  EMAILS=$(faire api call /api/email/search --method POST --data "$SEARCH" |
    jq -c --argjson s "$((TEST_STARTED_AT * 1000))" '[.emails[] | select(.created_at >= $s)]')
  [ "$(jq length <<<"$EMAILS")" -gt 0 ] && break
  sleep 10
done
```

Wait three minutes at most. Read the email with `faire api call "/api/email/view/<token>/html" --raw`, strip the tags, save the text and subject as `email-<n>.txt` in `$ATTEMPT_DIR`, and judge the check from that text. Name the email's admin URL, `https://www.staging.faire.dev/admin2/eng/emails/by-token?token=<token>`, in the row's `evidence`. No email in time, or a failed `faire auth` or `faire api call`, leaves the check `inconclusive`, never `fail`.

## Stop recording

```bash
bash "$SCRIPTS/recording_lifecycle.sh" stop "$WEBM"
```

If it fails, report no video. If the browser daemon stops responding, the scenario is `blocked`.

## Clean up

In order, ignoring each failure:

1. Stop the recording if one is running.
2. Open `/__faire-devtools/clear-setting-overrides?redirect=false`.
3. `agent-browser close` for your session.
4. `python3 <AT>/scripts/setup_web.py stop <pid>` with the latest `pid` **Prepare** printed.

## Never

- Start a server any other way than `setup_web.py`, or reuse one that is not yours.
- Run `agent-browser close` between **Record** and **Stop recording**, or `close --all` at any time, which ends sessions that are not yours.
- Put production credentials in a sign-in URL.
