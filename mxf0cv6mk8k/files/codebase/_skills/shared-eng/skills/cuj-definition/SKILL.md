---
name: cuj-definition
description: >
  Defines what counts as a Critical User Journey (CUJ) at Faire, generically —
  not tied to any one repo's file layout. Use when asked "what is a CUJ", "is
  this a CUJ", or "does this touch a CUJ", or when another skill needs a
  canonical CUJ definition.
metadata:
  product_area: AI_TOOLS
  id: f9843c37-5b13-4942-b0c8-3ec48113da96
  version: 2
---

# What is a Critical User Journey (CUJ)?

A Critical User Journey is one of Faire's most important end-to-end flows —
the path a retailer, brand, or internal team takes toward a goal that matters
enough that breaking it has outsized impact. A CUJ is made of ordered
**actions**. Some actions have **breakouts** — multiple entry points into the
same action (product page vs. brand page are both `Add to Cart`).

A journey is critical by **volume** and **importance** (GMV, trust, CSAT,
NPS, product quality) — not by diff size.

## Source of truth

The live list is in Notion. Query it; do not memorize it or invent a
substitute.

- [Critical User Journeys](https://app.notion.com/p/67adda1cea054f5d8aae170ee23fed15)
  (context)
- [Critical User Journeys database](https://app.notion.com/p/8db5c4ddeb064f0b81abced8abfae5ec)
  (name, priority, goal, who it's for, surfaces)

Query database `8db5c4ddeb064f0b81abced8abfae5ec` directly. Do not rebuild the
list from workspace search. If you only have page tools, open
`67adda1cea054f5d8aae170ee23fed15` and follow its links.

`Priority`: `Top 3` and `Top 11` are critical. `Non-critical` is tracked but
not treated as a CUJ.

Can't reach Notion → membership is **unknown**, not `no`. Callers treat
unknown as "possibly a CUJ."

A repo's own tags or maps are not this list. Ignore them unless a skill you
already have tells you to use them.

## "Is this a CUJ?"

1. Does the changed code run in the request or render path for a `Top 11` journey? → yes, regardless of diff size.
2. Internal tooling only, no effect on those journeys? → no. Risk is a
   separate question.
3. Ambiguous (shared library, auth used by CUJ and non-CUJ flows)? → treat as
   a CUJ and say so.
