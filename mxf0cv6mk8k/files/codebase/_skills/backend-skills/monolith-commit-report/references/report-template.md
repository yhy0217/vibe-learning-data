# Report template

Fill in the block below verbatim. **Hard limit: 100 lines.** If you are over, cut
rows from the commit sample, then themes — never add a section back.

The reader is a team lead giving this under 5 minutes. Every line must survive
the question "would a lead act differently because they read this?" Provenance,
validation output, week-by-week trends and query mechanics all fail that test:
the team knows its own work and will spot a wrong theme immediately. Omit them.

Replace every `<...>`. Delete the parenthetical hints. Keep the section order.

```markdown
# Monolith commits — <TEAM> · <START DATE> to <END DATE>

(Dates are the period the data actually covers. If the table's 13-month retention
cut the requested window short, these are the covered dates, not the requested
ones, and the shortfall goes in Caveats.)

**<N> commits.**
**<K> (<Q>%) landed only in services (multi-service goal metric >65%).**
**<M> (<P>%) of monolith commits added code that does not belong in the monolith**

Orders-domain code does belong in the monolith. [Read more about the categorization of orders/non-orders code](https://app.notion.com/p/faire/Changes-to-how-monolith-commits-are-measured-3c12efb5c25a8110aa3ad05572d13f3b?source=copy_link) and submit corrections if your code is miscategorized.

_<P>% = monolith ÷ (monolith + orders) commits. <Q>% = services-only ÷ all
commits except the <n> core/shared-infra ones. Different denominators, so they
don't add to 100%._

(Two ratios, two denominators — see Step 5, and take both from the headline query
rather than from each other. Keep the italic formula line above, filled in with
this run's core/shared-infra count; it is how a reader learns why <P> and <Q> do
not sum to 100. <M> and <K> do not sum to <N> either — core/shared-infra commits
sit outside both numerators.)

<One sentence: the single thing the lead should take away. Name the biggest
monolith driver by module and say whether it is migratable today. Take the module
and its count from the module-ranking query, not from the theme table below — the
theme table cannot rank modules.>

## What the team worked on

(4–8 themes, every commit in exactly one, counts summing to <N>. Sort by
monolith count descending — the top row is the most useful line in the report.
"→ monolith" counts commits with any non-orders monolith code, mixed included.
"Monolith via" is the top one or two Step 6 "monolith via" modules among the
theme's monolith commits — the code that actually ships in the monolith, not where
most of the theme's files sit.)

| Theme              | Commits | → monolith | Monolith via                   |
| ------------------ | ------: | ---------: | ------------------------------ |
| <Theme, 3–6 words> |     <n> |        <n> | <top 1–2 monolith via modules> |

<Optional, max 2 lines: call out any theme that is service-extraction work
landing in a real service, and any that is new feature work going into the
monolith with no migration path today.>

## Monolith commits worth a look

(10–15 rows, stratified across distinct "monolith via" modules rather than taken
off the top of the sort. Mark mixed commits with ⚡. One line each — if a "why"
needs two lines, shorten it, don't wrap it. Link with `pr_number`, not
`pull_request_id`; check one link resolves before publishing. "Monolith via" is
Step 6's module for the commit. "Why monolith" says what ships, by kind:
`backend-code` → the rule that fired inside `backend/`; `loaded-service-module` →
"`<module>` ships in the monolith"; `shared-dependency-only` → "only `<module>`
ships; `<service>` code doesn't"; `orders-code-only` → "only orders code ships;
`<service>` code doesn't"; `nothing-ships-today` → "no changed file ships in
the monolith today".)

| SHA                                                      | Title              | Monolith via   | Why monolith            |
| -------------------------------------------------------- | ------------------ | -------------- | ----------------------- |
| [`<abc1234>`](https://github.com/faire/backend/pull/<n>) | <title, ~50 chars> | <monolith via> | <what ships, ≤12 words> |

## Boundary calls to check

(0–4 bullets, one line each. Only include a call where a lead could plausibly
disagree and the disagreement would move the number. If there are none, write
"None — every commit matched an unambiguous rule." and move on. Never propose a
whitelist edit here; this report does not change the metric.)

- **<module or package>** — <why it is arguable, and which way it currently
  falls>, <n> commits.
- <Required when Step 6 found any: **Shared-dependency-only commits** — <n> commits
  count as monolith only because an edit to <top shared modules> made the release
  tool mark `backend` affected; their <service> code does not ship in the monolith.
  Name `orders-code-only` commits in the same bullet, with their own count.>

## Caveats

(Max 5 bullets, one line each. Only ones that affect how the numbers above are
read.)

- Translation-only and translation-bearing commits are excluded entirely, so
  totals run below `git log` for the same window.
- <Required if the coverage gate failed: the table retains 13 months, so this
  covers <actual period> rather than the <requested period> asked for.>
- <Required if Step 6 ran: "Monolith via" is measured against the monolith's
  dependency graph today, so <n> commits whose dependency has since changed show as
  unexplained. If Bazel was unavailable, say instead that "Monolith via" fell back to
  the table's `monolith_modules`.>
- <Anything that materially skewed this particular run.>
```
