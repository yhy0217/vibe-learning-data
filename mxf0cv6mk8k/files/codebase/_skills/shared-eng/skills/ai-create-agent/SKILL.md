---
name: ai-create-agent
description:
  Create a new Faire agent profile YAML from scratch. Use when asked to
  build an agent, create an agent, write an agent profile, scaffold a new
  agent, automate a repeatable task as an agent, or design a DAG workflow.
  Also use when the user shares a task description and asks whether it is
  a good agent candidate. For wiring or triggering an existing profile,
  use ai-wire-agent instead.
metadata:
  id: a9cb0a03-cd07-4e26-93e6-49fac8dcc9e4
  version: 2
  product_area: AI_TOOLS
---

# Create Agent Profile

A guide for creating agent profiles for the ai-executor framework.

## Before You Start

Confirm the task is a good agent candidate. Must meet **ALL**:

- **Repeatable**: Will be done more than once
- **Consistent**: Steps are similar each time
- **Automatable**: Can be done via MCP tools
- **Well-scoped**: Clear inputs, outputs, success criteria
- **Worth it**: Saves meaningful time vs manual

**Stop if ANY apply:**

- One-off task
- Simple 1-2 MCP calls
- Highly variable each time
- Needs human judgment throughout
- Required MCP tools don't exist

