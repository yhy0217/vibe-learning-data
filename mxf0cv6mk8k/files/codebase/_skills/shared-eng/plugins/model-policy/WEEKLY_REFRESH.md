# Weekly Frontier Refresh

This plugin tracks Cognition's [FrontierCode 2.0](https://cognition.com/frontiercode) leaderboard so our tiered subagent picks stay on the cost/quality Pareto frontier among models pickable on Faire's Cursor account.

## What the weekly job does

1. Downloads the latest benchmark data from `benchmark.dataUrl` in `model-recommendations.json`.
2. Recomputes three Pareto frontiers:
   - `overall`: every `(model, effort)` point on the leaderboard, annotated with `cursorPickable`.
   - `cursorPickable`: only models listed in `cursorSubagentModels`.
   - `cursorWorkerPickable`: only models listed in `cursorWorkerModels` (the Cursor Project CreateAgent `model` list).
3. Updates `frontierSnapshot` in `model-recommendations.json` (preserving all other keys and key order).
4. Prints a Markdown drift report covering:
   - Whether each role's Cursor pick is still on the `cursorPickable` frontier and whether its score or cost changed.
   - Whether each tier's `workerSlug` is still worker-pickable and on the `cursorWorkerPickable` frontier.
   - New models that appeared on the `overall` frontier since the previous snapshot.
   - Current `gaps` entries, so a human can check whether any of them became pickable for Cursor subagents.
5. Exits `0` if every Cursor role pick and worker pick is still on its frontier, or `2` if any pick fell off.

## Commands

Run from `plugins/model-policy/`:

```bash
# Preview the drift report without modifying files
python3 scripts/refresh_frontier.py --dry-run

# Update frontierSnapshot in model-recommendations.json
python3 scripts/refresh_frontier.py

# Regenerate skills/model-policy/SKILL.md
python3 scripts/render.py
```

If you change any role pick, also bump `version` in `model-recommendations.json` to today's date, bump the plugin semver in `.claude-plugin/plugin.json`, `.cursor-plugin/plugin.json`, `.claude-plugin/marketplace.json`, and `.cursor-plugin/marketplace.json`, and run the test suite:

```bash
python3 scripts/render.py --check
python3 -m unittest discover -s tests
```

## Rules for benchmark-driven changes

When proposing a change based on benchmark results, change a role's pick only when:

- Another pickable `(model, effort)` is **both cheaper AND scores higher**, OR
- Another pickable `(model, effort)` is **within about 1 point of score for clearly less money**.
- **Never** pick an effort level that scores lower than the effort level below it.

These rules apply to the Cursor picks only. The Claude picks (`roles[].claudeCode`) come from user feedback, not from benchmark drift: for example, tier 2 is Opus at medium effort although high scores higher. Do not change a Claude pick in a refresh run, and do not flag it in the drift report. Their `score` and `costPerTask` values are not refreshed.

Keep `workerSlug` equal to `slug` when the subagent pick is worker-pickable. Otherwise pick the worker slug from `cursorWorkerPickable` by the same rules. When the CreateAgent `model` list changes, update `cursorWorkerModels`.

Also check whether any model in `gaps` has become pickable for Cursor subagents on Faire's account; if so, add it to `cursorSubagentModels` and re-run `refresh_frontier.py`.

## Dev portal mirror

The dev portal page in `Faire/frontend` mirrors `model-recommendations.json` byte-for-byte at `packages/dev-portal/cms/src/app/ai/models/_lib/modelRecommendations.json`. Whenever the JSON changes, update that copy in the same run.

## Automated run

A weekly Cursor Automation runs this flow. Each run:

1. Run `refresh_frontier.py`, then `render.py`.
2. If `git diff` is empty, stop. Open no PR.
3. Open a `Faire/shared-eng` PR from `cursor/model-refresh-YYYY-MM-DD` with the drift report in the body. Open it as a draft.
4. Copy the JSON to the frontend path above and open a matching `Faire/frontend` PR. Link the two PRs.
5. Request `ChinmayaNathany` as reviewer on both PRs.

The job never changes a role pick or adds a tier on its own, and Fable stays "on explicit request" only. If a pick fell off the frontier (exit code `2`) or a new model looks better, describe it in the PR body for the reviewer to decide.
