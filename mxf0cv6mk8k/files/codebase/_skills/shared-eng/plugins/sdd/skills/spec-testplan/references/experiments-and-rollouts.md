# Experiments and rollouts

**Surfaces and flows** are grounded via **`references/cross-repo-grounding.md`** (frontend).
**Experiment names and intent** come from **specs first** (`tasks.md`, FRD, PRD, EDD).
**Eppo** is for **live** status when a flag or experiment **already exists** there—many test
specs are written **before** the new feature’s experiment is created in Eppo. That is
**normal**; the test spec should still list keys and planned variants from docs, and say
clearly when Eppo did not apply yet.

## Resolution order

1. **`tasks.md`** — settings, flags, experiment keys, rollout notes, task-level cases.
2. **`frd.md` / `prd.md`** — rollout sections, percentage launches, audience caveats.
3. **`edd.md`** — implementation hooks or backend-driven flags when relevant.
4. **Write what you know into the test spec** — every flag or experiment key from (1)–(3)
   belongs in **`## Environment Setup`**: name, **planned** variants to exercise (from
   docs), and **how** testers will set them when tooling exists (admin, Dev Tools, session,
   etc.). Do **not** wait for Eppo to exist for the primary flag before drafting this.
5. **Eppo when it can help** — use **Eppo** (e.g. **`user-eppo`** MCP when available) to
   confirm **current** status, audiences, and schedules for keys that **do** show up there.
   Often the **new** flag for this feature will **not** be in Eppo at test-spec time: state
   that in **`## Scope and Sources` → Assumptions / unknowns** or **`## Internal notes` → Bounding / traceability`** (e.g. “Primary flag not in Eppo yet—variants per FRD /
   tasks until launch”). For **older** keys on the same surface (from step 6), Eppo may
   still answer—use it when it does.
6. **Other flags on the same surface (web UI)** — for browser flows, do a **frontend pass**
   (see below). This is **not** optional polish; it catches overlapping experiments that
   specs did not name. Record candidates in **Environment** or **`## Internal notes`**, then confirm in
   **Eppo** only for keys that already exist there; otherwise mark **TBD / confirm at run
   time**.

Do **not** invent experiment IDs or assume treatment/control without sources.

## If Eppo cannot answer (tool down, no access, or flag not in Eppo yet)

- You still ship the test spec: every key from **`tasks.md`** and FRD stays in **`## Environment Setup`** with **planned** posture from docs.
- Add **`Assumptions / unknowns`** in **`## Scope and Sources`** (or **`## Internal notes` → Bounding / traceability`**): e.g. Eppo not checked yet,
  primary experiment not created in Eppo, or direct confirmation needed for assignment.
- Ask the user once only if something is **blocking** (e.g. no variant intent in docs at all).

## What to write in the test spec

- **`## Environment Setup`** — subsection or bullets for **experiments / flags**: name, target
  **variant(s)** to test, **how** the tester applies them (admin, Dev Tools, session, staging
  cohort), and **parallel-safe** notes when scenarios cannot share one assignment (see
  `references/scenario-generation.md`, **Hard Rules §5**).
- **`## Test Plan`** — when behavior **differs by variant**, add **separate scenarios** (or
  clearly labeled steps) for **control vs treatment** (or each discrete variant), not a single
  vague “check experiment” row.
- **`## Scope and Sources`** or **`## Internal notes` → Bounding / traceability`** — say whether Eppo was used and what it covered; if the primary
  experiment is **pre-Eppo**, say that plainly instead of implying a live lookup happened.

## Other experiments on the same surface (frontend repo)

Extra flags—not only the ones in your spec—can still change what a tester sees on the same
screen. Use the **frontend** repo to **collect candidates**; use **Eppo** only to **confirm**
keys that **already** exist there.

- **Start from the route or feature folder.** Open the main page or container for this flow.
  Skim imports and child components. Experiments often sit in **parents** (layout, header,
  modals, shared hooks), not only in the leaf UI.
- **Search for flag-style reads in that area.** Use whatever patterns your codebase uses
  (experiment hooks, feature toggles, settings reads, etc.) under that folder. Note every
  **key** on the **render path** from entry to the surface.
- **Check shared shells.** A wrapper that many routes use can change copy, buttons, or empty
  states with a single flag—even if your feature file never mentions it.
- **Read nearby tests.** E2e or integration tests sometimes **force** flags for this flow.
  Those files can read like a short list of “flags we already knew could matter here.”
- **Know the limits.** Code shows **what might run**. For keys **in** Eppo, match before you
  require extra variants. For keys **not** in Eppo yet, list them with **TBD** and who will
  confirm before the test run.
- **Backend can matter too.** If the screen is mostly API-driven, some gates may not show up
  in frontend search. Say so in **Scope** instead of pretending code search was enough.

## Link-first rule

Prefer **names and keys** from specs plus **one-line outcome** of live lookup when you
actually had Eppo data—avoid pasting large Eppo screenshots or exports into the markdown
unless the user asks.
