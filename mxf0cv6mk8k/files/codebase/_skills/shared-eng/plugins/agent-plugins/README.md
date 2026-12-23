# Agent Plugins

Tools and skills for maintaining and validating shared agent plugins across repositories.

## What It Does

Provides comprehensive guidance and validation tools for:

- Creating new Claude Code and Cursor plugins
- Maintaining existing plugins (updating metadata, adding/removing skills)
- Setting up plugin mirroring between Claude Code and Cursor marketplaces
- Validating plugin structure and configuration

## Available Skills

### agent-plugin-maintenance

Comprehensive guide for maintaining Claude Code and Cursor plugin mirroring.

**Use when:**

- Creating a new plugin
- Updating plugin metadata or structure
- Setting up plugin mirroring for the first time
- Reviewing plugin-related code changes

**Key topics covered:**

- Plugin structure and manifest files
- Setting up plugin mirroring (first-time setup)
- Maintaining existing plugins (updates, adding/removing skills)
- Validation and testing
- Best practices for manifests, skills, and code review
- External references to official documentation

See [skills/agent-plugin-maintenance/SKILL.md](skills/agent-plugin-maintenance/SKILL.md) for full documentation.

## Validation Tool

The `plugin-testing/` directory in the shared-eng repository provides a validation tool:

```bash
cd plugin-testing
uv sync  # Install dependencies
uv run python validate_plugin.py --repo-root .. plugins/agent-plugins
```

The validator checks:

- Both `.claude-plugin/plugin.json` and `.cursor-plugin/plugin.json` exist
- Required fields are present
- Names and versions match across manifests
- Skills directory structure is correct

## Plugin Structure

```text
plugins/agent-plugins/
├── .claude-plugin/
│   └── plugin.json           # Claude Code manifest
├── .cursor-plugin/
│   └── plugin.json           # Cursor manifest
├── skills/
│   └── agent-plugin-maintenance/
│       └── SKILL.md          # Plugin maintenance guide
└── README.md                 # This file
```

## Setup

### Claude Code Plugin Installation

```text
/plugin marketplace add faire/shared-eng
# or: /plugin marketplace add git@github.com:Faire/shared-eng.git
/plugin install agent-plugins@faire-shared-eng
/reload-plugins
```

Then use skills:

```text
/agent-plugins:agent-plugin-maintenance
```

### Cursor Plugin Installation

```text
/add-plugin agent-plugins
```

Then use skills:

```text
/agent-plugins:agent-plugin-maintenance
```

## Code Review Integration

The `agent-plugin-maintenance` skill is referenced in `AGENTS.md` code review guidelines. When reviewing plugin-related changes, agents will automatically apply this skill's checklist and best practices.

## External References

- [Claude Code Plugins Documentation](https://docs.anthropic.com/en/docs/build-with-claude/claude-for-vscode/plugins)
- [Cursor Plugins Documentation](https://docs.cursor.com/context/plugins)
- [Agent Skills Specification](https://agentskills.io)

## Examples

Study these existing plugins for reference:

- **SDD Plugin** (`plugins/sdd/`) — Complex plugin with multiple skills, scripts, templates
- **PR Review Plugin** (`plugins/pr-review/`) — Simpler workflow-focused plugin

## Troubleshooting

**Validation fails:**

```bash
cd plugin-testing
uv run python validate_plugin.py --repo-root .. plugins/<plugin-name>
```

Check the error messages for specific issues (missing files, invalid JSON, field mismatches).

**Skills not loading:**

- Verify `skills` field in `.cursor-plugin/plugin.json` is set to `"./skills/"`
- Check that each skill directory contains a `SKILL.md` file
- Try `/reload-plugins` (Claude Code) or restart the IDE

## Contributing

When adding new features or validation rules:

1. Update the `agent-plugin-maintenance` skill documentation
2. Update this README
3. Run validation on all existing plugins to ensure compatibility
4. Update `plugin-testing/validate_plugin.py` if adding new validation rules
