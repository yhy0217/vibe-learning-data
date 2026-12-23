# pre-checks

A Claude Code mod that shows what a repo's pre-checks did while an agent edits, and makes sure the model hears about it too.

It is the mechanism only. **Rules live in the repo being edited**, in `.agents/pre-checks.json`, next to that repo's `pre-push-validation` script. This plugin carries no rules of its own, so it never copies another repo's rules. A repo without that file gets nothing from the mod.

## What it does

On every `Edit` or `Write` that succeeds, the mod finds the repo root of the file, loads that repo's rules (cached for 30 seconds) and matches the repo-relative path.

| Rule field | What happens                                                                                                                                                                  | Who sees it                          |
| ---------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------ |
| `remind`   | The first time the rule matches in a session, the reminder (and the skill to use) is appended to the tool result as model-only context.                                       | The model, plus a row in the pane    |
| `run`      | The repo's cheap check starts in the background, cached by file hash. The edit never waits for it. A failure is handed to the model on its next tool call and raises a toast. | The model, the pane, the status line |

A `git push` through Bash is also counted as allowed or denied, with the denial reason. `faire agent pre-push-validation` stays the only push gate; the pane shows its result next to the earlier checks.

## Rules file

`.agents/pre-checks.json` in the repo root:

```json
{
  "version": 1,
  "rules": [
    {
      "id": "example-rule",
      "paths": ["**/some-dir/*.ext"],
      "remind": {
        "skill": "some-skill",
        "text": "One sentence the model should know."
      },
      "run": { "argv": ["trunk", "check", "{file}"], "timeoutSec": 60 }
    }
  ]
}
```

- `paths`: globs on the repo-relative path. `**` crosses directories, `*` and `?` do not.
- `remind`: `skill`, `text`, or both.
- `run.argv`: an argument vector, never a shell string. `{file}` is replaced by the absolute path. The command must be `trunk`: the rules file is repo content, so it cannot name an arbitrary script to run when an agent edits a file. Keep it to checks that finish in seconds; the full gate belongs in `pre-push-validation`. `timeoutSec` defaults to 60 and is capped at 120.
- A rule needs `remind`, `run` or both. Malformed rules are skipped and named in the debug log.

## Measuring value

`/pre-checks stats` prints cumulative counters kept in the plugin store. They are low-cardinality on purpose, so they can be forwarded later:

- `rules_fired`, `reminders_injected`
- `checks_run`, `checks_passed`, `checks_failed`, `fixed_before_push` (a check that failed and later passed on the same file)
- `edit_hook_ms` and `edit_hook_calls`: time the hook spent, so the overhead is visible (it should stay in the tens of milliseconds)
- `push_allowed`, `push_denied`

The number that matters is the first-push pass rate of `pre-push-validation` for sessions with and without the mod. That needs a central forwarder and is not part of this version.

## Commands

- `/pre-checks` opens the pane (it also opens itself the first time a rule fires).
- `/pre-checks stats` prints the counters.

## Install

```text
/plugin marketplace add faire/shared-eng
/plugin install pre-checks@faire-shared-eng
/reload-plugins
```

Claude Code only, version 2.1.322 or newer (the mod API). Cursor hooks differ; because the rules and classification are plain repo files, a Cursor adapter can reuse them later.

## Develop

```bash
claude plugin validate plugins/pre-checks
claude plugin test plugins/pre-checks
```
