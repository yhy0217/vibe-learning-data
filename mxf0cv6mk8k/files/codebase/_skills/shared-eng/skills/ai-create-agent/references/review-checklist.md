<!-- HUMAN-ONLY: This file is for human PR reviewers. Agents authoring
     profiles should ignore this file and follow SKILL.md exclusively. -->

# Review Checklist (for Human PR Reviewers)

A compressed recap of the rules in `SKILL.md`'s "Best Practices" and
"Recommendations for Better Agents" sections, formatted as checkboxes for
reviewing a PR that adds or changes an agent profile. Not agent-executable
guidance — if you're an agent authoring a profile, follow the prose
sections in `SKILL.md` instead.

- [ ] Description has "Use this agent to…" and at least one User/Assistant/
      Commentary example.
- [ ] Input schema: required vs optional clear; `dry_run`/`debug`/`force_run`
      considered where relevant.
- [ ] System prompt: **short**; role, conditionals, output format, and best
      practices only—no long investigation strategy or methodology (move those
      into operation prompts).
- [ ] First operation gates on eligibility/skip and sets outputs used in `when` conditions.
- [ ] Conditional execution uses `when` blocks; no "PREREQUISITE" or
      "only run if" text inside operation prompts.
- [ ] Operation names are short and readable; each operation has numbered
      steps, minimal `enabled_mcps`, and declared `outputs`.
- [ ] Handoff via `outputs` (structured JSON) where possible; avoid
      "write to YAML file" as the main contract between operations.
- [ ] Later operations use `{{ prev_op.field | default(...) }}` and structured
      data from previous steps.
- [ ] Write-heavy agents support `dry_run` and document skip/concurrency
      behavior.
