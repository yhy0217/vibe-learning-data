# Writing XP docs in Notion

The IDs, properties, section titles, blocks, placeholders and the approval rule are in
`.agents/skills/taktile-xp/references/xp-doc-contract.md`. Read that first. This file adds what only a
skill that **writes** the body needs.

Tool names differ per install (they carry a connector prefix); use the Notion **fetch**,
**search**, **query data sources**, **create pages**, **update page**, **get comments**,
**get self** and **get users** tools. Before writing page content, read
`notion://docs/enhanced-markdown-spec` with the fetch tool once per session.

Fetch the data source before the first write and use its schema's exact property names. If a name
in the contract is missing from the schema, **STOP** and tell Ops the database changed — do not guess
a new name.

## Properties this skill sets

| Property                 | Value                                                                                                                                                   |
| ------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `XP Name`                | a normal human name made from the request (e.g. `Sales Book PLI`); never asked for. Ops can rename it before Eng review                                 |
| `Status`                 | `Draft` at creation; `Ops/DS/S&O review` only on the Ops DRI's say-so                                                                                   |
| `Author`                 | the connected Notion user (`get self`), as a one-element array of the user ID                                                                           |
| `Ops DRI`                | the connected Notion user too, unless Ops named someone else (look them up with user search)                                                            |
| `Overall classification` | exactly `Standard`, `Standard + extensions` or `Needs Eng design`: the worst **Reuse** cell in **Approach at a glance**                                 |
| `Taktile flow slug(s)`   | `<xp-short-name>-xp`, with `<xp-short-name>` derived from `XP Name` per the contract; Ops creates the Taktile flow under that name before staging tests |

Set `DS partner`, `S&O partner`, `Target shadow date` and `Target live date` only when Ops gives a
value. Never set
`Eng reviewer`. PR links never go in a property; they go in the Change log's **PR** column, and this
skill does not write them.

## Creating the row

1. Search the data source on `XP Name` (query on the title). An existing row means revise mode, not
   a new row.
2. Create the page with the data source as parent, `template_id` = the default template, and the
   properties above. Pass **no** `content` — the template provides it — and `allow_async: false`
   so the page ID comes back at once.
3. The template applies asynchronously. Fetch the page until its body contains the **Summary**
   heading and the **Approach at a glance** table; wait and retry, up to about a minute. If it never
   arrives, run the update tool's `apply_template` command **once**, with `allow_async: true`, and
   poll the returned task until it reports `succeeded` before fetching again. Never apply the
   template a second time: `apply_template` is asynchronous even with `allow_async: false`, and a
   repeat appends a second copy of the whole body. If the page then holds two copies, or is still
   empty, **STOP** and tell Ops; do not hand-write or delete template content.

## Where this skill writes

| Block                                                                                                                                                                      | This skill                                                                                                |
| -------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------- |
| **Proposed approach** paragraphs, the tables' `e.g.` and `…` rows, **Approach at a glance** (except the **Part** cells), **Open questions & risks**, **Engineering notes** | writes                                                                                                    |
| 🙋 boxes                                                                                                                                                                   | writes Ops' own interview answers, in their words, only after Ops OKs them; never rewrites text Ops typed |
| Any callout other than 🙋 (📢, ⚠️, …, whatever its colour); the 🟢 / 🟡 / 🔴 legend; headings; the Example rows toggle; Reviews                                            | never edits                                                                                               |
| Change log                                                                                                                                                                 | change mode only: adds a row; never fills **Reviewed by** or **PR**                                       |

Within Reviews, the checklists sit inside two toggle headings:
`Ops, DS, & S&O review — before Eng review` and `Eng review`. Ops, DS and S&O tick the first
checklist and Eng the second; never tick either.

From `Approved` on (contract, **After approval**), only change mode edits a **Proposed approach** or
the tables that are part of it, and only after it has added the change's **Change log** row. Revise
mode never runs then. Anything else written after approval goes in **Engineering notes** or a
**Change log** row.

## Editing the body

- **One targeted edit per block.** Use `update_content` with an `old_str` copied exactly from a fresh
  fetch, including the leading tab that callout children carry. Re-fetch before each batch, because
  Ops may be editing at the same time.
- **Fill the visible table, never the Example rows.** Keep the header row and replace **both** the
  italic `e.g.` row and the `…` row with the real rows; leave neither behind. Empty `…` rows look
  identical across tables, so anchor the `old_str` on the header row's last cell plus the rows that
  follow it (e.g. `<td>**Taktile input type**</td>\n</tr>` through the `…` row's `</tr>`). The outcomes
  table under **What happens after Taktile decides** has only a `…` row, and the Example rows toggle
  repeats its header followed by example data, so include the `…` row in the anchor to keep the
  match unique. The **Data in Snowflake** table's last header cell is **Lift**.
- **Approach at a glance.** Edit one row per `old_str`, anchored on that row's **Part** link text
  (e.g. `[What Taktile receives](`) through its `</tr>`; keep the link unchanged. Replace the `e.g.`
  approach, the italic placeholder class and the `-` or empty cells. **Reuse** holds exactly one of
  🟢 / 🟡 / 🔴.
- **Proposed approach.** Replace the italic prompt and the `…` / `*…*` line under each
  `#### 🧩 **Proposed approach**` heading with plain paragraphs (bullets where they help). The prompts
  differ per section, so anchor on the first words of the section's own prompt; never anchor on the
  heading alone, which repeats in all six parts. Rollout & monitoring's approach holds short tables
  (ramp, staging cases, monitoring, switching off): write them with the same table markup the
  template's own tables use.
- **Make each `old_str` unique.** Lines such as `…`, `*…*` and `<td></td>` repeat throughout the
  page; always include a unique neighbouring line in the same `old_str`.
- **🙋 boxes.** Keep the bold labels (**TL;DR**, **What we want**, **Treatment / Control split**, …)
  and replace the italic text after them with Ops' answer.
- **Formatting:** table cells hold rich text only. Outside code, backslash-escape asterisks, tildes,
  backticks, dollar signs, square and angle brackets, braces, pipes and carets (write `\$15k`, not
  `$15k`). Mention people with `<mention-user url="user://<id>"/>`, never as plain `@Name`. Two
  things render wrongly: inline code inside a bold run comes back as four asterisks — bold the words
  around the code instead; and a plus sign between words in a table cell can turn into a bullet —
  write "plus".
- **Nesting:** blocks inside a callout or toggle are indented one tab; a sub-bullet under a bullet
  inside one is indented two.
- After the last edit, fetch once more and check the result (SKILL.md Step 6).
