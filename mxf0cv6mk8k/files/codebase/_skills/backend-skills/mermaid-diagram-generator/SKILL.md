---
name: mermaid-diagram-generator
description: Create Mermaid diagrams for system architecture, code flow, and process visualization. Use when someone asks for a Mermaid diagram, architecture visualization, integration flow, workflow map, or process diagram in backend docs.
disable-model-invocation: true
metadata:
  id: 6bc4e2f9-0f74-4f8f-9878-64759e0f8cd3
  version: 2
  product_area: SAMURAI
---

# Mermaid Diagram Generator

Create clear, interactive Mermaid diagrams that communicate architecture and flow without overloading readers with implementation detail.

## When to use

Use this skill when you need to:

- Create a new Mermaid diagram for architecture, code flow, or process flow.
- Update an existing Mermaid diagram to reflect code changes.
- Document service integrations, jobs, queues, and database interactions.

## Diagram standards

Apply these conventions in every diagram:

- Use descriptive node identifiers in `snake_case` (for example `pull_order_job`).
- Group related nodes with subgraphs and ALL-CAPS titles.
- Use this standard class color system:
  - `job`: `#cce5ff`
  - `db`: `#d5f5e3`
  - `decision`: `#ffedd1`
  - `process`: `#f5f5f5`
  - `system`: `#e6e6e6`
  - `external`: `#eee`
- Use solid arrows for direct flow.
- Use dotted arrows for enqueueing and database operations.
- Use node shapes consistently:
  - `()` process/component
  - `{}` decision
  - `[()]` database

## Workflow

1. **Scope the diagram**
   - Clarify audience and desired detail level.
   - Identify core components and the primary path through the system.
2. **Map real code artifacts**
   - Locate classes/files that correspond to nodes.
   - Prefer high-signal components over exhaustive internals.
3. **Draft diagram skeleton**
   - Start with `layout: dagre`.
   - Add `classDef` blocks before node definitions.
   - Organize nodes in flow order to minimize line crossings.
4. **Add interactions**
   - Encode process flow, decision branches, async boundaries, and data writes/reads.
5. **Add interactivity**
   - Add `click` directives to relevant source files using stable repository links.
6. **Save in the right location**
   - Use a descriptive `.mermaid` filename.
   - Co-locate docs with the module/service they describe.

## Base template

```mermaid
---
config:
  layout: dagre
---
graph TD
    %% Styling
    classDef job fill:#cce5ff,stroke:#333,stroke-width:2px;
    classDef db fill:#d5f5e3,stroke:#333,stroke-width:2px;
    classDef decision fill:#ffedd1,stroke:#333,stroke-width:2px;
    classDef process fill:#f5f5f5,stroke:#333,stroke-width:2px;
    classDef system fill:#e6e6e6,stroke:#333,stroke-width:2px;
    classDef external fill:#eee,stroke:#333,stroke-width:2px;

    subgraph "SYSTEM NAME"
        component_a(ComponentA)
        decision_point{Decision}
        my_job(MyJob)
        my_database[(my_table)]
    end

    component_a --> decision_point;
    decision_point -- "Yes (enqueues)" --> my_job;
    my_job -. "Writes to" .-> my_database;

    %% Apply styles
    class component_a process;
    class decision_point decision;
    class my_job job;
    class my_database db;

    %% Optional source links
    click my_job "https://github.com/Faire/backend/blob/main/path/to/job.kt" "Go to Job"
```

## Quality checklist

- Diagram tells the main story in one pass.
- Styling and naming follow the standard conventions.
- Links point to real, relevant source files.
- Saved filename and location are obvious to future maintainers.
