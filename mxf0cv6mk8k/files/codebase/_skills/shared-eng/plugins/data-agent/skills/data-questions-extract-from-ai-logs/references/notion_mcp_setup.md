# Notion MCP setup

Use when `data-questions-extract-from-ai-logs` cannot reach Notion MCP, or for upsert steps.

**Database:** [Data Agent Questions Sourcing](https://app.notion.com/p/3872efb5c25a80f1b5f4c41b72f4a243)  
**Data source ID:** `3872efb5-c25a-8070-9790-000b9e63b8ec`  
**Row key:** `Name` = `git config user.email`

## Faire CLI (recommended)

1. Request Opal access and run `faire auth`.
2. Install Notion MCP:
   ```bash
   faire mcp install cursor notion-official
   faire mcp install claude notion-official
   ```
3. Authenticate: Cursor → `Cmd+Shift+P` → **View: Open MCP settings** → **Authenticate** next to Notion.
4. Reload Cursor.

Full guide: datascience `.agents/skills/mcp-install/SKILL.md` or [dev.faire.team/ai/mcp-servers](https://dev.faire.team/ai/mcp-servers).

## Upsert flow

1. `notion-fetch` the database URL (confirm schema).
2. `notion-search` with `data_source_url: collection://3872efb5-c25a-8070-9790-000b9e63b8ec` and query = user email.
3. **Exists** → `notion-update-page` with `command: replace_content` (or `insert_content` at start for incremental).
4. **Missing** → `notion-create-pages` with `parent.data_source_id` and `properties.Name`.

**Page body:** scan summary, organic briefs with data questions, optional deduped eval list, retention note if logs do not reach `--after`.

**After push:** return the page URL; user can edit or delete content in Notion directly.

**Before push:** ask the user for approval (see SKILL.md Step 4); do not upsert without it unless they already requested a push in this run.

## Verify

`notion-fetch` on the database URL, then rerun the skill.
