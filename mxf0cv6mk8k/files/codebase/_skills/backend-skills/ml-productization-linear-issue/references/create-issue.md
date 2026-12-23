# Create a productization issue

Use this reference only after the user chooses **create**.

Reuse `model_name`, `model_type`, and `linear_team_key` already confirmed while
searching. Re-ask a search field only if it is still missing.

## Confirm the remaining fields

Show one preview with each value marked `derived` or `user-provided`:

| Field                   | Requirement                                                    |
| ----------------------- | -------------------------------------------------------------- |
| `model_name`            | Reuse the confirmed search value                               |
| `model_type`            | Reuse the confirmed search value                               |
| `linear_team_key`       | Reuse the confirmed search value                               |
| `model_details`         | Confirm a short explanation of what is being productized       |
| `comet_ml_registry_url` | Confirm when available; otherwise use `TBD — add before merge` |

Wait for the user's approval of the complete preview. The Comet URL is the only
field that may remain pending.

## Create

Call `plugin-linear-linear:save_issue` with:

- `teamKey`: the confirmed `linear_team_key`
- `title` and `description` as written below

If that tool is unavailable, stop this path and follow
[linear-fallback.md](linear-fallback.md); do not invent a tool call or issue ID.

### Title

```text
[ML Productization] {model_type} - {model_name}
```

### Description

```text
Description:
model registry link: {comet_ml_registry_url}
model details: {model_details}

Checklist (Optional):
1. Model setup: feature registry, model deploy, and offline model DAG
2. Integration: inference/backend and product-caller wiring
3. Online validation to Live: shadow or dual-score validation, experiment ramp, or successful unpaused DAG
```

Capture the returned identifier and URL. Do not set or change issue status.
Do not invent either value.
