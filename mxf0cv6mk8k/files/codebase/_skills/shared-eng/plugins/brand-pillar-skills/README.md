# Brand Pillar Skills (brand-pillar-skills)

A shared-eng marketplace plugin for Brand Pillar AI skills. Use this plugin to publish skills that help engineers across Brand pods work more effectively with Cursor and Claude Code.

## What It Does

Hosts skills contributed by Brand Pillar teams (pods, platform, and cross-pillar initiatives). Skills here are installed via the shared-eng marketplace instead of copied into individual repos, so improvements compound for everyone on the pillar.

## Available Skills

| Skill                                                                    | What it does                                                                                                                                                                                     |
| ------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| [`recommend-ticket-assignee`](skills/recommend-ticket-assignee/SKILL.md) | Recommend the best-fit engineer for a Linear issue from the Product Area mapping, the owning pod's Snowflake roster, and a vacation/OOO check. Read-only — it never assigns or edits the ticket. |

## Adding a Skill

1. Create `skills/<skill-name>/SKILL.md` with Faire-required `metadata` (`product_area`, `id`, `version`) — see [faire-skill-creator](https://github.com/Faire/shared-eng/tree/main/plugins/default-eng/skills/faire-skill-creator).
2. Bump `version` in `.claude-plugin/plugin.json` and `.cursor-plugin/plugin.json` (minor for new skills).
3. Update `version` for `brand-pillar-skills` in `.cursor-plugin/marketplace.json` and `.claude-plugin/marketplace.json`.
4. Document the skill in this README under **Available Skills**.
5. Run plugin validation from `plugin-testing/` (see below).

Good candidates: Brand-specific workflows (catalog, pricing, onboarding), pillar conventions, integration-test or CI patterns, and pod playbooks that multiple teams reuse.

## Plugin Structure

```text
plugins/brand-pillar-skills/
├── .claude-plugin/
│   └── plugin.json
├── .cursor-plugin/
│   └── plugin.json
├── skills/
│   └── <skill-name>/
│       └── SKILL.md
└── README.md
```

## Installation

### Cursor

```text
/add-plugin brand-pillar-skills
```

### Claude Code

```text
/plugin marketplace add faire/shared-eng
# or: /plugin marketplace add git@github.com:Faire/shared-eng.git
/plugin install brand-pillar-skills@faire-shared-eng
/reload-plugins
```

## Validation

```bash
cd plugin-testing
uv sync
uv run python validate_plugin.py --repo-root .. plugins/brand-pillar-skills
```
