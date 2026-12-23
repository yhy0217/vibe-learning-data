# Linear ticket

One ticket per triage unit on team **Mobile E2E**: one per crash group, one per non-crash failed
flow. Run the duplicate check first, every time.

## Duplicate check (before create)

**Mandatory before every `save_issue`.** Do not create if an open duplicate exists. Skipping this
step is a hard failure of the routine.

Search Linear team **Mobile E2E** only (`list_issues`, open / not Done / Canceled / Duplicate /
resolved). Prefer a **title** query first, then fall back to broader text search.

**Single-flow tickets** match when all of these hold:

1. Title matches **this app's** prefix for **this** platform **and** the flow name (accept both
   `18_orders_list_test` and `orders_list_test`; strip the numeric prefix when matching):
   - **Brand:** title contains `[E2E][<iOS|Android>][Brand]`.
   - **Retailer:** title contains `[E2E][<iOS|Android>]` and does **not** contain `[Brand]`.
   - **mWeb:** an mWeb ticket only matches titles containing `[mWeb]`; a native ticket only matches
     titles without it.
2. Same primary **class** (e.g. `Test interaction → unintended overlay`), or the title's class
   segment matches.
3. Same **failure signature** in title or description:
   - Default: same failed selector / overlay id+copy / same product error (not merely the same flow
     name).
   - **XP coverage gap:** same **setting key** + same structural delta.
   - **Backend issue:** same endpoint/error class.

**Crash groups** match an open ticket when:

1. The app prefix rules above hold (flow name not required), and
2. The title contains `App crash:` with the same crash signature, **or** the ticket is an older
   single-flow `Client regression` ticket whose description names the same crash signature (same
   exception type + same top in-app frame).

If **any** open issue matches → **reuse** that URL. Do **not** create a second ticket. Still post
the triage reply in **this** thread with the reused URL.

When reusing a crash ticket, add a Linear comment (`save_comment`) with this upload URL, branch, and
each affected flow (`run_id`, Maestro flow URL, E2E token, Datadog link), so the ticket keeps a full
list of affected flows.

- Same flow / signature on the **other** platform is **not** a duplicate — create a new ticket.
- Same flow name in the **other app** (e.g. `login_test` exists in both Retailer and Brand) is
  **not** a duplicate — create a new ticket.
- Ambiguous candidates: prefer **reuse** of the newest open match over creating another ticket.
- Not found after title + text search → create as below.

## Rules

Standalone. Do not say "same as US" / "same as the other flow." Do not include a "Not done" section.

## Labels (required)

- **Always** include `bug` on every ticket you create, even when Product Area is unmatched/missing.
  Do not omit it. Do not substitute another label for it.
- Platform label: `Android E2E` or `iOS E2E` (from `Repo:`).
- Workspace Product Area label matching the YAML `tags:` `product-area-*`. Examples:
  - Retailer: `product-area-CHECKOUT` → `Checkout (Product Area)`; `product-area-ORDERS` →
    `Retailer Order Management (Product Area)`; `product-area-CART` → `Cart (Product Area)`.
  - Brand: `product-area-BRAND_ORDERS` → `Brand Orders (Product Area)`;
    `product-area-BRAND_MESSENGER` → `Brand Messenger (Product Area)`; `product-area-INVENTORY` →
    `Inventory (Product Area)`; `product-area-AUTH` → `Authentication (Product Area)`.
- **Always** set Product Area from the YAML tag. Do **not** override from intermediate screens. Do
  not invent an area.
- **Crash group:** add the Product Area label for each affected flow's YAML tag (deduplicated).
- No matching Product Area label: file with `bug` and the platform label only, and write
  `unconfirmed: Product Area unmatched (<tag or missing>)` on the ticket and in Slack.

## Title

