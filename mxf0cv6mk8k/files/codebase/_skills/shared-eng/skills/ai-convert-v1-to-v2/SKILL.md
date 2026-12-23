---
name: ai-convert-v1-to-v2
description: Convert agent profiles from v1 format (list-based operations) to v2 format (dict-based operations with explicit IDs and dependency support). Use when migrating or updating legacy agent profiles.
metadata:
  product_area: AI_PLATFORM
---

# Convert V1 to V2 Agent Profiles

A guide for converting agent profiles from v1 format (list-based operations) to v2 format (dict-based operations with DAG support).

## When to use

Use this skill when:

- Asked to convert agent profiles from v1 to v2 format
- Migrating legacy agent profiles to modern format
- Batch converting multiple v1 agents in a repository
- Updating old agent YAML files to support parallel execution

## Prerequisites

- `faire-bot` CLI available (in ai-executor or repos with agent profiles)
- Access to `poetry run faire-bot convert-profile` command
- `jq` installed (for the discovery script)
- Git repository (for discovery script to find repo root)

## V1 vs V2 Format Differences

| Feature               | V1 (Legacy)                 | V2 (Modern)                     |
| --------------------- | --------------------------- | ------------------------------- |
| Operations structure  | List (items start with `-`) | Dict (keyed by operation ID)    |
| Execution model       | Sequential only             | DAG-based with parallel support |
| Dependencies          | Implicit (sequential order) | Explicit via `depends_on`       |
| Conditional execution | Not supported               | Via `when` clause               |
| Loops                 | `for_each`/`for_each_as`    | `for` block syntax              |
| Cross-op data flow    | No                          | Yes: `{{ op_id.field }}`        |
| Structured outputs    | Not supported               | Via `outputs` field             |

## Discovery: Finding V1 Agents

Use the bundled discovery script to identify all v1 agent profiles in a repository:

```bash
# From any directory in a git repository
./path/to/scripts/find_v1_agents.sh

# Or specify a directory to scan
./path/to/scripts/find_v1_agents.sh /path/to/repo
```

The script outputs a JSON array of v1 file paths (sorted alphabetically) to stdout, with diagnostic info on stderr.

## Single-File Conversion

To convert a single agent profile:

### 1. Dry run first (recommended)

```bash
poetry run faire-bot convert-profile path/to/agent.yaml --dry-run
```

Review the output to ensure the conversion looks correct.

### 2. Convert in-place

```bash
poetry run faire-bot convert-profile path/to/agent.yaml --in-place --overwrite
```

This overwrites the original file with the v2 format.

### 3. Review the changes

```bash
git diff path/to/agent.yaml
```

The conversion automatically:

- Converts list → dict with generated operation IDs
- Adds `parallel: true` to defaults
- Adds sequential `depends_on` to preserve execution order
- Converts `for_each`/`for_each_as` → `for` block syntax

## Batch Conversion

To convert multiple v1 agents:

### 1. Discover v1 agents

```bash
./scripts/find_v1_agents.sh > v1_agents.json
```

### 2. Convert in batches (5 at a time recommended)

```bash
# Get first 5 files
FILES=$(jq -r '.[:5] | .[]' v1_agents.json)

# Convert each file
for file in $FILES; do
    poetry run faire-bot convert-profile "$file" --in-place --overwrite
done
```

### 3. Check for existing conversion PRs

Before batch converting, check if files are already being converted in open PRs:

```bash
gh pr list --state open --json number,title,files
```

Filter out files already in conversion PRs to avoid conflicts.

## Post-Conversion Improvements

After mechanical conversion, consider these manual improvements:

### 1. Better Operation IDs

Replace generic IDs like `step_1`, `step_2` with descriptive names:

```yaml
# Before
operations:
  step_1:
    description: Fetch data from API

# After
operations:
  fetch_api_data:
    description: Fetch data from API
```

### 2. Add Outputs Schemas

Define structured outputs for operations that produce data:

```yaml
operations:
  analyze_data:
    description: Analyze the dataset
    outputs:
      total_records:
        type: integer
        description: Number of records analyzed
      issues_found:
        type: list
        description: List of issues discovered
```

### 3. Add When Conditions (High Confidence Only)

Only add `when` clauses when the conditional logic is explicit and clear:

