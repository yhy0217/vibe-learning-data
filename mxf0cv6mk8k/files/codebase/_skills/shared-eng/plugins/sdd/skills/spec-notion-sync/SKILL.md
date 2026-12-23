---
name: spec-notion-sync
description: Sync a spec artifact (PRD, FRD, EDD) to Notion. First sync creates a page; re-syncs update the same page in-place so comment threads are preserved.
allowed-tools:
  - Read
  - Write
  - Glob
  - Bash(ls:*)
  - Bash(mkdir:*)
  - Bash(date:*)
  - Bash(sleep:*)
  - Bash(git config user.email:*)
  - AskUserQuestion
  - mcp__notion-official__notion-search
  - mcp__notion-official__notion-fetch
  - mcp__notion-official__notion-get-comments
  - mcp__notion-official__notion-create-pages
  - mcp__notion-official__notion-update-page
metadata:
  product_area: AI_PLATFORM
  id: 400b6de9-fcd5-4b43-9cc0-bf605d8502c9
  version: 2
---

# Spec Sync Notion Skill

**Purpose:** Sync a spec artifact (PRD, FRD, or EDD) to a Notion page for sharing with non-engineer stakeholders, and keep the SDD Spec registry row for this spec current. First sync creates a page; re-syncs update the same page in-place so comment threads are preserved. For EDDs, sync output must be transformed into a readable view that follows the canonical Faire Design Doc format.

**Safety rules:**

- The Notion page used as _input context_ for drafting (referenced in artifact frontmatter `references:`) must NEVER be written to. Always create or update a dedicated sync page.
- The registry DB template page (`New SDD initiative`, see Planning Gates Context below) must NEVER be edited or reused as a real row. Never create a placeholder/"TEMPLATE" row in the registry.

**Invocation:** `/spec-notion-sync [prd|frd|edd]`

**Notion MCP:** Uses `notion-official` MCP tools (`mcp__notion-official__*`).

---

## Planning Gates Context

