<!-- markdownlint-disable MD034 -->

# Jira adapter — CG Bug Triage

Maps abstract tracker ops to Atlassian MCP tools. Cloud ID / site:
`fairewholesale.atlassian.net`.

**Re-auth:** if Jira calls fail with auth errors, run `mcp_auth` on the
Atlassian MCP server before claiming apply failed.

## Boards & filters

| Resource               | URL / ID                                                                                                            |
| ---------------------- | ------------------------------------------------------------------------------------------------------------------- |
| Needs Triage (primary) | https://fairewholesale.atlassian.net/jira/software/c/projects/FD/boards/394/backlog?customFilter=1192&epics=visible |
| Needs Info             | https://fairewholesale.atlassian.net/jira/software/c/projects/FD/boards/394/backlog?customFilter=1193&epics=visible |
| CG board backlog       | https://fairewholesale.atlassian.net/jira/software/c/projects/FD/boards/318/backlog?view=detail                     |
| Needs Triage filter ID | `1192`                                                                                                              |
| Needs Info filter ID   | `1193`                                                                                                              |
| Board ID               | `394`                                                                                                               |

## JQL

| Query                        | JQL                                                                                                                                                                                                                  |
| ---------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Pod field                    | `"pod[dropdown]" = "Brand Catalog Growth"`                                                                                                                                                                           |
| Needs Triage fallback        | `project = FD AND "pod[dropdown]" = "Brand Catalog Growth" AND resolution = Unresolved AND (labels not in (triaged) OR labels is EMPTY) AND type in (Bug, "Customer Assistance") ORDER BY priority ASC, created ASC` |
| Assignee bugs (per engineer) | `project = "FD" AND "pod[dropdown]" = "Brand Catalog Growth" AND status != Done AND type IN (Bug, "Customer Assistance") AND assignee = currentUser() AND resolution = Unresolved ORDER BY created ASC`              |

Issue key prefix: `FD-`.

### Epic custom fields (Pulse epic hygiene only)

| Field               | ID                  |
| ------------------- | ------------------- |
| Estimated Ship Date | `customfield_10081` |
| Feature Channel     | `customfield_10082` |

## MCP tools

Server: **Atlassian** (`plugin-atlassian-atlassian`).

| Tool                       | Use                                                        |
| -------------------------- | ---------------------------------------------------------- |
| `searchJiraIssuesUsingJql` | List/search issues                                         |
| `getJiraIssue`             | Fetch one issue (include `comment` in fields for comments) |
| `lookupJiraAccountId`      | Resolve email → account ID                                 |
| `editJiraIssue`            | Update assignee, priority, labels, pod, Product Area       |
| `mcp_auth`                 | Re-authenticate when calls fail                            |

**Comment tool:** inspect the Atlassian MCP server schema for a comment-creation tool
(e.g. `addCommentToJiraIssue` or equivalent). Use whichever is available — do not invent
tool names or custom field IDs.

Always pass `cloudId: "fairewholesale.atlassian.net"`.

### Discovering Product Area / pod field IDs

Product Area and `pod[dropdown]` are custom fields. Do **not** hardcode IDs here.

1. `getJiraIssue` on a recent FD ticket that already has Product Area and pod set.
2. Note field keys/IDs from the response (or from the issue edit metadata / schema if exposed).
3. Use those keys in `editJiraIssue` for `apply_redirect`.

## Op mappings

### `list_needs_triage`

```text
searchJiraIssuesUsingJql
  cloudId: fairewholesale.atlassian.net
  jql: <Needs Triage fallback JQL above>
  maxResults: 50
  fields: [summary, status, issuetype, priority, labels, assignee, created]
```

If board filter `1192` isn't readable via API, use the JQL fallback and tell the
engineer the list is approximate.

### `get_issue`

```text
getJiraIssue
  cloudId: fairewholesale.atlassian.net
  issueIdOrKey: <FD-…>
  fields: [summary, description, status, issuetype, priority, labels, assignee, reporter, created, updated, comment]
```

Include Product Area and `pod[dropdown]` field keys once discovered (see above).

### `resolve_ownership`

Research only — no Jira writes.

**Inputs from `get_issue`:**

- `summary`, `description`, `comment` — page/route/API cues
- Current Product Area and `pod[dropdown]` values (when present on the issue)
- Attachments / linked URLs if surfaced in description or comments

**Agent steps** (documented in SKILL.md §2):

1. Extract affected page and root API from ticket text.
2. Resolve ProductArea + pod via code lookup or who-owns-what (see [resources.md](../resources.md)).
3. Return: page, API, ProductArea, target pod enum, **derived Jira pod display name**
   (`jiraNameOverride` when present on the pod enum; else title-case the enum with
   `FAIRE_POD_` stripped per `Pod.friendlyName` in
   `build-logic/faire-product-areas/.../product_area/Pod.kt` — e.g.
   `FAIRE_POD_BRAND_CATALOG_GROWTH` → `"Brand Catalog Growth"`), confidence, evidence.
4. Classify CG-owned vs redirect.

### `resolve_assignee`

```text
lookupJiraAccountId
  cloudId: fairewholesale.atlassian.net
  searchString: <rotation email>
```

Use the returned account ID as the `assignee` field value in `apply_triage`.

### `apply_triage`

1. Fetch current labels via `getJiraIssue` (if not already loaded).
2. Merge `triaged` into existing labels (preserve all others).
3. Update:

```text
editJiraIssue
  cloudId: fairewholesale.atlassian.net
  issueIdOrKey: <FD-…>
  fields:
    assignee: { accountId: <from resolve_assignee> }
    labels: [<existing labels…>, triaged]
    priority: { name: <P0|P1|P2|P3> }   # only if engineer approved a change
```

Verify with `getJiraIssue` after apply.

### `apply_redirect`

After engineer approval only. Do **not** assign CG rotation or add `triaged` unless
the engineer explicitly asks (redirect out of CG queue is the goal).

1. Set Product Area and pod via `editJiraIssue` (use discovered field keys):

```text
editJiraIssue
  cloudId: fairewholesale.atlassian.net
  issueIdOrKey: <FD-…>
  fields:
    <productAreaFieldKey>: <resolved ProductArea value>   # when known
    <podDropdownFieldKey>: <derived Jira pod display name>  # jiraNameOverride if set, else title-case FAIRE_POD_* stripped (never leave blank)
    labels: [<existing labels…>]                         # preserve; optional new labels if approved
```

2. Post redirect comment via the Atlassian MCP comment tool (discover from server schema):

```text
<commentToolFromAtlassianMcp>
  cloudId: fairewholesale.atlassian.net
  issueIdOrKey: <FD-…>
  body: <engineer-approved comment — why not CG, page/API, recommended owner>
```

3. Verify with `getJiraIssue` after apply. Do not advance Notion **Next up**.
