---
name: holiday-spend-challenge-ledger
description: >
  Investigate why a retailer missed the holiday spend challenge, Grow With Faire,
  GWF, or 5% back sitewide offer. Rebuild spend as a change ledger: each Datadog
  listener tick, the order/edit/cancel/issue that caused it, and whether unit
  price moved. Use for spend-challenge exceptions, missed goal, spend log, spend
  ledger, spend table, credit not issued, tracker disappeared, or a retailer
  token (r_...) from Slack or Mode.
metadata:
  product_area: GROW_WITH_FAIRE
  id: 1029ed48-0dd9-4709-ab38-ef6121be580e
  version: 2
---

# Holiday spend challenge ledger

Input: retailer token (`r_...`). If Slack token and store name disagree, resolve
identity from Snowflake first and build the ledger for the named store.

Spend is counted on **place** (`createdAt`), not ship. Query excludes `CANCELED`
and `PENDING_RETAILER_CONFIRMATION`. `BACKORDERED` counts. Amount is
`summary.retailerItemsTotalAfterDeductionsMinor`.
`totalSpend = orderSpend - returnSpend - issueSpend`. Credit still issues only if
`currentSpend >= targetSpend` on period end + 45 days. `goal_reached_at` is the
first time they crossed the target and stays set if they later drop. V3's 1%
buffer will use that; the credit job does not read it yet.

Do not invent numbers. Do not post to Slack unless asked.

## 1. Identity + enrolment

Snowflake `ANALYTICS.PRODUCTION`:

```sql
SELECT r.TOKEN, r.NAME, e.TOKEN AS ENROLMENT_TOKEN, e.ACTIVE,
  e.TARGET_SPEND_MINOR, e.CURRENT_SPEND_MINOR, e.GOAL_REACHED_AT,
  e.PERIOD_START, e.PERIOD_END, e.ENROLLED_AT, e.LAST_TIP_SEEN,
  e.RETAILER_BALANCE_LEDGER_ENTRY_ID
FROM ANALYTICS.PRODUCTION.GROW_WITH_FAIRE_ENROLMENT e
JOIN ANALYTICS.PRODUCTION.RETAILERS r ON r.TOKEN = e.RETAILER_TOKEN
WHERE r.TOKEN = '<retailer_token>'
```

Goal / final / shortfall come from this row. `GOAL_REACHED_AT` is when they first
crossed; it is not cleared. Null does not mean they never hit for challenges
before the Sept 2026 column — it was not backfilled. Mode, Slack, and this
timestamp are not the spend clock. Datadog is.

## 2. Spend clock (Datadog Flex)

Query, `env:production service:backend-worker`:

```text
"grow with Faire order event listener - spend details for <retailer_token>"
```

Extra fields: `totalSpend`, `orderSpend`, `returnSpend`, `issueSpend` (cents;
scientific notation is still cents). Split the window if the search times out.
Flex only retains recent months — omit missing months; do not invent them.
If the spend logs start after the challenge ended, still figure out close (see
Close vs credit day). Don't fake log rows. Don't use what's on the order today.

`Spend Δ` = this `totalSpend` minus the previous log’s `totalSpend`. Drop `$0` ticks
from the table (footnote them).

## 3. Cause (same Datadog trace)

On the same `trace_id`, message `Processing order event:`. That gives
`events = [BRAND_ORDER_SUBMITTED | EDITED | CANCELED | BACKORDERED | …]` and
`brandOrderToken`. Prefer the same-trace event over timestamp matching.

Then Snowflake:

- `BRAND_ORDERS` + `BRANDS` — token, state, `CREATION_REASON`, `CANCEL_REASON`,
  created/canceled/shipped, `ORIGINAL_SUBTOTAL_CENTS`, brand name
- `BRAND_ORDER_SUMMARIES` — `RETAILER_GROSS_ITEMS_MINOR`,
  `RETAILER_ITEMS_TOTAL_AFTER_ITEM_LEVEL_DISCOUNT_MINOR`,
  `RETAILER_ITEMS_TOTAL_AFTER_DEDUCTIONS_MINOR` (GWF amount)
- `BRAND_ORDER_EDITS` + `USERS` — who edited, notes, discount bps/cents
- `ORDER_ITEM_EDITS` + `ORDER_ITEMS` — old qty → new qty, product, `PRICE_CENTS`,
  current qty, `STATE`. Those current fields are **today**. Close is not today.
  See Close vs credit day.

