# How a Taktile XP gets made — the explanation for first-time users

Say this in your own words, in under ten lines. Keep the two phases and the two gates; skip detail
they did not ask for. The **Taktile XP Hub** in Notion has the same overview and the setup steps.

**Phase 1 — agree what we want (a Notion doc).**

1. You describe the idea, and link any Ops pre-work doc (sizing, DS buy-in on the population).
   Claude checks what already exists in the code and what would be new.
2. Claude drafts the XP doc in the **Taktile XP Requests** database. It looks up what it can and
   asks you only what you know: which retailers this covers, and anything the build can't work out
   on its own.
3. You check your 🙋 boxes and work through the Ops, DS, & S&O review checklist under Reviews with
   your DS and S&O partners. When all three of you have signed off, the doc moves to
   `Ops/DS/S&O review` (Claude can set that for you). Then you set it to `Eng review`. The Taktile
   flow doesn't need to exist yet; it's needed before the staging tests.
4. An engineer reviews the whole doc. Each part shows whether it reuses what exists (🟢), is a small
   extension (🟡) or is new (🔴). For a 🔴 part, the doc already holds a recommended approach and the
   alternatives considered; you and the engineer iterate on it in comments and edits. When everyone
   agrees, Eng sets the doc to `Approved`.

**Phase 2 — build it (stacked PRs).**

1. You ask Claude to build the approved doc. Claude opens a short stack of small PRs (settings,
   wiring, eligibility, trigger, actions) and an engineer code-reviews them. Nothing merges without
   Eng.
2. After merge, Claude walks you through staging tests and the go-live flips one at a time, with a
   check after each. The Hub's **How an XP is switched on** explains shadow and live mode.

**Two rules that never bend:** Claude builds only what Eng has approved — a doc that is `Approved`,
or already `Building` or `Live` with each later change in its change log and reviewed by Eng — and
it builds a 🔴 part exactly as its approved approach says; anything left open goes back to Eng.
Changes to an approved or live XP go through the same doc — a change-log row first, Eng reviews it,
then the build.
