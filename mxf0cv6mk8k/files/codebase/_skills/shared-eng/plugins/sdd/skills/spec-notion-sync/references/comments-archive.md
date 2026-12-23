# Comments Archive Pattern (General)

Apply this pattern for every `/spec-notion-sync` update (PRD, FRD, EDD):

1. Before `notion-update-page`, fetch discussions with:
   - `notion-fetch` on `page_id` and `include_discussions: true`
2. Build a structured snapshot containing:
   - thread id (or fallback ordinal)
   - author display name
   - created timestamp
   - comment text
   - replies with the same fields
3. Persist local snapshot under:
   - `.specs/{id}/.local/notion/comments/comments-{artifact}-{timestamp}.json`
4. Append a `# Comments Archive` section at the end of synced page content:
   - include snapshot timestamp
   - include total comment count
   - include local snapshot path
   - include thread/comment/reply details
5. If no comments are found:
   - append `# Comments Archive` with "No comments were found before this sync."
6. If discussion fetch fails:
   - do not block sync
   - append `# Comments Archive` with "Comments could not be fetched before sync (tool limitation or permission issue)."
   - persist local fallback snapshot with status
7. Preserve prior archive on repeated syncs:
   - if current page content already contains `# Comments Archive`, carry prior archive entries forward
   - append new snapshot entries after prior entries instead of replacing them

Formatting guidance:

- Keep archive data concise and scannable.
- Default structure:

```markdown
# Comments Archive

Snapshot captured before sync overwrite at {timestamp}.

Total comments captured: {count}
Local snapshot: {path}

## Thread 1 (id: {thread_id})

- Author: {author}
- Created: {created_at}
- Comment: {body}
- Replies:
  - {reply_author} ({reply_created_at}): {reply_body}
```
