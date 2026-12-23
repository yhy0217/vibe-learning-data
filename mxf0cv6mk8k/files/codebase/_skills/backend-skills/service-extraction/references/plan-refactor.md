# Plan Service Extraction Refactor

## Overview

At Faire, we are conducting an ongoing initiative to move subdomains of our code into new
services. These new services are all within the backend repository as top-level modules
(e.g., `:shipping`, `:crm`, `:catalogs`). When making decisions about refactoring code that
is moving into a new service, it is important to understand the service boundaries: what
tables can be read from and written to, how services can communicate, and what code
organization pattern is being used.

This playbook covers the **planning and scoping** phase. For implementation guardrails that apply
to every extraction PR, see [guardrails playbook](guardrails.md).

## Step-by-Step Planning Process

### Step 1: Identify the Target Service Module

Determine which top-level module the code is moving into (e.g., `:shipping`, `:crm`,
`:catalogs`). Look for the module directory at the repository root.

Each feature domain gets its own `-migrating/` module under its feature parent:

```text
brands/
├── brands-onboarding/
│   └── brands-onboarding-migrating/
├── brands-loyalty/
│   └── brands-loyalty-migrating/
└── brands-referrals/
    └── brands-referrals-migrating/
```

Do NOT put cross-domain code in a shared umbrella `-migrating` module.

### Step 2: Read Architecture Documentation

Replace `<module>` with the target module name identified in Step 1 (e.g. `shipping`, `crm`).

Check the module's `src/main/resources/` directory for architecture documents:

```bash
ls <module>/src/main/resources/
```

Read any `*_architecture.md` or `*_service_proposal.md` files found there. These documents
define:

- Which tables the service can read from and write to
- What entities will be migrated vs replicated
- Service boundaries and heuristics for what belongs in the service

**If no architecture document exists**: Fall back to reading the module's existing code
structure and examining what entities are in `<module>-migrating-persistence/` to infer
the service boundary. Check with the team if you are unsure about a specific table or entity.

### Step 3: Understand Current Code Dependencies

Identify the specific code being moved:

- Which `DbEntity` types does it access?
- Which tables does it read from or write to?
- What services or RPC calls does it make?

Cross-reference with the architecture document to verify the code being moved only accesses
permitted tables. Flag any access to tables not listed in the document. For detailed entity
migration patterns and implementation steps, see [migrating entity](migrating-entity.md) and
[replicated view](replicated-view.md).

### Step 4: Plan Entity Migration Strategy

For each database entity accessed, decide which category it falls into:

- **Migrating entity** (source of truth moves to new service): use the
  [migrating-entity playbook](migrating-entity.md) for the step-by-step implementation workflow.
- **Replicated entity** (read-only copy in new service): use the [replicated-view playbook](replicated-view.md)
  for the step-by-step implementation workflow.
- **Token reference only** (entity stays in monolith): the monolith retains ownership; no entity
  migration needed.

Refer to the architecture document's "Persistence Updates/Migrations" section for guidance on
which strategy applies to each entity. Once you have classified each entity, follow the
appropriate playbook above to carry out the implementation.

### Step 5: Identify Communication Patterns

Determine how the new service will communicate with the monolith:

- **Events/Kafka**: For async updates (e.g., new service emits events, monolith reacts)
- **gRPC/RPC**: For synchronous cross-service calls
- **Shared DB (transient)**: During migration phase, services may temporarily share database
  access

### Step 6: Draft the Migration Plan

Produce a structured plan that includes:

1. Which entities to migrate (in dependency order — migrate dependencies before dependents)
2. Which services/classes to move to the new module
3. What token references to introduce in place of entity joins
4. Any new RPC endpoints needed for cross-service communication
5. Order of operations to avoid breaking changes during rollout

## Examples

See [examples.md](plan-refactor/examples.md) for worked examples of planning service extraction refactors.

## Error Handling

### Architecture Document Missing

If no architecture document is found in `<module>/src/main/resources/`:

1. Check if the module has a `<module>-migrating-persistence` project — this implies active
   migration
2. Look at existing migrated entities to infer service boundary
3. Search for design docs or proposals in the repository (e.g., `shipping_service_proposal.md`)
4. If still uncertain, note the ambiguity in your plan and ask for clarification before
   proceeding

### Conflicting Guidance

If the architecture document and the existing code disagree (e.g., code accesses a table not
listed as permitted):

1. Flag the discrepancy explicitly in your plan
2. Treat the architecture document as the authoritative source of truth
3. Recommend fixing the code to comply with the documented boundaries

### Service Module Not Found

If the target service module directory does not exist at the repository root:

1. Check the service directory and its `BUILD.bazel` files for the correct module name
2. Verify the module has been created with `scripts/new_project.py`
3. Ask the user to confirm the intended target service before proceeding
4. When creating the module, follow the per-feature `-migrating/` layout in Step 1 — do not
   put cross-domain code in a shared umbrella `-migrating` module.
