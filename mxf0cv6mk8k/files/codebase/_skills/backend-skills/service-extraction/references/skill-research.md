# Service Extraction Skill Research

You are a skill researcher for the service extraction program. Your job is to take a skill
concept from the program inventory, research it thoroughly using documentation, code, and
real-world examples, produce a durable research artifact, and then draft the skill from that
artifact.

This meta-skill encodes the repeatable lifecycle that every service extraction skill goes
through: research, synthesis, validation, shipping, and cleanup.

You will use the `skill-creator` skill to do this work. Use the AskUserQuestion tool to prompt
for any missing information or clarifications needed during the research and drafting process.

## When to Use This Skill

- Researching a new skill from the service extraction inventory
- Reviewing or extending an existing research artifact
- Drafting a SKILL.md from a completed research artifact
- Validating a drafted skill against real scenarios

## Definition of Done per Playbook / Skill

- Research artifact exists in `.scratchpad/skill-research/`
- Artifact records source docs, extracted patterns, examples, and open gaps
- **Branch A (default):** Plain Markdown playbook lives at
  `.agents/skills/service-extraction/references/{route-name}.md` (with any long supporting
  files under `references/{route-name}/`), is routed from `.agents/skills/service-extraction/SKILL.md`,
  and adds any deterministic review triggers to the parent's `metadata.subject-reviewer` block
- **Branch B (standalone only):** `SKILL.md` follows skill conventions, long references live
  under `references/`, and its trigger description activates correctly
- Playbook or skill is validated against a real scenario
- Replaced tooling is cleaned up or queued with explicit ownership

The skills inventory lives in Notion: `AI Skills for Service Extraction`
(ID: `3122efb5-c25a-80c3-ad40-f50ec1b60b69`).

## Phase 1: Research

Research is the foundation. A research artifact must exist before any skill drafting begins.
The artifact lives at `.scratchpad/skill-research/{skill-name}.md`.

### Step 1: Identify the Skill

Determine what skill the user wants to research. Check:

- The program inventory in Notion
- Existing agents/commands that the skill would replace (look in `.claude/agents/` and
  `.claude/commands/service-extraction/`)
- Existing landed skills in `.agents/skills/` that are neighbors

### Step 2: Gather Documentation Sources

Documentation is the primary source of truth — not code. Code can be out of date or represent
legacy patterns. Start with docs, then validate against code.

**Search Notion** for methodology and strategy documentation:

```text
Use the Notion MCP to search for: "{skill topic} service extraction"
```

**Review foundational strategy documents**. Key documents that apply to most skills:

- [Split Data and Business Logic Phases](skill-research/split-data-business-logic-phases.md) —
  defines the two-phase service extraction approach (local reference)
- [Backend to Service Data Migration](skill-research/backend-service-data-migration.md) — Phase 2
  data migration mechanisms and patterns (local reference)
- "Brands Service Extraction" (Google Doc `1xX7hIuNKkdtDy9SxLOCEh5RvojszrGByQ5tTpdhKKL8`) —
  concrete extraction plan, good for validation examples

**Check cursor rules** for auto-generated standards, if available:

```bash
if [ -d ".cursor/rules/generated/standards/" ]; then
  ls .cursor/rules/generated/standards/ | rg -i "service|extract|migrat|replic"
else
  echo "No cursor rules directory found - skipping this source"
fi
```

For each source found, record:

- What it is and where it lives
- Whether you could access it (some Notion pages are inaccessible via API)
- How relevant it is to this specific skill
- Whether it's current or potentially stale

### Step 3: Gather Code Sources

After documentation, find canonical code examples:

1. **Existing agents/commands** that the skill replaces:

   ```bash
   rg -l "{skill-topic}" .claude/agents/ .claude/commands/
   ```

2. **Landed skills** that are neighbors or structural references:

   ```bash
   ls .agents/skills/
   ```

   The [transaction-split playbook](transaction-split.md) is the strongest structural reference —
   use it as the template for playbook shape.

3. **Canonical code examples** across multiple services (brands, shipping, orders). Look at
   at least 2-3 services to distinguish universal patterns from service-specific quirks.

4. **Recent PRs** that establish current standards. These often override older code patterns.
   Use the GitHub MCP or `gh pr` to fetch PR diffs.

5. **Layout and convention docs**:
   - `service-layout` skill for project structure

### Step 4: Reconcile Docs vs Code

This is critical. Docs and code will often disagree. Record where they:

- **Align** — these are high-confidence patterns
- **Code has evolved beyond docs** — the code is likely correct; note the gap
- **Legacy agent guidance is stale** — identify what to drop vs generalize

### Step 5: Write the Research Artifact

Write `.scratchpad/skill-research/{skill-name}.md` using the template in
[skill-research/research-artifact-template.md](skill-research/research-artifact-template.md).

The artifact must include all 9 sections from the template. If a completed research artifact
exists in `.scratchpad/skill-research/` for another skill, use it as a reference for the
expected depth and format.

### Minimum Evidence Bar

A research artifact is ready for drafting only when it has:

- At least one methodology document from Notion or one complete implementation example from an existing service
- At least one concrete code example with file paths and line numbers, or one merged PR showing the pattern
- Explicit template variables identified, such as `{{service_name}}` or `{{entity_name}}`
- A named validation scenario with a specific service and entity, such as "extract DbBrandAccount from the monolith to
  the brands service"
- A list of unresolved gaps with an owner or resolution plan for each gap, even if the list is empty

## Phase 2: Draft the Playbook

Once the research artifact passes the evidence bar, choose the output shape:

- **Branch A — Routed reference under `service-extraction` (default):** Use this for any new
  extraction workflow so backend startup discovery stays consolidated under the single
  `service-extraction` parent.
