# Test spec — pattern examples

Concrete **good / bad** pairs for the conventions in `../SKILL.md` (**spec-testplan**). Use these to remove ambiguity when drafting or reviewing a spec.

---

## 1) Scenario title (new reader)

**Bad** — assumes the reader already knows column numbers and scope:

> `### Scenario 1: EU brand — Cols 1–5 & 7; no Col 6; append-only`

**Good** — states the **user-visible outcome**; ties to spec shorthand only if a glossary exists:

> `### Scenario 1: EU brand — full VAT columns except “tax on commission”`

Rule: someone who has **not** worked on the feature should infer **what** is being proven from the title alone. Put **Col N** detail in steps or in the **glossary** subsection, not in the title unless unavoidable.

---

## 2) Step actions (name the surface)

**Bad** — vague surface:

| Step | Action          | Expected Result        |
| ---- | --------------- | ---------------------- |
| 1    | Inspect headers | Cols 1–5 and 7 present |

**Good** — spreadsheet + row + intent:

| Step | Action                                                                                   | Expected Result                                                                                                                                                     |
| ---- | ---------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1    | In the spreadsheet, select **row 1** (the header row) and read the **rightmost** headers | Headers for merchandise ex VAT through total incl. VAT and retailer VAT appear; there is **no** “Tax on commission” column between total incl. VAT and retailer VAT |

For **CSV / export** flows, say explicitly: open the downloaded **`.csv`** in **Excel**, **Numbers**, or **Google Sheets** when the check is on file content.

---

## 3) Glossary before shorthand (`Col N`, internal keys)

If scenarios or the FR summary use **Col 1**, **FR-002**, **EC-001**, etc., add **`### New columns reference`** (or **`### Glossary`**) **once** under **`## Test Plan`**, **before** `### Shared pre-setup` and the first scenario.

**Minimal example:**

```markdown
### New columns reference (appended after legacy columns)

| Spec # | Plain-language meaning                                         |
| ------ | -------------------------------------------------------------- |
| Col 1  | Merchandise amount excluding VAT (discount rules: FR-003)      |
| Col 6  | Tax on commission (when region + settings require it — FR-002) |
```

Without this, do not use bare **Col N** in scenario **titles**.

---

## 4) `Goal:` vs title + steps

**Redundant** (title and steps already state the outcome):

```markdown
### Scenario 2: US brand — export looks like today (no new tax columns)

- **Goal:** Export identical to pre-feature column set.
```

**Tighter** — omit **Goal**; keep **FRs covered** and the step table:

```markdown
### Scenario 2: US brand — export looks like today (no new tax columns)

- **Primary actor:** Brand admin — **FX-B1** (map to `BRAND_1_TOKEN` from `/data-seeding` `.env` for your bundle)
- **FRs covered:** FR-001 Sc2
```

Keep a **Note:** when you need escalation, reproducibility, or OQ caveats (e.g. “if cents disagree with Finance fixture while OQ-001 is open, escalate as spec/product”).

---

## 5) Consistent scenario skeleton

Every scenario should use the **same** structure so some runs are not “table” and others “assertions only”.

**Avoid** — assertions floating without a table:

```markdown
**Assertions:** No appended tax columns; legacy column count unchanged.
```

**Prefer** — always a **Step / Action / Expected** table (even one row):

| Step | Action                                                                               | Expected Result                                                         |
| ---- | ------------------------------------------------------------------------------------ | ----------------------------------------------------------------------- |
| 1    | In **row 1** of the downloaded CSV, count columns and read the last few header names | No appended VAT columns; column set matches pre-feature baseline for US |

---

## 6) Scope summary (two layers)

**Layer A — feature** (what ships for users / brands):

> The Brand Portal **payout CSV** (… **Orders → Payouts → Export CSV**) gains **extra columns at the end** for … **US** brands see **no** new columns; legacy columns stay in order.

**Layer B — validation** (what QA is doing):

> We’re checking that the CSV includes the new columns in the **right order** and **values** per brand/region on **staging**, mapped to **FR-001–FR-011**.

---

## 7) Assumptions / unknowns (plain language)

**Bad** — jargon-only:

> Until OQ-001/OQ-002 close, treat absolute monetary checks as conditional on signed-off fixtures.

**Good** — what to do:

> **Open product questions (OQ-001 / OQ-002):** … Don’t insist the CSV matches an arbitrary “expected” dollar amount unless you’re using a **specific test order** Finance/PM approved. **Do** still verify **math between columns** the FRD defines.

---

## 8) FR Coverage — summary-first; matrix optional

**Summary table** — prefer a **plain-language** second column and scenario shorthand with a **legend**:

```markdown
**Legend:** **S1** = Scenario 1, … **S11** = Scenario 11.

| FR ID  | What it means (see New columns reference)             | Primary scenario(s)             |
| ------ | ----------------------------------------------------- | ------------------------------- |
| FR-002 | Whether “tax on commission” (Col 6) appears and where | S1, S3, S4 (when Col 6 applies) |
```

When **Gherkin** (`.feature`) is in scope, **append** rows to the **same** Summary table
**after** all FR rows—stable **`GH-*`** refs, **`Gherkin:`** + scenario title in column 2,
**`S*`** or **`Deferred — …`** in column 3:

```markdown
| FR ID / ref | What it means                                                         | Primary scenario(s)                                           |
| ----------- | --------------------------------------------------------------------- | ------------------------------------------------------------- |
| FR-001      | …                                                                     | S1                                                            |
| GH-001      | Gherkin: _Retailer sees nudge when OOS is false_ (`checkout.feature`) | S2                                                            |
| GH-002      | Gherkin: _No nudge when inventory is unknown_                         | Deferred — needs fixture brand with unknown stock (see Scope) |
```

**Matrix** (scenario × FR checkmarks): **optional**. Omit when the summary + each scenario’s **FRs covered** are enough—avoids duplication and drift. Include when the team explicitly wants dense traceability (e.g. release audit).

---

## 9) “Beyond FR-###” callout

When the test spec includes checks that are **not** rows in the FR summary (API parity, **EC-\***, **BR-\***, optional paths), add a short subsection so QA does not think those were invented without intent:

```markdown
**Beyond FR-001…FR-011 (still in this test spec)**

- **Optional API parity** (`GET …` same session as Portal) — not its own FR-### row.
- **EC-004** — empty export window; covered in **Scenario 8**.
```

---

## 10) Verbosity line at top (optional)

When using **compact** mode for the whole doc, you may place one line **immediately after** the H1 title (before **`## Scope and Sources`**):

```markdown
**Verbosity:** Compact for export/column checks.
```

This sets expectations before the reader hits shared pre-setup.

---

## 11) Publishing to Notion via MCP (agents)

**Bad** — only writing a local `.md` file when the user asked for a Notion page, or
calling a non-existent MCP server id (e.g. assuming `notion` instead of the workspace’s
registered name).

**Good** — use the Cursor workspace Notion MCP (`plugin-notion-workspace-notion` in
`shared-eng`): `notion-fetch` to read hub + PRD/FRD/EDD, then either `notion-create-pages`
with `parent: {"type":"page_id","page_id":"…"}` and Notion-flavored Markdown **content**
(title lives in `properties.title`, not as `#` in the body), or **`notion-duplicate-page`**
on an existing spec under the same hub followed by `notion-update-page` when the body is
already in Notion and you mostly need a fresh page + title.

**Tip:** For API paths in Notion body text, escape curly braces (e.g. `\\{brand_token\\}`)
per the Notion-flavored Markdown rules (fetch `notion://docs/enhanced-markdown-spec`).
