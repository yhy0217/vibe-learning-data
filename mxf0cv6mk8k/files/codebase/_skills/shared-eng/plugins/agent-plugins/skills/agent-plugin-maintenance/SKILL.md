---
name: agent-plugin-maintenance
description: >
  Guidelines for maintaining and updating Claude Code and Cursor plugins. Use this skill when
  creating new plugins, updating existing plugins, setting up plugin mirroring between Claude
  Code and Cursor marketplaces, or reviewing plugin-related code changes.
metadata:
  product_area: AI_TOOLS
  id: d84f146a-4cfe-47bb-bfd8-64b7df506fba
  version: 1
  default_install: true
---

# Agent Plugin Maintenance — Claude Code & Cursor Plugin Mirroring

This skill provides guidance for maintaining and updating Claude Code and Cursor plugins, including the plugin mirroring setup used in the shared-eng repository.

## When to Use This Skill

Use this skill when:

- Creating a new plugin for Claude Code and/or Cursor
- Updating an existing plugin's structure or metadata
- Setting up plugin mirroring between Claude Code and Cursor marketplaces
- Reviewing plugin-related code changes
- Validating plugin structure and configuration

## Plugin Structure Overview

Each plugin in the `plugins/` directory follows this structure:

```text
plugins/<plugin-name>/
├── .claude-plugin/
│   └── plugin.json           # Claude Code plugin manifest
├── .cursor-plugin/
│   └── plugin.json           # Cursor plugin manifest
├── .codex-plugin/            # (optional) OpenAI Codex plugin manifest
│   └── plugin.json
├── skills/
│   ├── <skill-name>/
│   │   ├── SKILL.md         # Skill instructions
│   │   ├── scripts/         # (optional) Skill scripts
│   │   ├── references/      # (optional) Reference materials
│   │   └── templates/       # (optional) Templates
│   └── ...
├── agents/                   # (optional) Subagent definitions
├── hooks/                    # (optional) Plugin hooks
├── README.md                 # Plugin documentation
├── AGENTS.md                 # (optional) Agent context for this plugin
└── CLAUDE.md                 # (optional) Claude Code-specific context
```

## Plugin Manifest Files

### Claude Code: `.claude-plugin/plugin.json`

Minimal manifest for Claude Code marketplace:

```json
{
  "name": "plugin-name",
  "description": "Brief description of what the plugin does",
  "author": {
    "name": "Faire Engineering"
  },
  "repository": "https://github.com/Faire/shared-eng",
  "keywords": ["keyword1", "keyword2", "keyword3"]
}
```

### Cursor: `.cursor-plugin/plugin.json`

Extended manifest for Cursor marketplace (includes additional fields):

```json
{
  "name": "plugin-name",
  "description": "Brief description of what the plugin does",
  "author": {
    "name": "Faire Engineering"
  },
  "repository": "https://github.com/Faire/shared-eng",
  "keywords": ["keyword1", "keyword2", "keyword3"],
  "category": "workflow",
  "tags": ["tag1", "tag2", "tag3"],
  "skills": "./skills/"
}
```

**Required:** `version` (semver). CI gates merge when plugin source changes — version must be bumped.

**Key differences:**

- Cursor requires `category`, `tags`, and `skills` fields
- `skills` should point to `"./skills/"` if the plugin contains skills
- `category` options: `"workflow"`, `"tools"`, `"language"`, `"testing"`, `"documentation"`
- `tags` are searchable metadata, `keywords` are for discovery

### OpenAI Codex: `.codex-plugin/plugin.json`

