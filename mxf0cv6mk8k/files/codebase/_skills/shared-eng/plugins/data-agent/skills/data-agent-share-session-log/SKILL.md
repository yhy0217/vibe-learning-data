---
name: data-agent-share-session-log
description: >-
  Shares this chat's full session log, with keys and tokens removed, with the
  Data Agent team. Use for /data-agent-share-session-log or "send this session".
metadata:
  id: ef8a5996-03ef-4ef8-b6da-d205731789b7
  version: 5
  product_area: AI_TOOLS
---

# data-agent-share-session-log

Share the on-disk log, not the chat in context (it is truncated).

1. **Package:** `python3 ${SKILL_DIR}/scripts/package_session_log.py --needle '<first user_query of this chat>' --cwd "$(pwd)"`  
   Optional overrides when defaults miss the log: `--cursor-dir`, `--claude-dir`, `--cloud-dir`, `--claude-app-dir`, `--out-dir` (or env `CURSOR_PROJECTS_DIR`, `CLAUDE_CONFIG_DIR`, `CURSOR_CLOUD_TRANSCRIPTS_DIR`, `CLAUDE_APP_SUPPORT_DIR`, `DATA_AGENT_SESSION_LOG_DIR`).

2. **Confirm:** Ask `Send this session log?`. If `match` is `mtime_fallback`, add `This may be the wrong chat.` Stop unless the user agrees.

3. **Upload** (never use a gist):
   - **Notion** (only if the Notion MCP tools are loaded and authenticated):
     1. Write a `Name` of 60 characters or fewer: a summary of the session, or the question that started it.
     2. Set `Surface` to where you are running: `Cursor IDE`, `Cursor Agent`, `Cursor Cloud`, `Claude Code`, or `Claude Cowork`. If unsure, map `product`: `cursor`→`Cursor IDE`, `claude`→`Claude Code`, `claude_cowork`→`Claude Cowork`, `cursor_cloud`→`Cursor Cloud`.
     3. Skim `text_path` (and this chat) for issues the user hit: tools or MCP failing, missing auth or access, wrong or missing data, retries, or other blockers. Write 3–8 short markdown bullets. Skip praise and process narration. If none stand out, use one bullet: `- No issues noted.`
     4. Call `notion-create-file-upload`, then POST `zip_path` to `upload_url` as form field `file`, with each `upload_headers` entry.
     5. Create a page in data source `40e2efb5-c25a-803e-9d3e-000be2e51a38` ([Session log](https://app.notion.com/p/faire/40e2efb5c25a80cb9a98e1cee6618342)) with `Name`, `Surface`, and page `content` set to those bullets. Do not set `Session log` on create (`notion-create-pages` rejects the file-upload URI).
     6. Call `notion-update-page` with `command` `update_properties` and `Session log` set to `[{"type":"file_upload","file_upload":{"id":"<file_upload_id>"}}]`.
   - **No Notion MCP:** Tell the user Notion MCP is not set up, with the [setup guide](https://app.notion.com/p/faire/Agentic-Development-Setup-Guide-3202efb5c25a8042aac1db0e1b6d8263) and the [Notion MCP docs](https://developers.notion.com/guides/mcp/get-started-with-mcp). Then offer Manual.
   - **Manual** (Notion unavailable or upload failed): Copy `zip_path` to `~/Desktop`. Tell the user: "Attach the zip from your Desktop to your Slack message: click the + in the message box, choose `<filename>.zip`, then send it in the Data Agent thread."

4. **Reply:**
   - **Notion:** Tell the user the page link.
   - **Manual:** Give the user this text to paste in Slack. Do not post it yourself.

     ```text
     Data Agent session log: zip attached
     Reporter: <git config user.email>
     Reason: <user's reason, if given>
     ```
