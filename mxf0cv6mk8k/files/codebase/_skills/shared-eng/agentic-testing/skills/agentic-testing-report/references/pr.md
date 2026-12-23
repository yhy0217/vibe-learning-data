# PR run: post the PR comment

Read by the Report skill's Step 5 when `run.json.run_type` is `PR`. Steps 1 to 4 have already
run, `REPORT_URL` is set, and `check_report.py --run-id` exited zero.

Only a context with `PR` posts; require `PR_HEAD_SHA == source_sha`. Render and
check `comment_body` against `source_sha`:

```bash
python3 "<workspace_root>/shared-eng/agentic-testing/scripts/render_comment.py" "$PLAN_DIR" --report-url "$REPORT_URL" --sha "$SOURCE_SHA" > "$PLAN_DIR/comment.md"
python3 "<workspace_root>/shared-eng/agentic-testing/scripts/check_report.py" "$PLAN_DIR" --comment "$PLAN_DIR/comment.md" --report-url "$REPORT_URL" --sha "$SOURCE_SHA"
```

Every PR run posts the comment in this one shape, with one "Question for the author"
line per description-vs-code mismatch in `test_plan.json`; Critique adds none unless
`critique_apply` is `true`. Never write the comment yourself or add to
it; a note about the run, skill notes included, belongs in the report. Before posting, require
`check_report.py --comment` to exit zero for the comment that `render_comment.py` rendered. If
the check exits non-zero, post nothing and return `status: "errored"` with its problems as
`reason`. Otherwise append the code-forge attribution footer and post it as
the run's final PR comment, as `agentic-testing/references/github-context.md`
says. If the post fails, return `status: "errored"`: a
`passed` Report always has its comment on the PR, and Teardown posts the final
comment for any other result. In benchmark mode, return the body without
posting.

Return `comment_body` as the Report skill's Return says. A PR run has no `notion_doc_url`,
`data_seeder_pr_url`, or `feature_notes`.
