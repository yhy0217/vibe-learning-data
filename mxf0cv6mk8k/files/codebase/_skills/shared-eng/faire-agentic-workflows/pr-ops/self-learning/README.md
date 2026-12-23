# Faire Review self-learning skills

These skills tell Fab's self-learning investigation how to judge Faire Review comments, one at a time or in a sweep. Faire Review's owners keep them.

- `faire-review-policy/`: the policy. Fab's Self-Learning Agent loads it over its default team skill, `self-learning-default` in `Faire/warp-factory-fab`.
- `faire-review-factually-right/`, `faire-review-worth-raising/` and `faire-review-stopping-stage/`: the rubric questions. Each Self-Learning Question Agent loads one of them.
- `faire-review-select/`: the selection for a sweep, which ranks a set of comments by impact.

They live here, not in `skills/`, because Faire Review mounts every skill under `skills/` and `plugins/*/skills/` into each review (`faire-agentic-workflows/pr-ops/reviews/scripts/link_review_skills.py`). Fab reads these files by path, from `main`.
