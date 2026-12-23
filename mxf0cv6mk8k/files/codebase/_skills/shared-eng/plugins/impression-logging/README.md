# Impression Logging (`impression-logging`)

Product and brand tile impression logging: one orchestrated launch across
backend, frontend, iOS, Android, datascience, and CDM, plus a staging check
of one container.

How to install and run:
[Impression Logging plugin: install and use](https://app.notion.com/p/3f02efb5c25a813f8564cb6ba2841902)

## Commands

| Skill                         | Purpose                                                                                                                          |
| ----------------------------- | -------------------------------------------------------------------------------------------------------------------------------- |
| `enable-impression-logging`   | Walk a container launch: agreed names, each repo, staging proof, canonical cutover                                               |
| `validate-impression-logging` | Staging check of one container. Reports volume, issues, and owners. Chat report, then optional Slack feedback; no launch tickets |

`/enable-impression-logging` resumes from a Linear project and PRs when you
give them. `/validate-impression-logging` needs the container enum, not a
carousel name or both sides of an experiment.

## Installation

**Claude Code:**

```text
/plugin marketplace add faire/shared-eng
/plugin install impression-logging@faire-shared-eng
/reload-plugins
```

**Cursor:**

```text
/add-plugin impression-logging
```

## Repos

`/enable-impression-logging` writes to:

- `backend` — proto enums and recording
- `frontend`, `ios`, `android` — client boilerplate for each platform in
  scope
- `datascience` — surface registry (optional; otherwise a Linear ticket)
- `cdm` — canonical mappings and parity (optional; otherwise a Linear ticket)

Omit a client when that platform is out of scope. Missing `backend`,
`datascience`, or `cdm` is a warning and an ask how to proceed, not a halt.

`/validate-impression-logging` needs Snowflake MCP. Local `backend` and
`datascience` help (protos and validator SQL); without them it reads GitHub.
Clients and `cdm` are not required.

Validators use fully qualified `ANALYTICS.KINESIS` tables. Staging is the
traffic being checked, not an `ANALYTICS.STAGING` schema.

Brand containers have no legacy container enum. Product 1:1 is one typed
VALUE to one legacy identity from the data fetch id (request id).

## How the orchestrator runs

Resume from the Linear project and PRs when they exist. Otherwise intake,
then the same gates. State lives on the enum task, PRs, protos, and the
registry, not in chat.

```mermaid
graph TD
    START["/enable-impression-logging"] --> ROUTE{Linear project or PR?}
    ROUTE -->|yes| RESUME["Resume at the first incomplete gate"]
    ROUTE -->|no| INTAKE["Intake from a design doc,<br/>a description, or guided rounds"]
    RESUME --> S0
    INTAKE --> S0

    S0["0 Contract on the enum task"] --> S1["1 Protos merged"]
    S1 --> S2["2 Registry and CDM mappings"]
    S1 --> S3["3 Backend recording"]
    S1 --> S4["4 Client boilerplate"]
    S4 --> S5["5 Client implementation"]
    S3 --> S6["6 Staging validation"]
    S5 --> S6
    S2 --> S7["7 Canonical activation"]
    S6 --> S7
    S7 --> S8["8 Steady-state proof"]
```

2, 3, and 4 run in parallel after proto merge. 7 waits on mappings and
validated traffic. 5 waits on the step 4 IC tickets. 6 needs real client
impressions and backend recording. Backend sign-off is before the backend
PR, not a gate on 5.

## Design references

Client event field map (typed vs legacy slots and id names):
`skills/enable-impression-logging/references/event-fields.md`.

[Enablement plan](https://app.notion.com/p/3ba2efb5c25a81b7b359d8b74db24b84)
·
[Implementation design](https://app.notion.com/p/3ba2efb5c25a8175b674f1ea14abf082)