For plugins listed in the repo Codex marketplace (`.agents/plugins/marketplace.json`), add a manifest at `plugins/<name>/.codex-plugin/plugin.json`. Minimal shape matches [Codex plugin docs](https://developers.openai.com/codex/plugins/build/): `name`, `version`, `description`, `skills` (e.g. `"./skills/"`), plus `author`, `repository`, and `keywords` as needed.

Keep `version` identical to `.claude-plugin/plugin.json` and `.cursor-plugin/plugin.json` when all three exist. CI enforces parity.

**Repo marketplace.** Codex reads `$REPO_ROOT/.agents/plugins/marketplace.json`. Each entry uses a local source object, for example:

```json
"source": { "source": "local", "path": "./plugins/my-plugin" }
```

with `policy.installation`, `policy.authentication`, and `category` on each plugin row. `validate_marketplace.py` validates this file when present.

## Setting Up Plugin Mirroring (First Time)

### Step 1: Create the Plugin Directory Structure

```bash
# From the shared-eng repository root
mkdir -p plugins/<plugin-name>/.claude-plugin
mkdir -p plugins/<plugin-name>/.cursor-plugin
mkdir -p plugins/<plugin-name>/skills
```

If the plugin is also distributed for Codex, add `plugins/<plugin-name>/.codex-plugin/plugin.json` and list it under `.agents/plugins/marketplace.json`.

### Step 2: Create Plugin Manifests

Create `.claude-plugin/plugin.json` and `.cursor-plugin/plugin.json` using the templates above. If shipping Codex, add `.codex-plugin/plugin.json`. Ensure:

- **Same `name`**: All manifest files must use the same plugin name
- **Same `version`**: Keep versions in sync across every manifest that exists (Claude, Cursor, Codex)
- **Consistent `description`**: Use the same description text
- **Cursor extras**: Add `category`, `tags`, and `skills` to the Cursor manifest

### Step 3: Add Skills

Each skill should have its own directory under `skills/` with at minimum a `SKILL.md` file:

```bash
mkdir -p plugins/<plugin-name>/skills/<skill-name>
touch plugins/<plugin-name>/skills/<skill-name>/SKILL.md
```

### Step 4: Create Plugin README

Document your plugin in `plugins/<plugin-name>/README.md`. Include:

- What the plugin does
- Available skills and how to use them
- Installation instructions for both Claude Code and Cursor
- Quick start examples
- Directory structure explanation

### Step 5: Validate the Plugin

Run the validation tool to ensure your plugin structure is correct:

```bash
cd plugin-testing
uv run python validate_plugin.py --repo-root .. plugins/<plugin-name>
```

### Step 6: Commit and Merge

Once validation passes, commit your changes and create a PR. After merging to `main`, the plugin will be automatically available in both Claude Code and Cursor marketplaces, as they read directly from the shared-eng repository.

## Maintaining Existing Plugins

### Updating Plugin Metadata

When updating plugin metadata (name, description, version, keywords):

1. **Update both manifests**: Edit both `.claude-plugin/plugin.json` and `.cursor-plugin/plugin.json`
2. **Keep versions in sync**: Increment `version` in both files identically
3. **Validate**: Run `plugin-testing/validate_plugin.py` to verify structure
4. **Document changes**: Update the plugin's README.md if user-facing changes were made

### Plugin Version Management (Algorithm)

**When to bump.** When editing any plugin file under `plugins/<name>/` except plugin-only context files like `AGENTS.md` / `CLAUDE.md`. Do not bump when using the plugin for its output (for example, creating specs with SDD).

| Change type           | Bump      | Why                                                 |
| --------------------- | --------- | --------------------------------------------------- |
| New skill/agent/hooks | **minor** | Additive; existing workflows keep working           |
| Edit, bug fix         | **patch** | Backwards-compatible fix or improvement             |
| Remove/rename         | **major** | Breaking; users depending on removed item will fail |

**Always update** `.claude-plugin/plugin.json` and `.cursor-plugin/plugin.json` identically. If the plugin has `.codex-plugin/plugin.json`, bump that `version` to the same value as well.

For plugins that are distributed via the root Claude/Cursor marketplace manifests, when bumping a plugin version, you MUST also update the version for that plugin in:

- `.cursor-plugin/marketplace.json`
- `.claude-plugin/marketplace.json`

The Claude/Cursor marketplace `version` must always match the plugin manifest version. CI will block the PR if they differ. Internal-only plugins that are not listed in the marketplace manifests are excluded from this check.

Codex uses `.agents/plugins/marketplace.json` (different schema); the authoritative semver for Codex is still the plugin’s `.codex-plugin/plugin.json`, which must match the Claude manifest when present.

### CI Version Gate (All Plugins)

Workflow: `.github/workflows/check-plugin-version.yml`. **Gate** — blocks merge unless version is bumped. Uses discovery job + matrix (one check per changed plugin, like validate-skills).

**Algorithm:**

1. **PR** with plugin changes under `plugins/<name>/` other than `AGENTS.md` / `CLAUDE.md` → workflow runs.
2. **Check**: For each changed plugin, version in both manifests must be **increased** (base vs head). Same or decreased → fail.
3. **No push** — author updates version locally. CI only validates.

**Fail cases:** Plugin source changed but `plugin.json` not updated; version unchanged; version decreased; manifests out of sync.

### Adding New Skills

To add a new skill to an existing plugin:

```bash
# Create skill directory
mkdir -p plugins/<plugin-name>/skills/<new-skill-name>

# Create SKILL.md
touch plugins/<plugin-name>/skills/<new-skill-name>/SKILL.md
```

Write the skill documentation following the [Agent Skills](https://agentskills.io) format. Include:

- Clear description of when to use the skill
- Step-by-step instructions
- Examples
- Any required scripts, references, or templates

### Removing Skills

To deprecate or remove a skill:

1. **Remove the skill directory**: Delete `plugins/<plugin-name>/skills/<skill-name>/`
2. **Remove any symlinks**: Check `.agents/skills/` and remove any symlinks to the deleted skill
3. **Update plugin README**: Document the removal and any migration path
4. **Increment version**: Bump the version number in both plugin.json files

### Syncing Skills Across Repositories

When you want to use a plugin's skills in another repository, install the plugin via the marketplace:

**Claude Code:**

`/plugin marketplace add` accepts either HTTPS/token auth or SSH — use the form that matches your Git credentials:

```bash
/plugin marketplace add faire/shared-eng
# or: /plugin marketplace add git@github.com:Faire/shared-eng.git
/plugin install <plugin-name>@faire-shared-eng
/reload-plugins
```

**Cursor:**

```bash
/add-plugin <plugin-name>
```

## Validation and Testing

### Running Plugin Validation

Always validate your plugin structure before committing:

```bash
cd plugin-testing
uv sync  # Ensure dependencies are installed
uv run python validate_plugin.py --repo-root .. plugins/<plugin-name>
```

The validator checks:

- Both `.claude-plugin/plugin.json` and `.cursor-plugin/plugin.json` exist
- Required fields are present in both manifests
- Names and versions match across manifests
- Skills directory structure is correct
- All referenced skills have a SKILL.md file

### Testing Plugin Installation

**Test in Claude Code:**

```bash
# From inside a test repository
/plugin marketplace add faire/shared-eng
# or: /plugin marketplace add git@github.com:Faire/shared-eng.git
/plugin install <plugin-name>@faire-shared-eng
/reload-plugins

# Verify skills are loaded
/<plugin-name>:tab  # Should show available skills
```

**Test in Cursor:**

```bash
# From inside a test repository
/add-plugin <plugin-name>

# Verify skills are loaded
/<plugin-name>:tab  # Should show available skills
```

## Best Practices

### Plugin Manifest Best Practices

1. **Use semantic versioning**: `MAJOR.MINOR.PATCH` (e.g., `1.0.0`)
2. **Descriptive keywords**: Include 3-5 relevant, searchable keywords
3. **Clear descriptions**: Write concise, actionable descriptions (under 200 chars)
4. **Consistent naming**: Use kebab-case for plugin names (e.g., `agent-plugins`, `pr-review`)
5. **Keep manifests in sync**: Update Claude and Cursor manifests together; include `.codex-plugin/plugin.json` when the plugin ships on Codex

### Skill Organization Best Practices

1. **One skill, one responsibility**: Each skill should have a focused purpose
2. **Clear naming**: Use descriptive, action-oriented names (e.g., `plugin-maintenance`, `spec-init`)
3. **Comprehensive documentation**: Include examples, when-to-use guidance, and edge cases
4. **Bundle related resources**: Keep scripts, templates, and references with their skills
5. **Use relative paths**: Reference bundled resources using `${CLAUDE_SKILL_DIR}/...`

### Mirroring Best Practices

1. **Always update both**: When modifying a plugin, update `.claude-plugin/` and `.cursor-plugin/` (and `.codex-plugin/` if present)
2. **Test on both platforms**: Verify installation and skill loading on Claude Code and Cursor (and Codex if applicable)
3. **Version bump on any change**: Increment version numbers for any user-facing changes
4. **Document platform differences**: If a skill behaves differently on Claude vs Cursor, document it

### Code Review Checklist

When reviewing plugin-related changes:

- [ ] `.claude-plugin/plugin.json` and `.cursor-plugin/plugin.json` are updated (and `.codex-plugin/plugin.json` if the plugin lists Codex)
- [ ] Version numbers match across all present manifests (Claude, Cursor, Codex)
- [ ] For marketplace-distributed plugins, matching entry versions are updated in `.cursor-plugin/marketplace.json` and `.claude-plugin/marketplace.json`
- [ ] If Codex is used: `.agents/plugins/marketplace.json` entry paths and plugin `.codex-plugin/plugin.json` are consistent
- [ ] Plugin name and description are identical across manifest files
- [ ] Cursor manifest includes `category`, `tags`, and `skills` fields
- [ ] All new skills have a `SKILL.md` file
- [ ] Skills follow the [Agent Skills](https://agentskills.io) format
- [ ] README.md is updated with any new skills or changes
- [ ] Plugin validation passes: `cd plugin-testing && uv run python validate_plugin.py --repo-root .. plugins/<name>`
- [ ] No hardcoded paths (use `${CLAUDE_SKILL_DIR}` for bundled resources)
- [ ] Changes are tested on both Claude Code and Cursor (if applicable)
- [ ] Version bumped in every plugin manifest when plugin source changes (CI gate blocks merge otherwise)

## External References

### Official Documentation

- **Claude Code Plugins**: [https://docs.anthropic.com/en/docs/build-with-claude/claude-for-vscode/plugins](https://docs.anthropic.com/en/docs/build-with-claude/claude-for-vscode/plugins)
- **Cursor Plugins**: [https://docs.cursor.com/context/plugins](https://docs.cursor.com/context/plugins)
- **Codex plugins / marketplace**: [https://developers.openai.com/codex/plugins/build/](https://developers.openai.com/codex/plugins/build/)
- **Cursor Plugin Marketplace**: [https://cursor.com/marketplace](https://cursor.com/marketplace)
- **Agent Skills Spec**: [https://agentskills.io](https://agentskills.io)

### Internal Resources

- **Plugins Directory**: `plugins/` — Browse existing plugins for examples
- **Plugin Validation Tool**: `plugin-testing/validate_plugin.py`
- **Skills Guide**: `docs/skills-guide.md`
- **Main README**: `README.md`

### Example Plugins

Study these existing plugins for reference:

- **SDD Plugin**: `plugins/sdd/` — Complex plugin with multiple skills, scripts, templates
- **PR Review Plugin**: `plugins/pr-review/` — Simpler plugin with focused workflow skills

## Troubleshooting

### "Plugin not found" in marketplace

- Verify both `.claude-plugin/plugin.json` and `.cursor-plugin/plugin.json` exist
- Check that the repository is correctly specified in the manifest
- Ensure the plugin has been published to the respective marketplace

### "Skills not loading" after installation

- Verify `skills` field in `.cursor-plugin/plugin.json` points to `"./skills/"`
- Check that each skill directory contains a `SKILL.md` file
- Try `/reload-plugins` (Claude Code) or restart Cursor

### "Validation failed"

Run the validator with verbose output:

```bash
cd plugin-testing
uv run python validate_plugin.py --repo-root .. plugins/<plugin-name>
```

Common issues:

- Missing required fields in plugin.json
- Name/version mismatch between Claude and Cursor manifests
- Missing SKILL.md files
- Invalid JSON syntax

### "Symlink broken" in .agents/skills/

Check the symlink target:

```bash
ls -la .agents/skills/<skill-name>
```

Recreate if needed:

```bash
rm .agents/skills/<skill-name>
ln -s ../../plugins/<plugin-name>/skills/<skill-name> .agents/skills/<skill-name>
```

## Quick Reference

### Create New Plugin

```bash
mkdir -p plugins/<name>/.{claude,cursor}-plugin plugins/<name>/skills
# Create plugin.json files, skills, README
cd plugin-testing && uv run python validate_plugin.py --repo-root .. plugins/<name>
```

### Update Plugin Version

```bash
# Edit both plugin.json files, increment version
cd plugin-testing && uv run python validate_plugin.py --repo-root .. plugins/<name>
```

**All plugins**: CI gates merge — version must be bumped when source changes. Author updates locally.

### Add Always-Applied Skill

```bash
ln -s ../../plugins/<plugin>/skills/<skill> .agents/skills/<skill>
ls -la .agents/skills/  # Verify
```

### Validate All Plugins

```bash
cd plugin-testing
uv run python validate_plugin.py --repo-root .. plugins/sdd plugins/pr-review plugins/agent-plugins
```
