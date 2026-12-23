# Linear MCP — Amplified Project Bootstrap

**Parent skill:** [`../SKILL.md`](../SKILL.md).

Mechanics for `/groom-ideas` Accept → project create. `/idea` never runs this. Label **names**
live in [`linear-conventions.md`](../../amplified-os/references/linear-conventions.md); how to
**choose** tier / type lives in [`tiers.md`](../../amplified-os/references/tiers.md) /
[`project-types.md`](../../amplified-os/references/project-types.md).

Pass the source Idea on create via `save_project` `links`
(`[{ url, title: "Source Idea" }]`).

## Create the project

Apply **exactly one** tier label, **exactly one** project-type label, and `Amplified` in one
`save_project` call. `labels` replaces the full set — pass the complete set on every update.
Prefer the stable IDs below.

| Group        | Name                    | ID                                     |
| ------------ | ----------------------- | -------------------------------------- |
| Tier         | `Tier 1 - Independent`  | `22bdc01d-c8d8-4966-bde8-4291783816a0` |
| Tier         | `Tier 2 - Dynamic`      | `95516fe9-0f42-4ba1-8a78-14a8c83a037f` |
| Tier         | `Tier 3 - Orchestrated` | `8e006b2e-c8f2-4f6c-95ac-72101502113c` |
| Project type | `Feature`               | `9fd217d5-c974-4317-98e6-f34a228ed2bb` |
| Project type | `Quality`               | `559e1e15-7c31-47c5-97d1-0ca64b009a98` |
| Project type | `KTLO`                  | `f846956d-f435-4529-876e-0fb3eabd2d88` |
| Project type | `Foundational`          | `8c6b2bce-f788-49df-9471-c98d23e3c52a` |
| Project type | `Ongoing`               | `124442c4-eca2-4a9c-bf35-c2a01567436a` |
| —            | `Amplified`             | `854bb602-e260-44ca-9c96-adbf58f748e4` |

## Checkpoint automation

`AmplifiedProjectAutobot` creates the tier-appropriate checkpoint issues when `Amplified` and
exactly one tier label are present. Builder must not create those issues itself.

After create, poll `list_issues` for issues carrying the `Amplified` issue label. If none
appear:

1. Re-read the project. If `Amplified` was removed, the acting user needs Linear OAuth to
   Autobots; report that and stop.
2. Confirm exactly one tier label (and that a project-type label is present).
3. Do not hand-create replacements.

The actor who applied the labels is initially stamped as checkpoint DRI/assignee. If
bootstrap confirmed a different Project DRI, correct `assignee` on the generated issues.

## `spec-meta` project document

Title exactly `spec-meta` (idempotency key). Minimal shape:

```json
{
  "version": "2.0",
  "id": "20260730-brand-shipping-speed",
  "tier": 2,
  "edd_required": true,
  "learning_xp": false,
  "spec": {
    "name": "Brand Shipping Speed",
    "description": "...",
    "slack_channel": null
  },
  "linear": {
    "team": { "id": "...", "name": "..." },
    "project": { "id": "...", "url": "..." },
    "checkpoints": {},
    "tasks": {}
  }
}
```

Write: `list_documents` → match title → `save_document` with existing `id` when updating.
The project tier label is authoritative; `spec-meta.tier` mirrors it.