```yaml
operations:
  send_notification:
    depends_on: [analyze_data]
    when: analyze_data.issues_found | length > 0
    description: Send notification if issues found
```

**Important:** Don't add speculative `when` conditions. When in doubt, skip this improvement.

### 4. Review Parallel Execution

The conversion adds `parallel: true` by default with sequential `depends_on`. To enable actual parallel execution:

```yaml
defaults:
  parallel: true

operations:
  fetch_data_a:
    description: Fetch dataset A

  fetch_data_b:
    description: Fetch dataset B
    # No depends_on = can run in parallel with fetch_data_a

  merge_data:
    depends_on: [fetch_data_a, fetch_data_b]
    description: Merge both datasets
```

## Conversion Examples

### Simple MCP Wrapper

**Before (V1):**

```yaml
operations:
  - description: Fetch JIRA ticket
    prompt: Use the JIRA MCP tool to fetch {{ ticket_key }}
```

**After (V2):**

```yaml
defaults:
  parallel: true

operations:
  fetch_jira_ticket:
    description: Fetch JIRA ticket
    prompt: Use the JIRA MCP tool to fetch {{ ticket_key }}
```

### Multi-Operation Agent

**Before (V1):**

```yaml
operations:
  - description: Validate input
    prompt: Check if {{ file_path }} exists
  - description: Process file
    prompt: Process the file at {{ file_path }}
  - description: Generate report
    prompt: Create a summary report
```

**After (V2):**

```yaml
defaults:
  parallel: true

operations:
  validate_input:
    description: Validate input
    prompt: Check if {{ file_path }} exists
    outputs:
      is_valid:
        type: boolean

  process_file:
    depends_on: [validate_input]
    when: validate_input.is_valid
    description: Process file
    prompt: Process the file at {{ file_path }}

  generate_report:
    depends_on: [process_file]
    description: Generate report
    prompt: Create a summary report
```

## Conversion Priority Guide

### Phase 1: Simple MCP Wrappers (Low Risk)

Single-operation agents that just wrap MCP tools. These are mechanical conversions with minimal risk.

**Examples:** `slack.yaml`, `datadog.yaml`, `github.yaml`, `jira.yaml`

### Phase 2: Multi-Operation Agents (Medium Risk)

Agents with 2-4 sequential operations. Verify dependency chains are correct.

**Examples:** Agents with sequential workflows, multi-step processing

### Phase 3: Package Sub-Agents (Medium Risk)

Sub-agents in package directories. Verify delegate relationships still work.

**Examples:** Agents in `.agent-profiles/agents/` directories

### Phase 4: Examples & Test Fixtures (Low Risk)

Example files and integration test resources. Update for consistency.

**Examples:** Files in `examples/`, `integration_tests/resources/`

## Safety Guidelines

1. **Always dry-run first**: Use `--dry-run` to preview changes before committing

2. **Review git diff**: Check the diff carefully before committing

3. **Test after conversion**: Run tests to ensure behavior is unchanged

   ```bash
   poetry run pytest  # or appropriate test command
   ```

4. **Commit incrementally**: Convert and commit files in small batches (5-10 at a time)

5. **Avoid overwriting during conflicts**: Check for existing conversion PRs first

6. **Use git to track**: All changes are tracked in git, easy to revert if needed

7. **Preserve behavior**: The conversion is purely structural (list → dict), runtime behavior should be unchanged

## Common Issues

### Operation ID Generation

The converter generates IDs from descriptions using snake_case. Very long descriptions may produce suboptimal IDs. Review and rename if needed.

### Single-Operation Agents

Agents with one operation get a trivial conversion (list → dict with one key). This is correct for format consistency.

### Delegate Relationships

Agents with delegates need careful review. The structural conversion shouldn't affect delegation, but verify the behavior is unchanged.

### Test Fixtures

Converting test fixtures may break tests expecting specific v1 structures. Run integration tests after conversion.

## Further Reading

- [Agent Profiles Specification](https://github.com/Faire/ai-executor/blob/main/AGENT_PROFILES_SPECIFICATION.md)
- [Create Agent Skill](../ai-create-agent/SKILL.md) — Guide for creating agent profiles
- [Faire Agent Skill](../ai-faire-agent/SKILL.md) — Using the faire agent CLI