This skill implements the **Notion fallback** arm of the locked IPB planning-gates flow ([sdd-planning-gates.md](https://github.com/Faire/project-docs/blob/main/projects/vs-integrated-product-builder/analysis/sdd-planning-gates.md)). **Linear is the primary gate store** (Planning milestone + `Approve {doc}` subtasks) — this skill does not create or sync Linear issues. Notion is registry/fallback only: per-artifact sync pages (Steps 1–7) plus one registry row per spec (Step 6b).

**Initiative path** (already decided once, at `/spec-init` — read from `spec.json.type`, do not re-ask):

| `spec.json.type`       | Path                                         |
| ---------------------- | -------------------------------------------- |
| `product_feature`      | **Product** — PRD → FRD → EDD                |
| `technical_initiative` | **Technical** — EDD (+ optional FRD, no PRD) |
| `quick_change`         | **Technical** — FRD only (no PRD, no EDD)    |

**Reviewers by doc type** (informational — this skill does not gate on these; Linear `Approve {doc}` subtasks are the actual gate):

| Doc | PM      | Design     | Eng teammates |
| --- | ------- | ---------- | ------------- |
| PRD | **yes** | optional   | —             |
| FRD | maybe   | can review | —             |
| EDD | **no**  | review     | **yes**       |

**Registry:** [SDD Spec registry](https://app.notion.com/p/faire/SDD-Spec-registry-39c2efb5c25a80e88b6be1a1a30a2c73) (database id `39c2efb5c25a80e88b6be1a1a30a2c73`) — one row per spec, matching the property schema of the **New → New SDD initiative** template ([template page](https://app.notion.com/p/faire/39c2efb5c25a8043ab6ceea08d7722b6), id `39c2efb5c25a8043ab6ceea08d7722b6`; never edited or duplicated by this skill).

---

## Step 0: Verify Notion MCP

Before doing anything else, verify the Notion MCP is available and authenticated.

Call `notion-search` with a minimal query (e.g. `query: "test"`):

- **If the call succeeds** (even with zero results) → MCP is authenticated. Continue.
- **If the call fails with an auth/permission error** → stop:

```text
Notion MCP is not authenticated.

To set up the notion-official MCP:
  1. Add it to your Claude Code MCP config:
     https://developers.notion.com/guides/mcp/get-started-with-mcp

  2. Authorize via the Notion OAuth flow when prompted.

  3. Restart Claude Code or Cursor, then re-run /spec-notion-sync.
```

- **If the tool is not found** (notion-official MCP not installed) → stop:

```text
notion-official MCP is not installed.

Install:   faire mcp install claude notion-official
           faire mcp install cursor notion-official

Then restart Claude Code or Cursor and re-run /spec-notion-sync.
```

---

## Step 1: Resolve Spec Directory

Find the active spec:

```bash
ls -dt .specs/*/ 2>/dev/null | head -1
```

- If found → set `spec_dir` to the result (e.g. `.specs/20260224-brand-false-oos-nudge/`)
- If not found → stop:
  ```text
  No spec found. Run /spec-init first, or navigate to a directory with a .specs/ folder.
  ```

Read `{spec_dir}/spec.json` to get `spec_name`, `spec_id`, and `type` (`product_feature`, `technical_initiative`, or `quick_change` — set once at `/spec-init`; do not re-ask). Use `type` to derive `initiative_path` per the table in Planning Gates Context above (`Product` or `Technical`) for use in Step 6b.

Glob for existing artifacts:

```bash
ls {spec_dir}/prd.md {spec_dir}/frd.md {spec_dir}/edd.md 2>/dev/null
```

If none exist → stop:

```text
No artifacts found. Run /spec-draft first.
```

---

## Step 2: Select Artifact

**If argument provided** (e.g. `/spec-notion-sync prd`) → validate it is one of `prd`, `frd`, or `edd`. If not, stop:

```text
Unknown artifact "{argument}". Valid options: prd, frd, edd.
Usage: /spec-notion-sync [prd|frd|edd]
```

Otherwise use it directly. Skip asking.

**If only one artifact exists** → confirm with the user rather than asking (follow the ask-user-question skill pattern):

```text
Question: "Found one artifact: {artifact}. Sync this to Notion?"
Header: "Confirm sync"
Options:
  1. "Yes, sync {ARTIFACT}"
  2. "Cancel"
```

**If multiple artifacts exist and no argument** → ask (follow the ask-user-question skill pattern):

```text
Question: "Which artifact would you like to sync to Notion?"
Header: "Artifact"
Options:
  1. "PRD" — Product Requirements Document
  2. "FRD" — Functional Requirements Document
  3. "EDD" — Engineering Design Document
```

Set `artifact` to the selection (lowercase: `prd`, `frd`, or `edd`).

Read the artifact file at `{spec_dir}/{artifact}.md`. If it is empty → stop:

```text
Artifact is empty. Nothing to sync.
```

## Step 2b: Build Sync Body (artifact-aware, template-mapped)

Create an in-memory variable `sync_body` that will be uploaded to Notion.

Format mapping templates are stored as separate files under:

- `${CLAUDE_SKILL_DIR}/references/format-mappings/default.md`
- `${CLAUDE_SKILL_DIR}/references/format-mappings/edd.md`

Choose template by artifact:

- `edd` → `references/format-mappings/edd.md`
- `prd` and `frd` → `references/format-mappings/default.md` (for now)
- any future artifact-specific format can be added as a new mapping file without editing this skill flow

Read the selected mapping template and build `sync_body` accordingly:

- **Default mapping (`prd`, `frd`)**: use artifact markdown body as-is (frontmatter removed).
- **EDD mapping (`edd`)**: normalize into canonical Faire Design Doc structure per `references/format-mappings/edd.md`.

Never write normalized content back to `{spec_dir}/{artifact}.md`; normalization is for Notion sync output only.

---

## Step 2c: Initialize Comments Archive Variables

Initialize:

- `comments_archive_body = ""`
- `comments_snapshot_path = ""`
- `comments_snapshot_count = 0`
- `existing_comments_archive_body = ""`
- `merged_comments_archive_body = ""`

These are used during Step 5b (update existing page) to preserve Notion discussion context before content replacement for **all synced artifacts** (`prd`, `frd`, `edd`).

---

## Step 3: Check Existing Mapping

Check for an existing mapping at `{spec_dir}/.local/notion/mapping.json`.

**Mapping schema** — stores enough for update-in-place re-syncs:

```json
{
  "prd": {
    "parent_page_id": "def456",
    "page_id": "abc123",
    "page_url": "https://notion.so/...",
    "last_synced_at": "2026-03-17T10:30:00Z"
  }
}
```

**If mapping exists for this artifact with a `page_id`:**

1. Validate the page still exists: call `notion-fetch` with the stored `page_id`.
2. **If page found** → ask (follow the ask-user-question skill pattern):

   ```text
   Question: "A Notion page exists from the last sync. Updating it preserves comment threads."
   Header: "Re-sync options"
   Options:
     1. "Update existing page (comments preserved)" — {page_url}
     2. "Create a new page instead"
     3. "Cancel"
   ```

   - "Update" → use stored `page_id` and `parent_page_id`, skip to Step 5b
   - "New page" → continue to Step 4
   - "Cancel" → exit

3. **If page not found (deleted or inaccessible):**

   ```text
   The previously synced Notion page could not be found (it may have been deleted).
   Treating this as a fresh sync.
   ```

   Continue to Step 4.

**If no mapping for this artifact (or mapping has no `page_id`)** → continue to Step 4.

---

## Step 4: Select Page Location

Ask the user where to create the Notion page (follow the ask-user-question skill pattern):

```text
Question: "Where should the Notion page be created?"
Header: "Page location"
Options:
  1. "Under a Notion page I'll provide" — Paste a Notion URL; synced page will be a child
  2. "Search by title" — Search Notion for a page by name
```

**If "Under a Notion page I'll provide":**

1. Ask for the URL
2. Extract the page ID from the URL (last segment of the path, stripping dashes)
3. Validate with `notion-fetch` — if inaccessible, show "Could not access that page. Check URL and permissions." and re-ask

**If "Search by title":**

1. Ask for a search query
2. Call `notion-search` with the query
3. Present results as a numbered list with titles and URLs
4. Ask user to select one

Set `parent_page_id` from the selected page.

**Safety check:**

Read the selected artifact file's frontmatter `references:` field. Extract all Notion page IDs from those URLs.

Check both:

- Is `parent_page_id` in the references set?
- Is the page_id of the selected parent (from notion-fetch) in the references set?

If either matches → **block by default** (follow the ask-user-question skill pattern):

```text
Question: "This page is referenced as input context for this spec. Writing here could overwrite source material. Proceed anyway?"
Header: "Safety check"
Options:
  1. "No, choose a different location" (Recommended)
  2. "Yes, create child page here anyway"
```

If user selects "Yes" → proceed. If "No" → re-run Step 4.

---

## Step 5a: Create Notion Page (first sync or "new page" chosen)

1. Read artifact file, strip YAML frontmatter (content between the first `---` and second `---` markers)
2. Get current timestamp: `date -u +"%Y-%m-%dT%H:%M:%SZ"`
3. Build page title: `[SDD Sync] {ARTIFACT_UPPER}: {spec_name}`
   - Example: `[SDD Sync] PRD: Brand False OOS Nudge`
4. Prepend a **callout block** as the first content block (not plain text):

   ```json
   {
     "type": "callout",
     "callout": {
       "rich_text": [
         {
           "type": "text",
           "text": {
             "content": "This page is auto-synced from SDD spec {spec_id}. Do not edit directly — changes will be overwritten on next sync. Comments are welcome.\nLast synced: {timestamp}"
           }
         }
       ],
       "icon": { "type": "emoji", "emoji": "{random_emoji}" }, // pick one at random from: 📄 📝 🗒️ 📑 🗂️ 📊 🔖 💡 🧩 🎯
       "color": "yellow_background"
     }
   }
   ```

5. Call `notion-create-pages` with:
   - `parent_page_id`: from Step 4
   - `title`: page title from step 3
   - `content`: callout block + `sync_body`

If creation fails → show the error, note that the local artifact is unchanged, do NOT write mapping. Stop.

On success → set `page_id` and `page_url` from the response. **Only then** proceed to Step 6.

---

## Step 5b: Update Notion Page (re-sync to existing page)

1. Read artifact file, strip YAML frontmatter.
2. Get current timestamp: `date -u +"%Y-%m-%dT%H:%M:%SZ"`
3. Warn the user:
   ```text
   Note: Inline Notion comments (attached to specific text) will be lost — updating replaces all page content, which removes block-level comment anchors. Page-level comments are preserved.
   ```
4. Preserve comment context before update (best effort): follow `${CLAUDE_SKILL_DIR}/references/comments-archive.md` in full — fetch existing page content to extract any prior `# Comments Archive` section into `existing_comments_archive_body`, fetch discussions (`notion-get-comments`, falling back to `notion-fetch` with `include_discussions: true`), snapshot them to `{spec_dir}/.local/notion/comments/comments-{artifact}-{timestamp}.json`, build `comments_archive_body` (with fallback text if none found or fetch fails — do not block), then merge with `existing_comments_archive_body` per the reference file's rules into `merged_comments_archive_body`.

5. Rebuild content:
   - Base: updated callout block (new timestamp) + `sync_body`
   - Append `merged_comments_archive_body` at the very end of the page for all artifacts (`prd`, `frd`, `edd`)
   - Use the same callout structure as Step 5a, with the new timestamp.
6. Call `notion-update-page` with:
   - `page_id`: from stored mapping
   - `content`: updated callout block + `sync_body` + comments archive

If update fails → show the error and offer fallback (follow the ask-user-question skill pattern):

```text
Question: "Update failed: {error}. Would you like to create a new page instead?"
Header: "Update failed"
Options:
  1. "Yes, create a new page"
  2. "Cancel"
```

- "Yes" → run Step 4 → Step 5a
- "Cancel" → stop

On success → use the already-known `page_id` and `page_url` from the stored mapping. Proceed to Step 6.

---

## Step 6: Update Local Mapping

Ensure the directory exists:

```bash
mkdir -p {spec_dir}/.local/notion
```

Read `mapping.json` if it exists, or start with `{}`.

Upsert the entry for this artifact:

```json
{
  "{artifact}": {
    "parent_page_id": "{parent_page_id}",
    "page_id": "{page_id}",
    "page_url": "{page_url}",
    "last_synced_at": "{timestamp}",
    "last_comments_snapshot_path": "{comments_snapshot_path or ''}",
    "last_comments_snapshot_count": "{comments_snapshot_count}"
  }
}
```

Write `mapping.json`.

---

## Step 6b: Sync SDD Spec Registry Row (Notion fallback)

Run this after every successful artifact sync (Steps 1–6) so the [SDD Spec registry](https://app.notion.com/p/faire/SDD-Spec-registry-39c2efb5c25a80e88b6be1a1a30a2c73) row for this spec reflects the latest state. A failure here must not undo or block the artifact sync that already succeeded.

Follow `${CLAUDE_SKILL_DIR}/references/registry-sync.md` in full: compute the row fields from `spec.json` + `mapping.json` (never fabricating unknowns), search the registry before creating to avoid duplicates, never overwrite an existing approval value, and never treat the `New SDD initiative` template page (`39c2efb5c25a8043ab6ceea08d7722b6`) as a row to edit or duplicate — then store the resulting row id/url back into `mapping.json` under a `registry` key.

---

## Step 7: Report

```text
Synced {ARTIFACT} to Notion.

  Page:   {page_url}
  Parent: https://notion.so/{parent_page_id}
  Spec:   {spec_id}
  Synced: {timestamp}
  Comments snapshot: {comments_snapshot_path or "n/a"}

  Mapping: {spec_dir}/.local/notion/mapping.json
  Registry row: {registry_row_url or "not synced — see warning above"}

To re-sync after edits: /spec-notion-sync {artifact}
```

---

## Error Handling

| Condition                               | Action                                                                            |
| --------------------------------------- | --------------------------------------------------------------------------------- |
| No spec found                           | "Run `/spec-init` first." → stop                                                  |
| No artifacts found                      | "Run `/spec-draft` first." → stop                                                 |
| Artifact file is empty                  | "Artifact is empty. Nothing to sync." → stop                                      |
| Notion page inaccessible                | "Check URL and permissions." → re-ask                                             |
| `notion-create-pages` fails             | Show error, note local artifact unchanged → stop                                  |
| `notion-update-page` fails              | Show error, offer to create new page instead (Step 5b fallback)                   |
| Discussion fetch fails during re-sync   | Warn and continue; keep prior archive and append fallback sync note               |
| Previously mapped page deleted          | Inform user, treat as fresh sync → Step 4                                         |
| `mapping.json` is corrupt/unparseable   | Warn: "mapping.json appears corrupt — overwriting with fresh mapping." → continue |
| Registry DB inaccessible or write fails | Warn and continue (Step 6b); artifact sync above is unaffected                    |

---

## Notes on Notion MCP Behavior

Use `notion-official` MCP only (`mcp__notion-official__*`). Install with `faire mcp install claude notion-official` and `faire mcp install cursor notion-official`.

**Exposed Notion tools relevant to rate limiting and safe edits:**

- `notion-update-page` — in-place updates (`update_content` / `replace_content`) without creating a new page.
- `notion-get-comments` — dedicated comments/discussions retrieval (preferred over generic fetch for archive snapshots).
- `notion-fetch` — fallback for page/discussion reads when needed.

**Update-in-place strategy:** First sync creates a page; subsequent syncs update the same page so Notion comment threads remain attached. The mapping now stores `page_id` + `page_url` in addition to `parent_page_id`.

**Rate-limit, WAF, and concurrent-edit strategy (required):** follow `${CLAUDE_SKILL_DIR}/references/rate-limit-strategy.md` for every Notion write in this skill — serial writes, full-page updates over micro-edits, per-page locking, retry/backoff, and manual-fallback guidance when WAF blocks persist.

---

## Example Flows

**First sync:**

1. No mapping → Step 4 (pick parent page)
2. Step 5a: create page → get `page_id` + `page_url`
3. Step 6: write full mapping `{parent_page_id, page_id, page_url, last_synced_at}`
4. Step 6b: create registry row (or update if one already exists for this spec) → write `registry` mapping entry
5. Step 7: report page URL + registry row URL

**Re-sync (update in place):**

1. Mapping has `page_id` → `notion-fetch` validates page exists
2. User picks "Update existing page"
3. Step 5b: snapshot comments, append `# Comments Archive` (all artifacts), update page content
4. Step 6: write mapping with updated `last_synced_at` + comments snapshot metadata
5. Step 7: report same page URL + local comments snapshot path

**Re-sync after page deleted:**

1. Mapping has `page_id` → `notion-fetch` returns not found
2. Inform user, fall through to Step 4 as fresh sync
3. Step 5a: create new page, Step 6: overwrite mapping entry
