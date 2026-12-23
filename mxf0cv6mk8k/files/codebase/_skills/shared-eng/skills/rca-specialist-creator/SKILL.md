---
name: rca-specialist-creator
description: >
  Create new RCA specialist skills that plug into the automated RCA pipeline. Use this skill when
  someone wants to add a new RCA specialist for a specific ticket type or domain, extend the RCA
  system with a new specialist, create a domain-specific investigation skill, or asks "how do I
  add an RCA specialist for X". Also trigger when the user ends a manual investigation with
  "Create an RCA specialist", "turn this investigation into a specialist", "automate this for
  future tickets", or similar — capture the investigation workflow and encode it as a specialist
  skill. Trigger even if the user just says "I want an RCA agent for Y" or "can we automate RCA
  for Z tickets" — if it involves extending the automated RCA pipeline with domain-specific
  analysis, this skill applies.
metadata:
  id: 4c29b1f4-80f1-4367-8fe8-b77d9b02ed4f
  version: 2
  product_area: QUALITY_TOOLING
---

# RCA Specialist Creator

Create domain-specific RCA specialist skills that plug into the Faire automated RCA system.

Before doing anything else, read the **rca-protocol** skill — every specialist must conform to its self-selection protocol and output contract.

---

## What You're Building

RCA specialists are **SKILL.md files** that live in a repo's `.agents/skills/<name>/` directory. The RCA pipeline invokes all registered specialists in parallel for each triaged ticket. Each specialist:

1. Checks whether the ticket is relevant to its domain (self-selection via **rca-protocol**)
2. If not relevant, returns the skip response — no further work
3. If relevant, runs a multi-phase investigation and produces the standard RCA output contract

The typical specialist skill contains:

- **Relevance criteria** — what signals indicate this ticket belongs to the domain
- **Investigation playbook** — ordered phases with specific tools and queries
- **Output instructions** — produce the JSON shape defined in rca-protocol

---

## Capture Context From a Manual Investigation

Use this when the user already investigated a ticket (e.g. in Claude Code, Cursor, or similar) and wants that workflow encoded as a specialist so the RCA pipeline handles similar tickets automatically in the future.

**Sources** — use what you have, prefer richer context first:

| Source                | When                                                                                                                                                                                          |
| --------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **This conversation** | Default — user says "Create an RCA specialist" at the end of the thread. Mine the conversation for tools used, investigation steps, queries run, dashboards checked, and conclusions reached. |
| **Pasted transcript** | User pastes a summary or export from another session.                                                                                                                                         |
| **File**              | User points to a saved transcript, notes, or markdown file. Read it.                                                                                                                          |
| **Interview only**    | Sparse context — fall back to the full interview in Step 1.                                                                                                                                   |

**What to extract** before proceeding to the interview:

- **Domain**: what category of tickets does this cover?
- **Relevance signals**: keywords, labels, components, error patterns that identify tickets in this domain.
- **Investigation steps**: the ordered sequence the user followed — which tools, what queries, what they looked for at each stage.
- **MCP-to-step mapping**: which MCP tools correspond to each investigation step (see MCP reference below).
- **Patterns discovered**: known bug patterns, common root causes, or heuristics learned during the investigation.
- **Target platform**: which repo/platform will the specialist live in.

Fill gaps with Step 1 questions — only ask for what you couldn't extract.

---

## Step 1: Interview the User

Gather these inputs before writing the skill. Some can be inferred from conversation context or the capture step above — ask only for what's missing.

**Required:**

- **Domain**: What kind of tickets does this specialist handle? (e.g., "data pipeline failures", "checkout abandonment bugs", "iOS push notification issues")
- **Relevance signals**: What makes a ticket belong to this domain?
  - Keywords in ticket title/description (e.g., "latency", "push notification", "WCAG")
  - JIRA labels (e.g., `cuj-latency-regression`, `a11y`, `data-pipeline`)
  - JIRA components or issue types
  - Error patterns in stack traces or logs
- **Target platform/repo**: Where will this specialist live? (`frontend`, `backend`, `ios`, `android`, or other)
- **Investigation phases**: What data sources should this specialist check? Common options:
  - JIRA ticket + comments + linked PRs
  - Datadog logs / metrics / monitors
  - GitHub code search / PR history
  - Slack deployment channels / flag channels
  - Buildkite CI results
  - Platform-specific (e.g., Crashlytics for iOS, RUM dashboards for frontend)
- **MCP tools needed**: Which MCPs map to those data sources (see reference below)
- **Skill name**: Identifier for the specialist (e.g., `frontend-rca-checkout`, `backend-rca-payments`)

**Optional:**

- **Persona**: System prompt role (e.g., "You are a Senior iOS Engineer at Faire...")
- **Domain-specific patterns**: Known bug patterns to look for
- **Team / author**: Who owns this specialist

---

## Step 2: Look Up Existing Specialists and Check for Overlap

Before writing anything, check what already exists and evaluate overlap with the new specialist's domain.

**2a. List existing specialists:**

```bash
ls <repo>/.agents/skills/*rca*/ 2>/dev/null
```

**2b. Read each existing specialist's SKILL.md** — specifically their `description` frontmatter field and `## Relevance Criteria` section. You need to understand what tickets each specialist already claims.

**2c. Assess overlap** — compare the new specialist's proposed domain, relevance signals, and keywords against each existing specialist's relevance criteria. Look for:

- Shared JIRA labels or components
- Overlapping keywords in ticket titles/descriptions
- The same services or error patterns
- Investigation phases that duplicate each other

**2d. If significant overlap is found**, stop and present the user with a clear summary before proceeding:

