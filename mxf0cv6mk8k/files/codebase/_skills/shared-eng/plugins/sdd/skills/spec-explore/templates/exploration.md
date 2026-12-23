---
status: explored
last_explored: { DATE }
---

# Exploration: {FEATURE_NAME}

> Ephemeral working document. Informs spec artifacts but is not the spec.
> Lives in `.local/` — gitignored, machine-local, safe to delete and re-generate.

## Repositories

| Repository  | Local Path | Services/Packages | Role                 |
| ----------- | ---------- | ----------------- | -------------------- |
| Backend     | {path}     | {services}        | {role}               |
| Frontend    | {path}     | {packages}        | {role}               |
| Datascience | {path}     | {packages}        | {role if applicable} |

---

## Existing Patterns

Patterns found in codebase that this feature should follow:

- **{PatternName}:** `{file:line_range}` — {why follow this}
- **{PatternName}:** `{file:line_range}` — {why follow this}

---

## Conventions

- **Endpoint style:** {e.g., REST with snake_case paths, versioned under /api/v1/}
- **Directory structure:** {e.g., feature-based modules in backend/src/modules/}
- **Test conventions:** {e.g., unit tests alongside source, integration tests in test/}
- **DB migrations:** {e.g., Flyway, versioned in db/migrations/}
- **Feature flags:** {e.g., Unleash, accessed via featureFlags.isEnabled()}
- **Error handling:** {e.g., custom exception hierarchy, consistent error response format}
- **Logging:** {e.g., structured JSON via SLF4J, correlation IDs required}
- **Auth:** {e.g., JWT bearer tokens, role-based via @RequiresRole annotation}

---

## Relevant Existing Code

### Backend

{List relevant services, controllers, models, utilities with file paths and line ranges.}

- `{file:line_range}` — {what it does, why relevant}
- `{file:line_range}` — {what it does, why relevant}

### Frontend

{List relevant components, hooks, utilities with file paths.}

- `{file:line_range}` — {what it does, why relevant}
- `{file:line_range}` — {what it does, why relevant}

### Database

{Relevant schemas, migrations, indexes.}

- `{file:line_range}` — {schema description, why relevant}

### External Services

{Third-party integrations relevant to this feature.}

- **{ServiceName}:** Used for {purpose}. Client at `{file}`.

---

## Gaps

What's missing that this feature will need to introduce:

- {Gap description — e.g., "No existing user notification service, need to build or integrate"}
- {Gap description}

---

## Constraints & Risks

Constraints from existing code that shape the design:

- {Constraint — e.g., "All new endpoints must use existing AuthMiddleware pattern"}
- {Risk — e.g., "Table X is owned by Team Y, schema changes need their sign-off"}

---

## Open Questions

Questions that arose during exploration that should be resolved before or during spec drafting:

- [ ] {Question} — {why it matters}
- [ ] {Question} — {why it matters}
