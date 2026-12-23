# Platform-specific settings skills

`faire-settings` owns common cross-platform workflows and shared on-demand
references. Each product repository keeps **one** discoverable platform skill
for local declarations, generator/build/test commands, framework APIs, and
platform-only rules or exceptions:

| Repository       | Platform skill            | Repo review skill (checkout path; `disable-model-invocation: true`) |
| ---------------- | ------------------------- | ------------------------------------------------------------------- |
| `Faire/backend`  | `faire-settings-backend`  | `.agents/skills/settings-review-backend/SKILL.md`                   |
| `Faire/frontend` | `faire-settings-frontend` | `.agents/skills/settings-review-frontend/SKILL.md`                  |
| `Faire/android`  | `faire-settings-android`  | `.agents/skills/settings-review-android/SKILL.md`                   |
| `Faire/ios`      | `faire-settings-ios`      | `.agents/skills/settings-review-ios/SKILL.md`                       |

## One-way handoff (no circular delegation)

- **From `faire-settings` to a repo skill:** Use `faire-settings` for common
  lifecycle, mobile compatibility, environment resolution, exposure
  investigation, and rollout principles. When reading or editing code in one of
  the four repositories, consult that repo's `faire-settings-<platform>` skill
  (if present) for local file paths, syntax, commands, and platform exceptions.
- **Inside a repo skill:** Repo skills own platform-local mechanics directly and
  do not bounce back to `faire-settings` to look up local definitions, commands,
  or platform rules.
- **Where to put skill updates:** Update `faire-settings` (`Faire/shared-eng`)
  for common cross-platform rules instead of duplicating them in a repo skill;
  update the repo's `faire-settings-<platform>` skill only for platform-local
  mechanics and exceptions.
- **When a repo skill is absent or outside a product checkout:** Follow
  `faire-settings`'s common rules and inspect the target repository's existing
  settings code and tests directly before editing or reviewing.
- **Repo-local review skills:** Each repo's `settings-review-<platform>` skill
  owns automated PR triggers, platform-specific review rules, and evals. See
  [review](review.md) for deterministic Faire Review dispatch vs. interactive
  checkout path reads and fallback behavior.
- **Framework internals:** When you need source-of-truth implementation details
  on how Faire Settings evaluates, validates, or serves settings, look in
  `core/core-settings/` and `settings-boss/` in `Faire/backend`.