> **Overlap detected with `<existing-specialist-name>`**
>
> The specialist you want to create covers: `<new domain>`
> The existing specialist covers: `<existing domain>`
>
> They share: `<list the overlapping signals, keywords, or phases>`
>
> **Options:**
>
> 1. **Modify the existing specialist** — extend its relevance criteria and investigation phases to cover the new domain.
> 2. **Create a new specialist** — keep them separate if the investigation workflows are meaningfully different.
> 3. **Replace the existing specialist** — if the new domain fully supersedes it.
>
> Which would you prefer?

Wait for the user's response before continuing. Do not proceed to Step 3 until the user has made a decision.

If overlap is **minor or incidental** (e.g., both specialists check JIRA ticket context as a first phase, but their domains are clearly distinct), proceed without blocking — note the overlap briefly and continue.

---

## Step 3: Write the Specialist SKILL.md

Use the template below, filling in domain-specific content from the interview and/or captured context.

### Template

```markdown
---
name: <name>-rca-<domain>
description: >
  RCA specialist for <domain> issues in <platform/services>. Investigates <ticket types>
  by checking <key data sources>. Follow rca-protocol for self-selection and output contract.
user-invocable: false
metadata:
  id: <generate a UUID v4>
  version: 1
  product_area: <PRODUCT_AREA>
---

# <Domain> RCA Specialist

Specialized investigation skill for <domain> issues. Follows the **rca-protocol** for
self-selection, output format, and investigation principles (self-verification,
entity correlation, evidence-based conclusions).

## Relevance Criteria

This specialist is relevant when the ticket matches **any** of these signals:

**Keywords** (in title or description):

- <keyword 1>
- <keyword 2>

**JIRA labels**: `<label-1>`, `<label-2>`

**Error patterns**:

- <pattern, e.g. "stack trace contains com.faire.payments">

If none of these signals match, return the skip response per rca-protocol.

## Investigation Playbook

Run these phases in order. Follow the **rca-protocol** investigation principles
throughout — in particular the self-verification mandate (§1) and entity
correlation verification (§2).

### Phase 1: Ticket Analysis

1. Fetch the JIRA ticket with `jira:fetch_jira_issue` (includeComments: true, includePullRequests: true)
2. Extract: summary, description, error messages, stack traces, timeline, impact scope
3. Extract entity identifiers (retailer token, brand token, order token, subdomain, store ID, etc.) for use in log correlation
4. Identify investigation leads: keywords, file paths, services, time window

### Phase 2: <Domain-Specific Phase>

<Describe what to check, which MCP tools to use, what queries to run, and
what to look for.>

### Phase 3: <Next Phase>

<Continue with additional investigation phases as needed.>

### Phase N: Synthesis

1. Correlate findings across all phases
2. Identify the most likely root cause with supporting evidence
3. Produce the RCA output contract per **rca-protocol**:
   - `delegate_id`: `<name>-rca-<domain>`
   - All classification, findings, recommendation, and escalation fields
4. Write the markdown RCA report to the provided `report_path`

## Domain Context

<Describe the services, architecture, critical flows, and known failure modes
relevant to this domain. This gives the investigating agent the background
knowledge it needs.>

## Response Format

Follow **rca-protocol** exactly. Return the standard RCA output contract JSON and
write a markdown report to the specified path.
```

### Key principles

- **Relevance first**: The relevance criteria section is critical — a specialist that claims every ticket wastes pipeline time. Make signals specific and concrete.
- **Self-verification (rca-protocol §1)**: Design phases so the agent executes verification steps itself — never defers queryable checks to `next_steps`.
- **Entity correlation (rca-protocol §2)**: Design phases to extract entity IDs early (Phase 1) and use them as log filters throughout.
- **Ordered phases**: Each phase should build on the previous one. Start with ticket context, then correlate with platform-specific data sources.
- **Tool specificity**: Name exact MCP tools and describe what queries to run. Vague instructions like "check logs" produce poor results; "use `datadog:get_datadog_logs` with query `service:<name> status:error` for the incident time window" produces good ones.
- **Domain context matters**: The more specific the domain context section, the better the specialist performs. Include service names, known failure modes, architecture details.

Read `references/investigation-phases.md` for reusable phase patterns covering common data sources.

---

## Step 4: Install the Specialist

Place the skill in the target repo:

```text
<repo>/.agents/skills/<name>-rca-<domain>/
└── SKILL.md
```

The RCA pipeline discovers specialists by convention. Verify the skill is picked up by checking the pipeline's specialist list or running a test invocation.

---

## MCP Tools Reference

| MCP             | Key Tools                                                                                                    | When to use                            |
| --------------- | ------------------------------------------------------------------------------------------------------------ | -------------------------------------- |
| `jira`          | `fetch_jira_issue`, `search_jira_issues`                                                                     | Always — ticket context                |
| `github-remote` | `search_github_code`, `search_github_pull_requests`, `fetch_github_pull_request`                             | Code change correlation                |
| `datadog`       | `get_datadog_logs`, `get_datadog_metrics_search`, `get_datadog_monitor_details`, `search_datadog_dashboards` | Metrics/logs/alerts                    |
| `slack`         | `slack_search`, `fetch_slack_thread`                                                                         | Deployment announcements, flag changes |
| `buildkite`     | `get_build_logs`, `list_builds`                                                                              | CI/CD failures                         |

Restrict each investigation phase to only the MCPs it actually uses (principle of least privilege).

---

## Investigation Phase Patterns

Read `references/investigation-phases.md` for reusable phase templates for:

- Code change correlation (GitHub PRs + Slack deploys)
- Performance metrics analysis (Datadog RUM)
- Feature flag correlation (Slack + GitHub)
- Log analysis (Datadog logs)
- Monitor/alert correlation (Datadog monitors)
