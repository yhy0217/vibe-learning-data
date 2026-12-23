# Web PR planning policy

Supplement to the shared planner for `code-search-web.md`.
PR research reads only Research evidence below; shared rules remain authoritative.

## Research evidence

- Describe existing component/E2E coverage, remaining integration risk and search
  scope in `test_worthy_changes[].description`; keep `evidence` a source citation.
  Request spies do not prove real results.
- Inspect CSS/overflow/height changes as well as viewport hooks. Record affected
  sizes and constraints in `viewports[].evidence`.
- Read matching frontend `flow-registry.md` entries under
  `.agents/skills/agentic-testing-test-case-generation/references/`; carry entry
  and full journey in `resolved.tap_sequence`.
- Separate fixture needs from eligibility: orders can demonstrate narrowing
  without being required for CRM membership.

## Selection

Use component coverage to identify remaining integration risks, not to drop
recorded outcomes. Do not add standalone E2E cases for unchanged backend
error-code or field-format permutations.

**Countries.** Add a `country` scenario only for a country difference Research
recorded: the fewest that cover each distinct behavior. Leave `locale` out
unless the change also needs that language. A signed-in scenario's `data` asks
for an account in that country. Say in `plan_summary` which country and why.

**Languages.** Add a `locale` scenario only for a translation, localization, or
language-dependent UI change Research recorded: the fewest that cover each
distinct behavior. Leave `country` out unless the change also needs that
country. Put its language override in `entry_state` and its control string as
the first check. Say in `plan_summary` which language and why. Never give it a
`blocked_reason` because the run may lack translations.