Join rule: spend log time ≈ event time **and** `Spend Δ` ≈ that order’s GWF amount
(or qty × unit price, or issue amount). For messy negatives, trust the same-trace event.

## 4. Emails (Braze)

Braze uses the **user** token (`u_...`), not the retailer token. Get every user
on the retailer:

```sql
SELECT u.TOKEN, u.EMAIL_ADDRESS, u.FIRST_NAME, u.LAST_NAME
FROM ANALYTICS.PRODUCTION.ACCOUNT_USERS au
JOIN ANALYTICS.PRODUCTION.USERS u ON u.ID = au.USER_ID
JOIN ANALYTICS.PRODUCTION.RETAILERS r ON r.ID = au.RETAILER_ID
WHERE r.TOKEN = '<retailer_token>'
```

Only check two emails: **Goal Reached** and **Credit Issued**. Find their
canvases:

```sql
SELECT API_ID, NAME
FROM ANALYTICS.BRAZE.CHANGELOGS_CANVAS_SHARED
QUALIFY ROW_NUMBER() OVER (PARTITION BY API_ID ORDER BY TIME DESC) = 1
  AND (NAME ILIKE '%Spend Challenge%Goal Reached%'
    OR NAME ILIKE '%Spend Challenge%Credit Issued%')
```

For each user, check `ANALYTICS.BRAZE.USERS_MESSAGES_EMAIL_SEND_SHARED` (sent)
and `USERS_MESSAGES_EMAIL_DELIVERY_SHARED` (delivered). Filter by
`EXTERNAL_USER_ID`, `CANVAS_API_ID`, and a `TIME` window of a few days (epoch
seconds), or the query times out. Goal Reached: around `goal_reached_at`.
Credit Issued: around credit day.

## Output

Your reply is the ledger and nothing else. Don't open with a verdict, don't
explain what you queried, and don't shorten it into a summary.

The ledger has five parts, in this order:

1. **Summary line.** Who they are, goal, final, shortfall, last tip, whether
   they got credit, and `goal_reached_at`.
2. **Close vs credit day.** Were they over when the challenge closed? Did they
   drop under later, and when? Which dates do the Flex logs cover?
3. **Table.** One row per Datadog log where spend changed.
4. **How they missed.** Peak, each drop and why, final. Then a line on the $0
   logs and returns.
5. **Emails.** Whether the Goal Reached and Credit Issued emails were sent.

### Example

This is the Delaware Museum ledger, cut short in the middle. Yours should look
like this, with every row filled in.

**Delaware Museum of Nature and Science** (`r_6nn0e7xua7`). Enrolment `gwfe_mabux268sg`: goal **$29,200**, final **$28,806.99**, short **$393.01**. Last tip `FinalDaysHitGoalTip`. No credit. goal_reached_at unset.

They **were over** at challenge close (Jun 30 19:13 UTC, $29,720.20) and fell under on Jul 8. Flex logs start Jun 17; April–Jun 16 is not in Flex.

| UTC          | Spend Δ                   | Running        | What changed                                                          | Price change                                                                                                             |
| ------------ | ------------------------- | -------------- | --------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------ |
| Jun 17 18:07 | _(opening Flex snapshot)_ | $18,972.94     | Brand edit `boe_224kpt7egm` Spunky Pup `bo_467jsxvzp4` (Gracie Myers) | Original **$111.20 → $62.60**. Remaining: Turtle chews 4×$5.65, Sea Shell 4×$5.00, Whale 4×$5.00. Unit prices unchanged. |
| Jun 18 15:10 | **+$318.00**              | $19,290.94     | Placed `bo_z4cdv4nuyz` Heebie Jeebies USA                             | Full price $318.00. No discount.                                                                                         |
| …            | …                         | …              | _(every change in between)_                                           | …                                                                                                                        |
| Jun 28 22:57 | **+$225.00**              | **$29,307.44** | Placed `bo_2yy52sxr3q` Love and Repeat                                | Full price $225.00. First time **over** $29,200.                                                                         |
| Jun 29 17:00 | **−$25.00**               | $29,282.44     | Brand out-of-stock edit `boe_ctgbvwdeyk` Texas Toy (Ryan Shulman)     | Unit **$25.00 unchanged**. Velociraptor Skeleton Brick Kit 1→0. Still over.                                              |
| …            | …                         | …              | _(every change in between)_                                           | …                                                                                                                        |
| Jul 8 02:19  | **−$225.00**              | **$29,122.99** | Love and Repeat `bo_2yy52sxr3q` canceled, out of stock                | Unit **$3.75 unchanged**. Gummy Bear 24×$3.75 + Jelly Fish 36×$3.75 = $225.00 removed. **Under** by $77.01.              |
| …            | …                         | …              | _(every change in between)_                                           | …                                                                                                                        |
| Jul 28 21:00 | **−$206.00**              | **$28,806.99** | Paxton's `bo_9eh74wcap8` auto-canceled, order stuck with the brand    | Unit prices unchanged. Full **$206.00** removed. Final total.                                                            |

