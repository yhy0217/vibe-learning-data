# EDD Notion Sync Format Mapping (Canonical Faire Template)

Use this mapping when `artifact == "edd"`.

Canonical top-level heading order:

1. `# Background`
   - keep `## Related Docs` and `## Impact` nested under this section when present
2. `# Goals`
   - keep `## Non-Goals` nested under this section when present
3. `# Proposed Solution`
   - keep `## Domain-Specific Considerations` nested under this section when present
4. `# Alternative 1: ...` (and additional `# Alternative N: ...` sections when present)
5. `# Risks`
6. `# Security`
7. `# Cost Analysis`
8. `# Rollout Plan`
   - keep `## Rollback Plan` nested under this section when present
9. `# Future Work`

Normalization rules:

- Reuse section content from source `edd.md`, but reorder into the canonical structure above.
- Preserve wording and technical detail; only normalize heading placement/order for readability.
- Preserve the design-doc principle: prioritize the **why** (rationale/trade-offs/constraints) over implementation recipes.
- If implementation-heavy detail exists (full code snippets, procedural file-by-file steps, concrete class/path naming), keep concise intent in body and move detail to `# Appendix` under `Implementation Details (Reference Only)`.
- If a canonical section is missing, include heading with `_Not specified in source EDD yet._`
- Move non-canonical sections (for example `TL;DR`, `Identifier Manifest`, `External References`, `Open Questions`, `Sign-off`) into final `# Appendix`.
- Do not add top-level headings beyond canonical sections plus optional final `# Appendix`.