**When asked to evaluate a task rather than build it** (including "is this a
good agent candidate?"), or when a stop condition above applies, respond
with this instead of a YAML profile:

- **Verdict**: Good candidate / Not a good candidate
- **Reason**: which criteria it meets or fails, naming the specific
  condition(s) from the two lists above
- **Recommendation**: proceed with authoring, or what would need to change
  (e.g. "this is a one-off today, but if you expect to repeat it weekly,
  revisit")

Then stop unless the user asks you to proceed with creation anyway.

---

## Template

```yaml
name: <descriptive name>
description: <what it does, when to use it>
author: <developer>@faire.com
tags: [<categorization tags>]

input_schema:
  type: object
  properties:
    <param>:
      type: string
      description: "<description>"
  required: [<required params>]

defaults:
  system_prompt: <agent identity and responsibilities>
  model: sonnet
  permission_mode: acceptEdits
  parallel: true
  enabled_mcps:
    - <server:tool_name>

operations:
  operation_id:
    description: <what this operation does>
    prompt: <instructions using {{ variables }}>
    depends_on: [previous_op]
    when: condition
    outputs:
      field_name:
        type: string|integer|list|boolean|object
        description: What this output contains
```

---

## Reference

**Agent profile JSON Schema**:
<https://pr-bot.faire.team/external/github/text/shared-eng/faire-agent/schema/agent-profiles.schema.json>
— canonical schema for agent YAML structure and validation.

### Required Fields

- `name`, `description`, `author` (faire.com email), `defaults.system_prompt`, `operations`

### Optional Fields

- `tags`, `input_schema`, `delegates`, `web_enabled`, `working_dir`

### Models

| Model    | Use Case           |
| -------- | ------------------ |
| `sonnet` | Balanced (default) |
| `opus`   | Most capable       |
| `haiku`  | Fast, simple tasks |

### Permission Modes

| Mode                | Description                                        |
| ------------------- | -------------------------------------------------- |
| `acceptEdits`       | Auto-accept edits — use this (see caveat below)    |
| `default`           | Interactive approval                               |
| `bypassPermissions` | Full autonomy                                      |
| `plan`              | **Unusable** — blocks the op's own read-only tools |

### Common MCP Servers

```text
jira: fetch_jira_issue, search_jira_issues, create_jira_issue
github-remote: search_github_code, fetch_github_pull_request, fetch_github_file_contents
datadog: get_datadog_logs, get_datadog_monitor_search
slack: fetch_slack_thread, send_slack_message
buildkite: get_buildkite_logs, get_buildkite_check_statuses
```

---

## Jinja2 Templating

```yaml
# Variables
{{ variable }}
{{ var | default("fallback") }}

# Conditionals
{% if condition %}...{% endif %}

# Built-in variables
{{ working_dir }}  # Current directory
{{ date }}         # Current date
{{ datetime }}     # Current datetime
{{ user }}         # Current user
```

---

## DAG Features

### Dependencies

```yaml
depends_on: [op_a, op_b]   # Wait for both
depends_on: [op_a?]        # Optional: continue even if op_a skipped/failed
```

### Conditional Execution

```yaml
when: discover.count|int > 0   # Run only if condition true
when: mode == 'advanced'       # String comparison
when: enable_feature           # Boolean check
```

### Loops

```yaml
for:
  var: file # Loop variable name
  items: validate_files.valid_files # Expression yielding a list
prompt: Process {{ file }}, iteration {{ loop_index }}
```

**Loop results:**

- `{{ op.iterations }}` — List of iteration results
- `{{ op.successful }}` — Count of successful iterations
- `{{ op.failed }}` — Count of failed iterations

### Structured Outputs

```yaml
outputs:
  total_issues:
    type: integer
    description: Number of issues found
  categories:
    type: list
    description: List of categories
```

Access in later operations: `{{ analyze.total_issues }}`

### Execution Modes

```yaml
parallel: true   # Operations run concurrently when dependencies allow
parallel: false  # Sequential (default), implicit depends_on previous op
```

### Error Handling

```yaml
on_error: continue # Don't stop workflow (default: stop)
retry_count: 2 # Retry on failure
```

### Per-Operation Overrides

```yaml
operation_id:
  model: opus
  permission_mode: acceptEdits
  enabled_mcps: [github-remote:fetch_github_pull_request]
  timeout_ms: 300000
```

### Do not use `permission_mode: plan`

In ai-executor, `plan` blocks the operation's own MCP calls — including read-only ones — so a
qualification or analysis step cannot fetch the data it exists to read. It fails quietly: the
operation reports a skip or an empty result, every downstream `when:` gate evaluates false, and the
workflow reports success having done nothing. `impression_validator_jira`, `jira_triage`, and
`jira_resolution_embedding` were all broken this way (`fetch_blocked_plan_mode` in
`service:faire-bot-executor`).

Scope a read-only operation with its `enabled_mcps` allow-list instead — list only the read tools it
needs and it cannot write, which is what `plan` was there for. Use `acceptEdits` everywhere.

### `defaults.enabled_mcps` must be the union of every tool used

Operation-level `enabled_mcps` **narrow** the profile allow-list; they cannot widen it. List every
tool any operation needs in `defaults.enabled_mcps`, then restrict per operation. `enabled_mcps: []`
in `defaults` leaves every operation with no tools at all, and the run fails without a useful error.

### Template Variables

```yaml
{{ input_name }}              # User input
{{ operation_id.field }}      # Extracted output
{{ operation_id.success }}    # Whether it succeeded
{{ operation_id.skipped }}    # Whether it was skipped
{{ item }}, {{ loop_index }}  # Loop variables
```

---

## Example

```yaml
name: Code Analyzer
description: Analyzes code files with parallel analysis phases
author: dev@faire.com
tags: [code-analysis, quality]

input_schema:
  type: object
  properties:
    directory:
      type: string
      description: Directory to analyze
    max_files:
      type: integer
      default: 10
  required: [directory]

defaults:
  system_prompt: You analyze the code in the given directory and report concrete issues, each with a file:line reference.
  model: sonnet
  permission_mode: acceptEdits
  parallel: true

operations:
  discover:
    description: Find files to analyze
    prompt: Find up to {{ max_files }} files in {{ directory }}
    outputs:
      files:
        type: list
      count:
        type: integer

  analyze_complexity:
    depends_on: [discover]
    when: discover.count|int > 0
    prompt: Analyze complexity of {{ discover.files }}
    outputs:
      score:
        type: integer

  find_todos:
    depends_on: [discover]
    when: discover.count|int > 0
    prompt: Search for TODO/FIXME comments
    outputs:
      todo_count:
        type: integer

  generate_report:
    depends_on: [analyze_complexity?, find_todos?]
    prompt: |
      Generate report for {{ directory }}.
      {% if analyze_complexity and not analyze_complexity.skipped %}
      Complexity: {{ analyze_complexity.score }}
      {% endif %}
      {% if find_todos and not find_todos.skipped %}
      TODOs: {{ find_todos.todo_count }}
      {% endif %}
```

---

## Best Practices

- **Single purpose**: 1-5 operations typical
- **Idempotent**: Safe to run multiple times
- **Least privilege**: scope read-only steps with a minimal `enabled_mcps` allow-list,
  not `permission_mode: plan` — `plan` blocks the operation's own tools
- **Concise**: Agents consumed by AI, avoid verbose prose
- **Complete MCP allow-list**: Agent profiles use an allow-list model — every MCP
  the agent needs must be explicitly listed. Omitting an MCP means the agent
  silently lacks that capability at runtime. Don't forget read-only MCPs (e.g.,
  Slack) needed for context gathering, not just write MCPs.
- **Follow existing patterns**: Before creating a new agent profile, read other
  profiles in the same repo and mirror their structure and conventions.
- **Verify runtime accessibility**: Confirm the profile's package is listed in
  the invoking package's `depends_on` in `agent-packages/analyze.pkg.yaml` —
  a package that isn't declared as a dependency never loads, with no error.
  (To actually register a new package, see the `ai-wire-agent` skill.)
- **Verify cross-repo MCP support**: When an agent references an MCP
  operation, confirm the operation name matches exactly before adding it to
  `enabled_mcps` — don't assume it from the operation's name alone. There's
  no single fixed manifest path across servers (implementations differ by
  server), so use `github-remote:search_github_code` to search the target
  repo's source for the operation name, then
  `github-remote:fetch_github_file_contents` to read the matching
  definition and confirm the exact name.
- **Explicit over implicit**: Prefer explicit parameter checks over inferring
  behavior from argument count or implicit state. If a condition needs to be
  checked, check it explicitly.
- **Filter inside operations, not triggers**: Prefer workflows that always
  trigger and encode filter conditions in operation `when` blocks or
  prompts, rather than in the trigger definition. This keeps triggers
  simple and makes filtering logic explicit and testable.

---

## Recommendations for Better Agents

Use these patterns to make agents more maintainable, reviewable, and reliable.

### Description and discoverability

- **Lead with “Use this agent to…”** so routers and users know when to invoke it.
- **Include concrete examples** in a consistent format: **User** (sample request),
  **Assistant** (how the agent should respond), **Commentary** (why this agent is
  the right choice). Example:
  - **User**: Triage FD-12345 and assign the right pod.
  - **Assistant**: Fetches the ticket, analyzes it, updates assignment and labels.
  - **Commentary**: Use for Jira tickets that need triage; not for creating new issues.
- **Keep scope clear**: what’s in scope, what’s not, and any important caveats.

### Input schema

- **Common optional flags** to consider:
  - `dry_run` (default `false`): run analysis without writing changes; essential
    for write-heavy agents. Not a framework built-in—authors must implement it
    in the agent so that when true, no write operations are performed. This
    doesn't conflict with keeping the system prompt short (below): put a
    single brief line in the system prompt for role-level context (e.g.
    `{% if dry_run %}No writes will be performed.{% endif %}`), and put the
    full guard on the actual write call in that write-operation's own prompt
    (`{% if dry_run %}DRY RUN — do not call any write tools.{% endif %}`).
    Don't duplicate the full guard in the system prompt.
  - `debug` (default `false`): write analysis artifacts to `.scratchpad/` for audit and debugging.
  - `force_run` (default `false`): when true, ignore skip conditions (e.g.
    "already processed", "not relevant") and run the workflow anyway; useful
    for re-runs or testing.
- **Descriptions**: One line per parameter explaining format (e.g. ticket key
  format) and when to use it.

### System prompt

- **Keep it small**: Put role and high-level rules in the system prompt; put
  investigation strategy, methodology, and step-by-step logic in **operation
  prompts**. A large system prompt pollutes every operation’s context and
  forces the model to filter, reducing focus and wasting tokens.
- **Role and responsibilities**: State who the agent is and what it’s
  responsible for in one short block.
- **Conditional behavior**: Use Jinja so behavior adapts to inputs, e.g.:
  - `{% if dry_run %}… no changes will be written …{% endif %}`
  - `{% if context %}… provided context …{% endif %}`
  - `{% if debug %}… write artifacts to .scratchpad/…{% endif %}`
- **Output format**: Require a single format (e.g. “All human-readable output
  must be in markdown”).
- **Numbered best practices**: 3–6 short, actionable rules (evidence-based,
  document reasoning, use MCP tools, etc.).

### Operations and DAG

- **Validate or gate first**: Use an initial operation (e.g. `validate_state`) to
  check eligibility, skip conditions, or idempotency (e.g. “already triaged”)
  before heavier work. Set outputs like `should_skip_triage` / `skip_reason` for
  downstream `when` conditions.
- **Use `when` for conditionals**: Add `when: "{{ check_relevance.is_relevant == True }}"`
  (or similar) so the engine skips operations declaratively. Do **not** put
  “PREREQUISITE: only run if …” in the operation prompt—that mixes
  execution logic with task instructions and is redundant when `when` is used.
- **Short operation names**: Prefer concise IDs (e.g. `analyze_ticket`,
  `synthesize_rca`) over long names. Shorter names are easier to reference in
  `depends_on`, `when`, and template variables.
- **Explicit `when` conditions**: Base later operations on prior outputs, e.g.
  `when: (force_run | default(false)) or validate_state.should_skip_triage ==
false`, so the DAG is predictable and testable.
- **Per-operation `enabled_mcps`**: Restrict tools per step (e.g. validation only
  needs fetch/update; analysis adds search). Avoid granting every tool to every
  operation.
- **Model and permission overrides**: Use a cheaper/faster model (e.g. `haiku`)
  for simple validation; use `acceptEdits` only where the step must perform
  writes.

### Structured outputs and handoffs

- **Prefer `outputs` over writing to files**: Use the `outputs` block so the
  engine returns structured JSON; avoid “write to `.scratchpad/…/foo.yaml`”
  as the primary handoff. Outputs add determinism and make
  delegation/aggregation easier.
- **Declare `outputs`**: For each operation, define `outputs` with `type` and
  `description` so downstream steps and conditions can rely on typed data.
- **Structured data in prompts**: When the model must produce data for the next
  step, give a concrete schema in the prompt (e.g. JSON or YAML block) and
  reference it in the next operation via `{{ previous_op.field_name }}` or
  `{{ previous_op.field | tojson }}`.
- **Defaults for optional outputs**: In later steps, use
  `{{ previous_op.field | default('fallback') }}` or `| default(false)` so missing
  or skipped steps don’t break Jinja.
- **Avoid nested `outputs` typos**: Keep the `outputs` block flat (no accidental
  `outputs.outputs` or wrong nesting); the schema is a single level of named
  fields.

### Safety and idempotency

- **Dry run**: For any agent that updates Jira, code, or other systems, support
  `dry_run`. Implementing it means: (1) declaring the input flag, (2) stating
  in prompts that no writes occur when it’s true. Implement via Jinja
  conditionals (e.g. jira_triage agent).
- **Skip conditions**: Document and implement skip logic (e.g. “already
  processed”, “unsupported type”) and expose it as outputs so the
  DAG can short-circuit.
- **Concurrency guards**: If the agent can be triggered concurrently (e.g.
  daemon), use labels or status (e.g. “auto-triaging”) to avoid
  double-processing; document this in the first operation’s prompt.

### Debug and audit

- **Optional debug artifacts**: When `debug` is true, write analysis to a
  dedicated directory (e.g. `.scratchpad/<agent-name>-<id>/`) with timestamped
  YAML or markdown. Include reasoning, evidence, and source references so humans
  can verify behavior without re-running the model.
- **Stable paths**: Use input identifiers in paths (e.g.
  `jira-triage-{{ ticket_key }}`) so artifacts are easy to find and don’t
  overwrite each other.

For human PR reviewers, see
**[references/review-checklist.md](references/review-checklist.md)** — a
checkbox recap of the rules above, not additional guidance. This file is
for human reviewers only — do not apply it when authoring a profile.

## File Location

Location depends on whether the agent is repo-specific or shared:

- **Repo-specific** (only meaningful inside one codebase, e.g. an
  android-only agent) — lives inside that other repo:
  ```text
  <repo>/.agent-profiles/agents/<agent_name>.yaml
  ```
- **Shared/generic** (useful across teams) — lives here, as a flat file
  directly inside the relevant domain directory, **not** nested under
  `.agent-profiles/agents/`:
  ```text
  faire-agentic-workflows/<domain>/<agent_name>.yaml
  ```
  Use an existing domain if your agent fits one (`pr-ops`, `it-support`,
  `issues`, `posthog-ops`, ...) or create a new one.

If you're unsure which applies, see the **`ai-wire-agent`** skill's
shared-vs-repo-specific decision guidance — it also affects package
registration and how the agent can be triggered.

Use `snake_case` for filenames. The filename must match the agent's identifier
(e.g., `address_github_comments.yaml` for the `address_github_comments` agent).

Once the YAML is written, use the **`ai-wire-agent`** skill to register,
trigger, and test it.
