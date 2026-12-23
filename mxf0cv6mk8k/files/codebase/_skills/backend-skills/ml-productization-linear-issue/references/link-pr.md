# Link and verify the PR

After the user confirms the issue:

1. Put the confirmed `TEAM-123` in this PR's title or description. Preserve the
   existing title text; no special bracket format is required. Prefer the title
   when editing an existing PR that CI will check.
2. For a model-specific FSL setup, add
   `// ml-productization: {model_name} TEAM-123` immediately above that model's
   `setting(...)` block even if the ID is already on the PR. Replace
   `{model_name}` with the concrete normalized serving or registry name.
3. For a ramp, reuse the stamp from the enclosing block at PR HEAD.
4. For a shared model map, add no stamp.
5. If related datascience PRs lack this ID, show each URL and ask whether to
   add it. Mutate only the PRs the user confirms. Remind the user that
   datascience and backend PRs for the same launch MUST share one issue.
6. Re-read this PR, any updated related PRs, and the Linear issue. Verify the
   identifier and linkback. If the integration did not create a link, ask
   before adding the PR URL to Linear.

Report the Linear URL, PR URLs touched, and where the identifier was written.
