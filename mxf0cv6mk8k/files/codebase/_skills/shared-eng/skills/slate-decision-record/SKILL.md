---
name: slate-decision-record
description: |
  Creates a new Slate Design Systems decision record entry in Notion. Supports two input modes:
  (1) pass a Slack thread URL or channel/timestamp to digest the conversation into a decision record,
  or (2) talk through the decision conversationally and have the record written to Notion.
  Use when documenting architecture decisions, component API choices, token system tradeoffs,
  or any team decision the Slate Design Systems team wants to preserve. Triggered by phrases like
  "create a decision record", "log this decision", "add an ADR", "document this choice in Notion".
allowed-tools:
  - mcp__notion__notion-create-pages
  - mcp__notion__notion-fetch
  - mcp__notion__notion-update-page
  - mcp__plugin_slack_slack__slack_read_thread
  - mcp__plugin_slack_slack__slack_read_channel
  - mcp__plugin_slack_slack__slack_search_public_and_private
  - AskUserQuestion
metadata:
  product_area: SLATE_DESIGN_SYSTEM
---

# Slate Decision Record

You are creating a decision record for the Slate Design Systems team at Faire. Decision records preserve the context, rationale, and tradeoffs behind choices the team makes — so future team members (and future you) understand _why_ things are the way they are, not just _what_ was decided.

## Notion database

Target database ID: `2dc2efb5-c25a-80ac-abdf-000b6a310b9b`

If you don't have the database ID, ask the user for it or for a URL to the database, then extract the ID from the URL (the 32-character string after the last `/`).

## Two input modes

### Mode 1: Slack thread

The user provides a Slack thread URL, message link, or channel + timestamp.

1. Use `slack_read_thread` to fetch the full thread
2. Identify: the decision being made, who participated, the alternatives discussed, the rationale chosen, and any open questions or caveats
3. Synthesize the thread into the decision record template — do not quote the thread verbatim, compress it
4. Show the user a preview of the filled record and ask for confirmation or edits before writing to Notion
5. Create the Notion page

### Mode 2: Conversational

The user describes the decision in their own words — freeform notes, off-the-cuff thinking, or a structured summary.

1. Ask targeted follow-up questions only if critical fields (decision, rationale, alternatives) are genuinely missing — produce a draft first, ask questions after
2. Fill gaps with `[assumption]` markers where you infer context
3. Show the user a preview and ask for confirmation before writing to Notion
4. Create the Notion page

## Decision record template

Use this structure for every record:

```
# Context

*Why is this decision necessary?*

# Decision

*What is the decision?*

# Consequences

*What will happen downstream?*

# Resources

*Support links to specs, messages, etc.*
[If using a Slack message to start, link here]
```

## Notion page creation

Use the Notion MCP to create a new page in the Slate decision records database.

Map the fields as follows:

| Record field  | Notion property         |
| ------------- | ----------------------- |
| Decision      | `Name` (title property) |
| Decision Date | `Date` (date property)  |

Put the full record body (Context through Open questions) as the page content in Notion.

If you are unsure of the exact property names in the database, use `notion-fetch` on the database ID to inspect the schema before creating a new one.

## Guidelines

- **Write for future readers.** Assume the person reading this has no context on the conversation that led to the decision. Be more explicit than feels necessary.
- **Name things specifically.** "The `spacing` token collection in `@faire/slate-tokens`" is better than "the token system."
- **No promotional energy.** Don't editorialize decisions as "great" or "smart." Just document them.
- **Sentence case for all headings.** "Alternatives considered" not "Alternatives Considered."
- **No emoji.**
- **Confirm before writing.** Always show the user the filled template and ask for approval or edits before creating the Notion page.

## Common decision categories

Use these to guide scoping when the input is ambiguous:

- **Component API** — prop names, variant structure, composition patterns
- **Token system** — naming conventions, semantic vs. primitive layers, value decisions
- **Tooling** — build tools, publishing, versioning, codemods
- **Process** — contribution model, review process, release cadence
- **Architecture** — monorepo structure, package boundaries, cross-platform strategy
- **Adoption** — migration approach, deprecation timelines, consumer coordination

## Example

**Input (Slack thread summary):**

> The team debated the need to expand the `Optional` prop on inputs to expand to allow for other types of label markers. The decision was made to update from `Optional` to `Accessory Label`.

**Output record:**

---

**Title:** 'Accessory Label' on Inputs

**Date:** 2026-03-11

# Context

_Why is this decision necessary?_

- The existing `Optional` prop lacked flexibility — the label string was hardcoded with no way to customize it
- Teams needed control over the string value

# Decision

_What is the decision?_

- Renamed prop to `Accessory Label` across all input components
- Prop type is `string` in code, consumers pass whatever text they need
- In Figma, the prop is represented as a boolean that toggles visibility; the string value is editable via the `Accessory Label Text` text property and it defaults to `(optional)`
- String can be changed to any value (e.g. `"Recommended"`) as long as it is consistent within the form and NOT used for hints

# Consequences

_What will happen downstream?_

- Designers can customize the label string in Figma without a code counterpart
- Teams are responsible for ensuring accessory label copy is form-consistent; no validation enforces this

# Resources

_Support links to specs, messages, etc._

- [Slack Thread](https://faire-wholesale.slack.com/archives/C072J0HM04F/p1773239227391839)

---

_End of example._
