---
name: ai-fairey-notion-mcp
description: Use Fairey's Notion MCP tools to search, read, create, and update Notion pages and database entries.
---

# Notion MCP Skill

Use this skill when you need to work with Notion content through Fairey's Notion MCP server.

## When to use

- Find existing docs before writing new content
- Read page content for context or verification
- Create new pages for docs, runbooks, or project notes
- Update or append content to existing pages
- Add records to Notion databases

## Requirements

- Ensure the `Fairey Chatbot` Notion connection has access to the target page.
  - It can be shared directly on the page, or inherited from an ancestor page.
  - If MCP tools cannot read/write a page, verify this connection first.

## Available tools

These tools are registered in `frontend/packages/autobots/autobots-shared/src/mcp/notion.ts`:

- `search_notion` - Find pages/databases by title or content
- `fetch_notion_page` - Read a page's structure and content
- `find_notion_block` - Locate specific blocks in a page
- `create_notion_page` - Create a new page
- `update_notion_page` - Update page metadata or content
- `add_notion_page_content` - Append new content blocks to a page
- `create_database_entry` - Insert a new row in a Notion database

## Recommended workflow

1. Use `search_notion` to find the target page or database.
2. Use `fetch_notion_page` to confirm current state before writing.
3. Use write tools:
   - `create_notion_page` for net-new documents
   - `update_notion_page` for replacing/updating existing content
   - `add_notion_page_content` for additive updates
   - `create_database_entry` for structured tracking
4. Re-read with `fetch_notion_page` (or search again) to verify changes landed.

## Safety guidelines

- Prefer reading first to avoid duplicate pages and accidental overwrites.
- Prefer append (`add_notion_page_content`) when preserving existing notes is important.
- Keep updates scoped and reversible (small, focused edits).
- If page identity is ambiguous, pause and confirm target page/database before writing.

## Practical hints from production usage

- `update_notion_page` with a `children` payload replaces the full page body.
  - Never send partial body content.
  - Re-send the complete page content with only minimal targeted changes.
- There is no block-level update tool; treat body edits as full-document replacements.
- Preserve existing valid content, headings, examples, and context; only fix inaccurate text.
- For append-only audit trails, prefer `add_notion_page_content`.

## Changelog convention (recommended)

When updating docs, use a consistent changelog style:

- Heading: `Changelog` (exact casing)
- Entry format: `YYYY-MM-DD: One sentence factual summary.`
- If missing, append a new `Changelog` section at the end and add one entry.
- If present, append one new entry; do not reformat existing entries.

## Writing style guidance

- Match existing document audience and tone.
- For broad/non-technical docs, preserve business context and rationale.
- For technical docs, keep changes precise and implementation-relevant.
- Avoid meta-commentary (for example "updated by bot"); write only factual content updates.
