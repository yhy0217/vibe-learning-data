# CX Feedback Explorer

Build a self-contained, filterable "feedback explorer" artifact for any customer-feedback topic at Faire.

## What It Does

Provides a single skill that turns one sentence ("what are brands saying about Faire Direct, last 30 days") into a shareable dashboard:

- Pulling Zendesk, Salesforce (Gong feedback + retailer objections) and Decagon rows from Snowflake with collision-checked keyword patterns
- AI-classifying every row against a versioned, per-topic taxonomy (theme, Product vs GTM, sentiment, blocker, exclusion code)
- Rendering a static HTML page whose date, source, theme, sentiment and text filters all recompute instantly in the browser
- Verifying the page (SQL cross-check, headless browser run, screenshots) before delivering it
- Rerunning incrementally so prior classifications are never re-decided

The skill ships with its bundled resources: `templates/` (page template and inline Chart.js block), `scripts/` (`build.py` and the `check_explorer.js` verifier) and `references/` (SQL, taxonomy registries, example classified runs). Installing the plugin is what makes those resources available; a bare `SKILL.md` on its own produces blank dashboards.

## Available Skills

### cx-feedback-explorer

Guide for building, verifying and refreshing a customer-feedback explorer.

**Use when:**

- Anyone asks what customers, brands, retailers or BSMs are saying about a topic
- Someone wants a feedback dashboard, VOC report or "top themes" for shipping, FBF, Insider, payments or any other topic
- Zendesk, Decagon, Gong or Salesforce feedback is mentioned
- An existing explorer needs to be rerun, refreshed or scheduled

See [skills/cx-feedback-explorer/SKILL.md](skills/cx-feedback-explorer/SKILL.md) for full documentation.

## Plugin Structure

```text
plugins/cx-feedback-explorer/
├── .claude-plugin/
│   └── plugin.json
├── .cursor-plugin/
│   └── plugin.json
├── skills/
│   └── cx-feedback-explorer/
│       ├── SKILL.md
│       ├── references/
│       ├── scripts/
│       └── templates/
└── README.md
```

## Setup

### Claude Code Plugin Installation

```text
/plugin marketplace add faire/shared-eng
# or: /plugin marketplace add git@github.com:Faire/shared-eng.git
/plugin install cx-feedback-explorer@faire-shared-eng
/reload-plugins
```

Then use:

```text
/cx-feedback-explorer:cx-feedback-explorer
```

### Cursor Plugin Installation

```text
/add-plugin cx-feedback-explorer
```

Then use:

```text
/cx-feedback-explorer:cx-feedback-explorer
```

## Validation

```bash
cd plugin-testing
uv sync
uv run python validate_plugin.py --repo-root .. plugins/cx-feedback-explorer
```
