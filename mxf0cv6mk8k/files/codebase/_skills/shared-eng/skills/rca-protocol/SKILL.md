---
name: rca-protocol
description: >
  Use when performing an RCA investigation and you need the standard self-selection protocol,
  skip response format, or output contract JSON schema. This skill defines the shared protocol
  that all RCA specialists must follow — read it before producing RCA output to ensure your
  response conforms to the dispatcher's expected shape.
user-invocable: false
metadata:
  id: a1edea1a-9361-4353-b4a7-3c0a0e8e5dc1
  version: 1
  product_area: QUALITY_TOOLING
---

# RCA Protocol

Standard protocol for RCA specialist skills. Domain skills reference this protocol for consistent self-selection and output contract behavior.

## Self-Selection Protocol

Each RCA specialist must assess whether a ticket is relevant before investigating.

1. Read the ticket (Jira issue + comments) and any pre-built `rca_context`.
2. Check for domain-specific relevance signals defined in the specialist skill.
3. If **no signals match**, return the skip response (below) immediately.
4. If **any signal matches**, proceed with the specialist's investigation procedure.

## Skip Response

When a specialist is not relevant, return this exact shape:

```json
{
  "delegate_id": "<specialist_delegate_id>",
  "skipped": true,
  "skip_reason": "<short reason>",
  "classification": {},
  "findings": {},
  "recommendation": {},
  "escalation": {},
  "rca_agent_used": "<skill-name>",
  "rca_agent_type": "specialist"
}
```

## Usage

Specialist skills reference this protocol by name. A typical specialist skill contains:

```markdown
Follow the **rca-protocol** skill for the self-selection protocol and output contract format.
```

The specialist defines its own domain-specific investigation procedure and self-selection criteria, then uses this protocol for the standard output shape and field definitions.

## Source Linking

When referencing external sources (Datadog logs, monitors, dashboards, GitHub PRs, Jira tickets),
embed them as **inline markdown links** in your `most_likely_root_cause` and `supporting_evidence`
text so investigators can follow them directly. For example:

- "HTTP 400 errors observed in [shop-integration-worker logs](https://app.datadoghq.com/logs?query=...)"
- "Introduced in [PR #12345](https://github.com/faire/backend/pull/12345)"

Do not rely on a separate output field for links — inline them in the evidence text itself.

## Investigation Principles

### 1. Self-verification mandate

Execute all verification steps that can be performed with available MCP tools
(Datadog, Jira, code search, Snowflake, Slack) during the investigation. For
example, if the agent identifies "verify whether retailer token X corresponds
to subdomain Y", it **must** query Datadog logs filtered by the retailer token
itself and report the result.

`next_steps` in the output should contain **only** actions that genuinely
require:

- Human access (e.g., asking a retailer to re-authenticate their POS account)
- Production system changes the agent cannot perform (e.g., triggering a
  manual re-sync, deploying a code fix, running a backfill)
- Access to systems the agent has no MCP tools for

### 2. Entity correlation verification

Before attributing log errors to the entity reported in a ticket, **always
verify the match**:

1. If the ticket provides specific entity identifiers (retailer token, brand
   token, order token, subdomain, store ID, etc.), filter logs by those
   identifiers to confirm the errors apply to the reported entity.
2. If log errors reference an entity identifier (e.g., a POS subdomain, a
   merchant ID) but the ticket provides a different identifier (e.g., a
   retailer token), verify the mapping by searching for logs that contain
   both identifiers. Do not assume they match.
3. If the entities don't match, the logs may be unrelated — note the
   discrepancy and search more specifically for the ticket's entity.
4. **Perform these verifications yourself** using MCP tools. Do not suggest
   the reader verifies entity mappings.

A common failure mode is finding errors in a service and attributing them to
the ticket's entity without confirming the match.

### 3. Evidence-based conclusions

- State a root cause only when supported by production evidence (logs + code + ticket context). When evidence is insufficient, lower the `confidence` score and populate `escalation.missing_info` instead of guessing.
- Distinguish external/upstream failures from internal deterministic bugs.
- Distinguish transient issues from persistent defects.

### 4. Standard investigation flow

All specialist skills follow this general flow (with domain-specific phases in between):

1. **Relevance check** — Determine if the ticket matches this specialist (see Self-Selection Protocol above).
2. **Ticket analysis** — Extract entity identifiers, error context, and investigation leads.
3. **Domain-specific investigation** — Analyze code, correlate logs (filtering by entity identifiers per §2), query metrics. Run all verification steps the agent can perform (per §1).
4. **Synthesis** — Produce the Standard RCA output contract with evidence-backed conclusions.

## Standard RCA Output Contract

When a specialist investigates, return this structured JSON. The RCA dispatcher depends on this exact shape.

```json
{
  "delegate_id": "<specialist_delegate_id>",
  "skipped": false,
  "skip_reason": "",
  "classification": {
    "needs_code_change": true,
    "affected_area": "<platform>",
    "issue_type": "<ISSUE_TYPE>",
    "confidence": 0.85
  },
  "findings": {
    "most_likely_root_cause": "Description of the root cause",
    "supporting_evidence": ["Evidence bullet 1", "Evidence bullet 2"],
    "suspected_files": ["path/to/file.kt"]
  },
  "recommendation": {
    "next_steps": ["Steps requiring human access or production changes only"],
    "proposed_fix": "Summary of proposed fix",
    "who_should_own": "Team Name"
  },
  "escalation": {
    "missing_info": [],
    "risks": ["Key risk or uncertainty"]
  },
  "rca_agent_used": "<skill-name>",
  "rca_agent_type": "specialist"
}
```

## Field Reference

| Field                              | Type     | Description                                                     |
| ---------------------------------- | -------- | --------------------------------------------------------------- |
| `delegate_id`                      | string   | Specialist identifier used by the dispatcher for attribution    |
| `skipped`                          | boolean  | `true` if this specialist is not relevant to the ticket         |
| `skip_reason`                      | string   | Why it was skipped (empty if not skipped)                       |
| `classification.needs_code_change` | boolean  | Whether a code change is needed                                 |
| `classification.affected_area`     | string   | Platform or area (e.g., `"android"`, `"ios"`, `"backend"`)      |
| `classification.issue_type`        | string   | Issue category (e.g., `"LATENCY_REGRESSION"`, `"LOCALIZATION"`) |
| `classification.confidence`        | number   | Confidence score 0.0--1.0                                       |
| `findings.most_likely_root_cause`  | string   | Primary hypothesis                                              |
| `findings.supporting_evidence`     | string[] | Evidence bullets (monitor IDs, metrics, observations)           |
| `findings.suspected_files`         | string[] | Suspected files or areas                                        |
| `recommendation.next_steps`        | string[] | Only actions requiring human access or production changes (§1)  |
| `recommendation.proposed_fix`      | string   | Proposed fix summary                                            |
| `recommendation.who_should_own`    | string   | Owning team or individual                                       |
| `escalation.missing_info`          | string[] | Information still needed                                        |
| `escalation.risks`                 | string[] | Key risks or uncertainties                                      |
| `rca_agent_used`                   | string   | Name of the RCA skill that performed the analysis               |
| `rca_agent_type`                   | string   | `"specialist"` or `"generalist"`                                |