**How they missed:** peak **$29,720.20** → issues −$9, −$356.08, −$7.13, Love and Repeat out-of-stock cancel −$225, bamboo issue −$110, Paxton's cancel −$206 → **$28,806.99**.

The listener also logged **$0** changes (edits and orders after the window, and the US Toy backorder cancel that was already excluded). Returns stayed **$0** the whole time; the Jul 6 and Jul 23 drops are **approved issue reports**, not returns.

### Summary line

Start the reply with the bold retailer name. Take the numbers from the
Snowflake enrolment row.

### Close vs credit day

Say **were over** or **were not over** at close, with the time and running
total. If they dropped under later, say when. Then say when Flex logs start and
which dates are missing.

If the spend logs include close, use that number.

If the spend logs start after the challenge ended, don’t use what’s on the order
today. That number is today, not close.

Look at what happened **after** the challenge ended:

- Was on the order at close, then damaged, canceled, or qty went down → add it
  back.
- Showed up after close (new order, more qty, higher price) → take it off. It
  was not at close.
- They canceled an order that was placed after close → do not add that order
  back. It never counted.

Qty can go up or down. Don't treat every qty change as a removal.

The live order tables only show today. If you need the old numbers, use
`ANALYTICS.KINESIS.ENTITY_CHANGE_LOG` for `brand_order_summaries`, `order_items`,
and `brand_orders`. Filter `table_name`, the numeric id (not the token), and
`changed_at`. The spend field is `retailerItemsTotalAfterDeductionsMinor`. Don't
fake spend-log rows.

### Table

Use these five columns and no others. Put it in the reply as a normal markdown
table, not inside a code block.

- The first row is the first Flex log. Its Spend Δ is _(opening Flex snapshot)_.
- After that, add a row for every Flex log where spend changed, through credit
  day. Don't skip any. If Flex only has a few changes, the table is short —
  that's fine.
- Leave out logs where spend didn't change. Mention them under part 4.
- Don't add rows for dates Flex doesn't cover, even if Snowflake shows orders
  then.
- If you look up an order for close, use what it counted that day, not what is
  on it today. Add back things that left after close. Take off things that
  showed up after close. Don't add back an order that was placed after close
  and later canceled.
- **UTC:** the Datadog log time (`Mon DD HH:MM`), not Snowflake `created_at`.
- **Spend Δ:** bold, signed dollars vs the previous log.
- **Running:** spend after this change. Bold it when it crosses the goal
  (either way) and on the last row.
- **What changed:** who did what to which order, in plain words. Include the
  `bo_…` token, and `boe_…` for brand edits. Don't write event names like
  `BRAND_ORDER_EDITED` or `CANCELED`.
- **Price change:** did the unit price change, or was it qty, discount,
  cancel, or an issue? Don't repeat the running total.

### How they missed

One paragraph: peak → each drop with amount and cause → final.

Then say which $0 logs fired, whether returns stayed $0, and which drops were
approved issues rather than returns.

If they got credit, title it **How they stayed over:** instead.

### Emails

Two lines, one per email: sent or not sent, send time (UTC), delivered or not,
and the address.

Example (Hello Baby Equipment, `r_dbev79tw43`):

- Goal Reached — sent Jun 28 18:03 UTC to `hellobabycanada@gmail.com`.
  Delivered.
- Credit Issued — not sent.