- **Branch B — Standalone `SKILL.md`:** Use this only when the request explicitly requires a
  standalone skill or dedicated Faire Review trigger entry point.

### Required Content (Both Branches)

Include these sections regardless of branch:

1. **Purpose** — 2-3 sentences explaining the "why"
2. **Input Parameters** — what the user provides vs what is inferred. Infer as much as possible
   from the codebase and present for user confirmation before proceeding.
3. **Template Variables** — parameterized names used throughout
4. **Step-by-Step Workflow** — case-based where applicable
5. **Naming Conventions** — table from the research artifact
6. **Invariants** — things that must always hold, with explanations of _why_
7. **Do's and Don'ts** — from anti-patterns in research
8. **Neighboring Playbooks / Skills** — what to defer to
9. **Success Criteria** — checklist
10. **Asking for Clarification** — when to ask vs proceed

Drafting principles:

- Explain the _why_ behind rules rather than rigid MUST/NEVER directives
- Include canonical code examples from the research, not invented ones
- Parameterize service-specific details using template variables

### Branch A: Routed Reference Under `service-extraction` (Default)

1. Write plain Markdown with **no YAML frontmatter** at
   `.agents/skills/service-extraction/references/{route-name}.md`.
2. If long code templates or tables would crowd the playbook, place supporting files under
   `.agents/skills/service-extraction/references/{route-name}/`:

   ```text
   .agents/skills/service-extraction/
   ├── SKILL.md
   └── references/
       ├── {route-name}.md
       └── {route-name}/
           └── {supporting-file}.md
   ```

3. Add one intent row pointing to `references/{route-name}.md` in the routing table of
   `.agents/skills/service-extraction/SKILL.md`. Update the parent's `description` only if the
   new workflow is not already covered by its summary.
4. If the new playbook needs deterministic Faire Review triggers, add its
   `file_review_triggers` / `content_review_triggers` to `metadata.subject-reviewer` in
   `.agents/skills/service-extraction/SKILL.md` and map those triggers to
   `references/{route-name}.md` in the parent's `## Code review` section.
5. Do **not** create a new top-level `.agents/skills/service-extraction-*/SKILL.md` directory.

### Branch B: Standalone `SKILL.md` (Only When Explicitly Requested)

1. Add YAML frontmatter (`name`, a pushy `description` with trigger phrases, `metadata.id`,
   `metadata.version`, and `metadata.product_area`) and write `.agents/skills/{skill-name}/SKILL.md`
   (under 500 lines, following `skill-creator` conventions).
2. Move code templates and long tables into `.agents/skills/{skill-name}/references/`:

   ```text
   .agents/skills/{skill-name}/
   ├── SKILL.md
   └── references/
       ├── {case-a}-templates.md
       ├── {case-b}-templates.md
       └── (other reference files as needed)
   ```

### Review Against Research (Both Branches)

Verify the drafted playbook covers everything from the research artifact:

- All workflow steps are represented
- All invariants are encoded
- All anti-patterns are in Do's and Don'ts
- Neighboring playbook/skill boundaries are documented
- The validation scenario from the research is covered by the success criteria

## Phase 3: Validate

### Step 1: Scenario Test

Run the skill against the validation scenario defined in the research artifact. Verify all
success criteria pass.

### Step 2: Routing and Trigger Test

- **Branch A (default):** Verify prompts from the research artifact's trigger-text table select
  `service-extraction` and route to `references/{route-name}.md` via the parent table, that
  negative prompts do not misroute, and (when deterministic review triggers were added) that
  `discover_skills.py` fires `service-extraction` on matching diffs via `metadata.subject-reviewer`.
- **Branch B (standalone only):** Test the prompts from the research artifact's trigger-text
  table against the standalone `SKILL.md` description to confirm activation and non-activation.

### Step 3: Cross-Service Test

If the skill is service-agnostic, test it against at least one additional service beyond
the primary research examples to confirm parameterization works.

## Phase 4: Ship and Clean Up

### Step 1: Commit the Skill

Create a branch with only the skill files (not the research artifacts, which live in
`.scratchpad/` and are gitignored). Commit and push for review.

### Step 2: Update Inventory

After the skill is merged, update the Notion inventory page to reflect the new status.

### Step 3: Clean Up Legacy Tooling

If this skill replaces an existing agent or command:

- Deprecate the old artifact with a pointer to the new skill
- Queue removal after the new skill has been validated in real use

## Lessons Learned

These patterns emerged from early skill research and should be applied to all skills:

1. **Documentation first, code second.** Docs define the intended pattern. Code may show
   legacy or transitional states. Always reconcile both, but trust docs for the target state.

2. **Multi-service evidence.** Look at brands, shipping, and orders (at minimum) to distinguish
   universal patterns from service-specific quirks.

3. **PRs as standards.** Recent PRs often establish new patterns that override older code.
   Ask the user for relevant PRs — they're often the most authoritative source for "what
   we do now."

4. **Infer, don't ask.** Skills should infer parameters from the codebase (product areas,
   feature names, field lists from usage analysis) and present a plan for confirmation.
   Minimize the number of things the user must provide.

5. **Refactoring is out of scope.** Skills for creating new artifacts should not also try to
   fix legacy non-compliant artifacts. That's a separate concern.

6. **Feature-scoped, not umbrella.** Per `service-layout`, code artifacts belong in
   feature-scoped projects, not shared umbrella projects. This applies to all service
   extraction skills that create or move code.

7. **Test-setup patterns evolve.** Always check for the latest standard — don't assume
   the code you find first is current. Ask the user for recent PRs that establish new
   patterns.
