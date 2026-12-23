---
name: faire-agent
description: >
  Execute Faire agent profiles via the `faire agent` CLI for specialized AI workflows.
  Use when user asks to run setting cleanup, test conversion, RCA analysis, validate changes,
  or migrations, or when user mentions "faire agent", "agent profile", or specific profiles
  like setting_cleanup, validate-changes, rca_dispatcher, test_scenario_converter.
disable-model-invocation: true
metadata:
  id: 8a8e50af-dd96-4abb-ad2c-d518e1c43f58
  version: 3
  product_area: SAMURAI
---

# Faire Agent Skill

Execute specialized AI workflows via `faire agent` command.

## Commands

### List available profiles

```bash
faire agent list
```

### Describe a profile (shows required inputs)

```bash
faire agent describe <profile-name>
```

### Run a profile

```bash
faire agent run <profile-name> [--template-var key=value ...]
```

## Workflow

1. **List profiles** to see what's available
2. **Describe profile** to understand required inputs
3. **Run profile** with appropriate template variables

## Examples

```bash
# List all profiles
faire agent list

# Understand what setting_cleanup needs
faire agent describe setting_cleanup

# Run setting cleanup
faire agent run setting_cleanup --template-var setting_name=MY_EXPIRED_SETTING

# Validate uncommitted changes
faire agent run validate-changes

# Run RCA analysis
faire agent run rca_dispatcher \
  --template-var ticket_key=FD-123456 \
  --template-var report_path=.reviews/rca-report.md
```

## Setup

Before running, check that `faire agent` is available:

```bash
faire --version
faire agent --help
```

If `faire agent` is not available:

- **In sandbox environments**: Run `~/crafting-terraform/scripts/setup-faire-cli.sh`
- **In local environments**: Update the faire CLI through the managed software center

## Troubleshooting

### MCP tools not available

If the agent profile output shows "MCP Tools Not Available" or similar errors about missing
MCP tools (Buildkite, Datadog, Slack, etc.):

**In sandbox environments** - Set the `FAIRE_MCP_CONFIG` environment variable:

```bash
export FAIRE_MCP_CONFIG=.agent-profiles/samurai-mcp-config.json
faire agent run <profile-name> [args...]
```

**In local environments** - Set up MCP by running:

```bash
faire mcp install claude
```
