# People and ownership lookups

Use these sources whenever a Builder skill must name a **person** for a project role —
Project DRI, Design Review DRI, pod lead, Surface SME, pillar lead — or decide **which pod
owns a surface**. Do not invent names from chat memory or a previous session; fetch fresh.

Two sources, in this order:

1. **Snowflake (Workday)** — who a person is and what team / pod / pillar they sit on. Run
   the worker lookup in [`../../snowflake-mcp/SKILL.md`](../../snowflake-mcp/SKILL.md), which
   also owns the MCP availability probe and its hard stop. Never resolve a person's team from
   Notion search alone, and never from Linear team membership.
2. **Notion** — which pod owns a **surface**, and which person holds a pod **role** (PM,
   Designer, EM, Tech Lead). Workday says what pod someone is on; the roster says what they do
   on it.

When this file and Notion disagree about ownership, Notion wins; when Notion disagrees with
Workday about a person's team, Workday wins.

## Pages and data sources

Fetch / query with Notion MCP at the start of any role-resolution step.

| Source                   | ID / collection URI                                                                                             | Use for                                 |
| ------------------------ | --------------------------------------------------------------------------------------------------------------- | --------------------------------------- |
| Surface Ownership Map    | page `3532efb5c25a8155991ac2c489ce36df` · Surface Inventory `collection://7825985c-98f5-4a38-8433-476fcabcfaf7` | Surface → owning pod + ownership Status |
| Pillar and Pod Structure | page `fdb72ffa13854feba66edac4b65f0e66` · Pod Roster `collection://0fc7d609-cf72-4dba-8a2e-d74a510d1945`        | Who's in each pod/pillar                |

**Pod Roster columns** (people-type): `Product` (PM), `Design`, `EM`, `Tech Lead`,
`Data Science`, `S&A`, `PMM / Marketer`, `UX Research`. Pod name column: `Pillar/Pod`.
Pillar relation: `Pillar`. Historical names: `Former Pod Name`. Filter `"Retired" IS NULL`
and exclude rows whose `Type` is Pillar when resolving a pod (the same DB holds both).

**Caveats:**

- Linear team membership is **not** pod membership — always resolve people from the roster.
- A person can belong to multiple pods (common for Designers). The relevant pod for a project
  is the one that owns the surface in scope.
- Pod names drift; match both the current name and Former Pod Name.
- Known silent alias: `Ads Growth` (Ownership Map) → `Advertiser Growth` (Pod Roster). Ask
  rather than guessing on any other unresolved mapping.
- To find which pod a user is on: run the Snowflake worker lookup
  (`../../snowflake-mcp/SKILL.md`) on their first and last name — email is masked in Workday
  data and never matches — and read `TEAM` / `POD_ASSIGNMENT_1..3`.
  Use the Pod Roster to confirm the pod exists under that name and to read its roles — not to
  discover the person's pod.

**Surface Status** (feeds tier): 🟢 Clean · 🟡 Contested (confirm owner) · 🟠 Fragile ·
🔴 Orphaned. Fragile or Orphaned is at least a Tier 2 signal.

## Role → lookup

| Role to fill                        | How to resolve                                                                                         |
| ----------------------------------- | ------------------------------------------------------------------------------------------------------ |
| **Submitter / current user's pods** | Snowflake worker lookup on their name (`../../snowflake-mcp/SKILL.md`) — `TEAM`, `POD_ASSIGNMENT_1..3` |
| **Project DRI** (Tier 1 / 2)        | Prefer existing Linear project `lead`; otherwise the creator. Confirm they appear on the roster.       |
| **Project DRI** (Tier 3)            | Owning pod's **PM** (`Product` column).                                                                |
| **Design Review DRI** (user-facing) | Owning pod's **Designer** (`Design` column). Exactly one.                                              |
| **Pod lead(s)**                     | Owning pod's `EM` column.                                                                              |
| **Design Director** (Tier 2👀 / 3)  | `Design` column on the **Pillar** row of the owning pod's pillar.                                      |
| **Surface SME(s)**                  | From Surface Inventory / Ownership Map for each surface in scope (and Contested owners when disputed). |
| **Pillar lead(s)**                  | From the Pillar row(s) for the owning (and surface) pillar(s).                                         |
| **Tech Lead** (Direction, Tier 2/3) | Owning pod's `Tech Lead` column when listed; otherwise ask.                                            |

Before naming anyone as a DRI or reviewer, confirm they are still active — the worker lookup's
`ACTIVE_STATUS` / `WORKER_STATUS` is the check; the Notion roster lags departures.

Before naming anyone as a DRI or reviewer, confirm they are still active in the Snowflake
worker lookup (`ACTIVE_STATUS`) — the Notion roster lags departures.

If a required person is absent, ambiguous, or Contested ownership cannot be confirmed: **ask
the user** — never substitute a different person silently. Leave the slot blank and record
the gap under `### Open questions` rather than inventing a name.
