# Prerequisites

Run each check yourself; never ask the person to run a command to _check_ something. Check only what
the person's request needs, and report problems only. Don't list the checks that passed.

| #   | Check                       | How to check                                                                                                                                                                                                       | Needed for                                    |
| --- | --------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | --------------------------------------------- |
| 1   | In the backend repo         | `git rev-parse --show-toplevel` succeeds, and that directory contains `backend/backend-net-terms/` and `.agents/skills/taktile-xp/`                                                                                | everything                                    |
| 1b  | Checkout up to date         | `git fetch origin main`, then `git log --oneline HEAD..origin/main -- '.agents/skills/taktile-xp*' backend/backend-net-terms/.agents/skills/taktile-xps` is empty. A failed fetch is not a blocker; skip the check | everything (warn only)                        |
| 2   | Feature guide present       | `backend/backend-net-terms/.agents/skills/taktile-xps/SKILL.md` exists                                                                                                                                             | everything (warn only)                        |
| 3   | Notion connector working    | a Notion fetch tool is available, and fetching `collection://f30f4e8e-8f79-47da-9ddd-872c12d124a2` returns the **Taktile XP Requests** schema                                                                      | drafting a doc, build, go-live                |
| 4   | A way to open PRs           | a GitHub connector tool is available, **or** `gh auth status` exits `0`. Neither is a blocker; see fix 4                                                                                                           | build, go-live, new-action skeleton PR (warn) |
| 5   | `platform-configs` checkout | `git -C ../platform-configs rev-parse --show-toplevel` succeeds (a clone beside `backend`)                                                                                                                         | new monitors only (warn)                      |
| 6   | Taktile connector working   | a Taktile `flows__list_flows` tool is available, and calling it with `limit: 1` returns a flow                                                                                                                     | drafting a doc, build (warn only)             |

Questions ("can we do X?") need only checks 1 and 1b. Drafting a doc needs checks 1–3, including
1b, and warns on check 6; it never needs GitHub. Without check 6, Claude can't see the live Taktile flows,
so shared-field changes fall back to `Unknown — <flow owner>`
([live-flow-impact.md](live-flow-impact.md)).

## Fixes, in plain language

- **1. Not in the backend repo.** "Claude needs to be started inside your copy of the `backend` repo.
  Open the Claude app's Code tab on your `backend` folder (or `cd` into it in a terminal and run
  `claude`), then ask again." If they have no checkout, point them to the setup section of the
  **Taktile XP Hub** in Notion (`3ff2efb5c25a8154b17cd128e800b2bf`); do not clone anything for them.
- **1b. Checkout behind.** Not a blocker. Say: "Your copy of the `backend` repo is missing recent
  updates to these Taktile instructions. Want me to update it first?" On a yes, update it only when it
  is on `main` with no local changes (`git pull --ff-only`). Otherwise say what is in the way (another
  branch, or unsaved changes) and carry on with the copy they have.
- **2. Feature guide missing.** Not a blocker. Say: "The Taktile catalog isn't in this checkout yet, so
  I'll read the code directly. My classifications will be less certain, and I'll mark them that
  way." Downstream skills fall back to code and label every result _(from code — no catalog)_.
- **3. Notion not connected.** "Claude can't reach Notion yet. In the Claude app, open Settings →
  Connectors and connect Notion with your Faire account (in the terminal version, run `/mcp`). Then
  ask me again." If the connector is present but the fetch fails with a permission error, say they
  need access to the **Taktile XP Requests** database and name the Ops DRI or Eng owner to ask.
  Do not work around a missing connector by asking them to paste the doc.
- **4. No GitHub connector.** Not a blocker; recommend it: "To let me open the PRs for you, connect
  GitHub in the Claude app under Settings → Connectors. Without it, I'll give you a link per PR to
  open yourself." Don't ask them to install the GitHub CLI.
- **5. No `platform-configs` checkout.** Only matters when an XP needs new Datadog monitors. Say: "The
  monitors live in the `platform-configs` repo, which isn't next to your `backend` folder. I can
  write the change for the Eng reviewer to open instead, or you can clone it beside `backend`." Do
  not clone it for them.
- **6. Taktile not connected.** Not a blocker; recommend it: "To let me check your live Taktile flows
  (for example, which flows a new field would change), connect Taktile in the Claude app under
  Settings → Connectors (in the terminal version, run `/mcp`). Without it, I'll list those flows
  for their owners to check." If the connector is there but the call fails with a permission error,
  say they need read access to the Taktile workspace and name the Eng owner to ask.