| Ticket              | Retailer                                                                             | Brand                                                                                       |
| ------------------- | ------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------- |
| Single flow, native | `[E2E][<Android\|iOS>] <flow> — <class>`                                             | `[E2E][<Android\|iOS>][Brand] <flow> — <class>`                                             |
| Single flow, mWeb   | `[E2E][<Android\|iOS>][mWeb] <flow> — <class> — Frontend (mWeb page)`                | `[E2E][<Android\|iOS>][Brand][mWeb] <flow> — <class> — Frontend (mWeb page)`                |
| Crash group         | `[E2E][<Android\|iOS>] App crash: <crash signature> — Client regression (<n> flows)` | `[E2E][<Android\|iOS>][Brand] App crash: <crash signature> — Client regression (<n> flows)` |

## Section order

0. **Owner** — mWeb single-flow tickets only, first line of the description:
   `Owner: Frontend team. The failed step is on an mWeb page rendered inside the in-app WebView (<container id or WebView screen>, <page URL / title if shown in the hierarchy>). Frontend is responsible for the fix; mobile owns only the native WebView container and navigation into it.`
1. **Identity** — **App** (Retailer / Brand), Maestro URL / `run_id`, YAML path, error string and
   cloud error, app package / bundle id and version; smoke slot / `env` remap; **flow product-area
   tag** + **failure surface** (`native` / `mWeb`) separately.
   - Crash group: an **Affected flows** table, one row per flow: flow name, `run_id` + Maestro flow
     URL, YAML path, last step before the crash, screen at crash, product-area tag, E2E token,
     Datadog link.
2. **Expected / Actual**
   - Crash group: one shared Actual (crash signature, exception / signal, message or termination
     reason, top in-app frames), plus each flow's last step before the crash.
3. **RCA** — class + priority (for Client regression, also its type); previous smoke result (per flow for a crash group); culprit commits
   if funnel step 8 applied.
4. **Suggested fix**
5. **Logs** — Datadog link + E2E token + native HTTP around the fail.
   - Crash group: crash log file name and faulting-thread stack once; Datadog link + token per flow
     are in the Affected flows table.
6. **Settings** — this run's overrides + pin state, catalog membership, GitHub PR / `merged_at` if
   gated. Crash group: one block; note any flow whose overrides differ.

Attach Maestro flow, upload, and Datadog URLs as Linear links (crash group: every affected flow).
Prefer durable dashboard URLs over short-lived signed archive URLs.

## Suggested fix by class

Keep this light. Name the issue and a direction. Downstream owns the YAML / product change.

**Client regression (Urgent for crash and serialization / parsing; High otherwise):** Name the exception / broken path, the tap that fired, and the
route/class that failed. Keep the assertion. If stale test: say the product path changed; update
YAML. If funnel step 8 ran, name the suspect commits/PRs.

- Crash group: name the crash signature once, list the flows it broke, and name the suspect
  commits/PRs. Fixing the crash is the fix; do not suggest YAML changes for crashed flows.

**Test interaction (High; smoke remap is Urgent):** Name the missed control. Suggest a light interaction fix. Do not
hand-write a full wait/scroll recipe.

- Smoke remap: name the smoke `env` slot vs standalone data template. Suggest remapping to a matching
  slot or aligning the smoke template. Do not weaken the assertion. For Brand, do not suggest adding,
  removing, or reordering brand/product entries in the smoke template; suggest editing that slot's
  data in place or moving the flow to a matching slot.
- Unintended overlay: name the overlay (id + copy) and that it blocked the failed selector. Flag
  only. Do not decide assert vs bypass.

**XP coverage gap (High):** Always list **both** options. The engineer on the ticket picks one.

1. Cover both branches. Two flows (or one flow with two override files). Treatment: pin on and walk
   that UI. Control: pin off and walk that UI. Keep selectors aligned to each branch.
2. Pin one branch and keep YAML aligned to it. The other arm stays uncovered until someone adds it.

Do not suggest only pinning treatment. If the setting is not in this app's catalog, say so: mobile
cannot override it; the YAML must walk or skip the extra screen. Warn if pinning control while the
XP is ramping toward 100%.

**Backend issue (Medium):** Escalate the endpoint, query, and token. Keep the assertion. HTTP 200
with a missing field, or a field the first-time seed must not have, is still backend.

**mWeb surface (any class):** State that Frontend owns the fix for the mWeb page, then give the
class-specific direction above. See [mWeb surface](mweb-surface.md#what-changes-for-an-mweb-failure).
