# skills/

Repo-local agent skills for browsing and docs. Most skills in this directory are self-contained. The **spec-testplan** skill is **not** duplicated here: it ships with the **SDD** plugin only.

**Test spec skill (canonical path):** [`../plugins/sdd/skills/spec-testplan`](../plugins/sdd/skills/spec-testplan) — open that folder in the tree (or your editor) for `SKILL.md` and `references/`.

A symlink under `skills/test-spec-generator` was removed because Git and some hooks refuse paths **past** a symlink (`beyond a symbolic link`), which broke adds/commits.
