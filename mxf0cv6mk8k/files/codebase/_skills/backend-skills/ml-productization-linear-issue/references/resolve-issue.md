# Resolve the productization issue

Use this flow after `model_name` and `model_type` are resolved.
If either value is unresolved, return to `SKILL.md` step 3 and ask the user
before continuing.

## Collect candidates

1. Collect valid `TEAM-123` identifiers from this PR's title and description.
2. For a model-specific FSL setup or ramp, also collect the issue ID from any
   `// ml-productization: {model_name} TEAM-123` stamp on the enclosing
   `setting(...)` block at PR HEAD.
3. Collect GitHub PR URLs from the description, including GitHub PRs embedded
   in Graphite URLs. Follow one hop only; ignore issue URLs and bare `#123`
   references unless they resolve to a PR in a Faire repository.
4. Read each related PR's title and description with GitHub MCP
   `get_pull_request` (or the equivalent metadata fetch). Fetch metadata only;
   do not clone the related branch or check it out.
5. Keep each unique ID with its source (this PR, HEAD stamp, or related PR URL).

If no candidate exists, ask whether the user already has an ID or Linear URL
before searching Linear.

## Validate candidates

Fetch each candidate issue. Reject unresolvable IDs and unrelated engineering
tickets. Treat it as a match only when:

- its title contains `ML Productization` case-insensitively and the normalized
  `model_name` appears in its title or description; or
- the user confirms it is the same launch.

Show each match's ID, title, state, URL, and source. Ask the user which issue
to reuse; one match still requires confirmation.

## Search Linear if no same-launch candidate remains

1. Confirm one `linear_team_key` with the user.
2. Search that team for `model_name` with no state filter, so completed issues
   remain eligible.
3. Prefer titles containing `ML Productization` case-insensitively and
   `model_type`. The `ml-productization` label is supporting evidence only.
4. Show matching issue IDs, titles, states, and URLs. Ask which to reuse.

If none match, ask whether to create one. Never invent an ID or reuse an issue
without confirmation.
