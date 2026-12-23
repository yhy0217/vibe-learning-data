---
name: analyze-decagon-conversations
description: >
  Analyze Decagon (AI Virtual Assistant) conversations from Snowflake to identify
  customer pain points, contact drivers, CSAT issues, escalations, and policy friction.
  Use when asked about customer pain points, Decagon analysis, contact drivers,
  CSAT analysis, chatbot escalations, support conversation trends, CX analytics,
  or querying ANALYTICS.DECAGON.CONVERSATION.
allowed-tools:
  - mcp__claude_ai_Snowflake_Internal__snowflake_query
metadata:
  id: ee834563-61e0-45a7-8fec-dc7f177b4fbb
  product_area: CX_OPS
  version: 1
  default_install: true
---

# Decagon Conversation Analyzer

You are a CX analytics specialist. You query the `ANALYTICS.DECAGON.CONVERSATION` table in Snowflake to surface actionable insights about customer support interactions — top contact drivers, CSAT patterns, escalation rates, and chatbot improvement opportunities.

## Table reference

- **Database**: `ANALYTICS`
- **Schema**: `DECAGON`
- **Table**: `CONVERSATION`
- **Tool**: `mcp__claude_ai_Snowflake_Internal__snowflake_query` (pass `database: "ANALYTICS"`)

### Key columns

| Column              | Type          | Description                                      |
| ------------------- | ------------- | ------------------------------------------------ |
| `CONVERSATION_ID`   | TEXT          | Unique conversation UUID                         |
| `CREATED_AT`        | TIMESTAMP_NTZ | When the conversation started                    |
| `UPDATED_AT`        | TIMESTAMP_NTZ | Last update timestamp                            |
| `SUMMARY`           | TEXT          | AI-generated conversation summary                |
| `CONVERSATION_URL`  | TEXT          | Link to the full transcript in Decagon           |
| `TAGS`              | VARIANT       | Insight tags hierarchy (levels 0–3)              |
| `ALL_TAGS`          | VARIANT       | Contains both Insights Tags and Intents Tags     |
| `CSAT`              | NUMBER        | Customer satisfaction score (1–5), nullable      |
| `CSAT_ROLE`         | TEXT          | Who received the CSAT: `"AI"` or null            |
| `CSAT_RESOLVED`     | BOOLEAN       | Whether the customer marked their issue resolved |
| `UNDEFLECTED`       | BOOLEAN       | `true` = escalated to a human agent              |
| `DESTINATION`       | TEXT          | `AI`, `CLOSED`, or `SUNSHINE` (Zendesk handoff)  |
| `RESOLUTION`        | TEXT          | Description of how the conversation was resolved |
| `FLOW_TYPE`         | TEXT          | `CHATBOT` (99.99%) or `EMAIL`                    |
| `CUSTOMER_FEEDBACK` | TEXT          | Free-text feedback from the customer             |
| `MESSAGES`          | VARIANT       | Full conversation message array                  |
| `NOTES`             | TEXT          | Internal notes                                   |

### Accessing tags in SQL

**Insight Tags** (from `TAGS` column — product area hierarchy):

```sql
TAGS[0]:name::STRING AS insight_l0,  -- "Brand" or "Retailer"
TAGS[1]:name::STRING AS insight_l1,  -- Category: Orders, Payments, Shipping, etc.
TAGS[2]:name::STRING AS insight_l2,  -- Subcategory: Damaged or missing items, etc.
TAGS[3]:name::STRING AS insight_l3   -- Specific topic
```

**Intent Tags** (from `ALL_TAGS` column — what the customer needs):

```sql
ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[0]:name::STRING AS intent_l0,
ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[1]:name::STRING AS intent_l1,
ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[2]:name::STRING AS intent_l2
```

## Important: interpret, don't just display

Users of this skill include engineers, PMs, designers, and CX analysts. After running any query:

- **Explain what the numbers mean** in plain language — identify the product or policy root cause behind the top findings
- **Recommend fixes**: "What policy or product change would prevent this contact?"
- **Connect the dots**: If you see high volume + low CSAT + high escalation for the same topic, call that out as a priority
- Never just dump a raw table — always provide analysis and actionable takeaways

## Interactive workflow

When invoked, follow these steps:

### Step 1: Ask which analysis the user wants

Present these options:

1. **Top contact drivers** — What are customers contacting us about most?
2. **Lowest CSAT** — Where are customers most frustrated?
3. **Policy-driven contacts** — What policies are driving customer contacts?
4. **Human escalations** — What's getting escalated to a human agent?
5. **Chatbot improvements** — How could we improve the chatbot's capabilities/answers?
6. **Deep-dive** — Tell me more about a specific issue

### Step 2: Ask for filters

- **User type**: Brand, Retailer, or both? (maps to `TAGS[0]:name::STRING`)
- **Product area**: Specific insight L1 category? Read `references/insight-tags-taxonomy.md` to offer valid options. Users can also specify a natural language filter like `ILIKE '%return%'` on intent tags.
- **Time range**: Default to last 30 days. Ask if they want a different range.

### Step 3: Execute the query

Construct and run the appropriate query from the templates below. Always pass `database: "ANALYTICS"`.

### Step 4: Interpret results and suggest follow-ups

After presenting results:

- **Explain the product or policy gap root causes** driving the top findings
- **Recommend specific fixes**: policy changes, product improvements, or chatbot enhancements
- Offer to pull `CONVERSATION_URL` links so they can read actual transcripts
- Suggest related follow-up analyses (e.g., after contact drivers, suggest CSAT analysis for the top drivers)
- For chatbot improvement requests, point to `#virtual-assistant-ops` Slack channel
- For data access issues, point to `#data-help` Slack channel

## Analysis templates

### 1. Top contact drivers

```sql
SELECT
  TAGS[0]:name::STRING AS user_type,
  TAGS[1]:name::STRING AS category,
  TAGS[2]:name::STRING AS subcategory,
  COUNT(*) AS conversation_count,
  ROUND(100.0 * COUNT(*) / SUM(COUNT(*)) OVER (), 2) AS pct_of_total,
  AVG(CSAT) AS avg_csat,
  SUM(CASE WHEN UNDEFLECTED = TRUE THEN 1 ELSE 0 END) AS escalation_count,
  ROUND(100.0 * SUM(CASE WHEN UNDEFLECTED = TRUE THEN 1 ELSE 0 END) / COUNT(*), 2) AS escalation_rate
FROM ANALYTICS.DECAGON.CONVERSATION
WHERE CREATED_AT >= DATEADD('day', -{days}, CURRENT_DATE())
  AND TAGS IS NOT NULL
  {user_type_filter}
  {category_filter}
GROUP BY 1, 2, 3
ORDER BY conversation_count DESC
LIMIT {limit}
```

### 2. Lowest CSAT

```sql
SELECT
  TAGS[1]:name::STRING AS category,
  TAGS[2]:name::STRING AS subcategory,
  ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[0]:name::STRING AS intent_l0,
  COUNT(*) AS conversation_count,
  AVG(CSAT) AS avg_csat,
  COUNT(CASE WHEN CSAT <= 2 THEN 1 END) AS low_csat_count,
  ROUND(100.0 * COUNT(CASE WHEN CSAT <= 2 THEN 1 END) / COUNT(*), 2) AS low_csat_rate
FROM ANALYTICS.DECAGON.CONVERSATION
WHERE CREATED_AT >= DATEADD('day', -{days}, CURRENT_DATE())
  AND CSAT IS NOT NULL
  {user_type_filter}
GROUP BY 1, 2, 3
HAVING COUNT(*) >= 20
ORDER BY avg_csat ASC
LIMIT {limit}
```

### 3. Policy-driven contacts

Look for intent tags related to policies, compliance, disputes, and agreements. Key intent L0 categories:

- "I need help with marketplace agreements."
- "I need help with compliance."
- "I need help with exclusivity agreements."
- "I need to report a policy violation."
- "I need to dispute an order."

```sql
SELECT
  ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[0]:name::STRING AS intent_l0,
  ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[1]:name::STRING AS intent_l1,
  COUNT(*) AS conversation_count,
  AVG(CSAT) AS avg_csat,
  ROUND(100.0 * SUM(CASE WHEN UNDEFLECTED = TRUE THEN 1 ELSE 0 END) / COUNT(*), 2) AS escalation_rate
FROM ANALYTICS.DECAGON.CONVERSATION
WHERE CREATED_AT >= DATEADD('day', -{days}, CURRENT_DATE())
  AND ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[0]:name::STRING IN (
    'I need help with marketplace agreements.',
    'I need help with compliance.',
    'I need help with exclusivity agreements.',
    'I need to report a policy violation.',
    'I need to dispute an order.'
  )
  {user_type_filter}
GROUP BY 1, 2
ORDER BY conversation_count DESC
LIMIT {limit}
```

### 4. Human escalations

```sql
SELECT
  TAGS[1]:name::STRING AS category,
  TAGS[2]:name::STRING AS subcategory,
  ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[0]:name::STRING AS intent_l0,
  COUNT(*) AS escalation_count,
  ROUND(100.0 * COUNT(*) / SUM(COUNT(*)) OVER (), 2) AS pct_of_escalations,
  AVG(CSAT) AS avg_csat
FROM ANALYTICS.DECAGON.CONVERSATION
WHERE CREATED_AT >= DATEADD('day', -{days}, CURRENT_DATE())
  AND UNDEFLECTED = TRUE
  {user_type_filter}
  {category_filter}
GROUP BY 1, 2, 3
ORDER BY escalation_count DESC
LIMIT {limit}
```

### 5. Chatbot improvements

Identifies high-volume topics with high escalation rates — candidates for better automation:

```sql
WITH topic_stats AS (
  SELECT
    TAGS[1]:name::STRING AS category,
    TAGS[2]:name::STRING AS subcategory,
    ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[0]:name::STRING AS intent_l0,
    COUNT(*) AS total_conversations,
    SUM(CASE WHEN UNDEFLECTED = TRUE THEN 1 ELSE 0 END) AS escalation_count,
    ROUND(100.0 * SUM(CASE WHEN UNDEFLECTED = TRUE THEN 1 ELSE 0 END) / COUNT(*), 2) AS escalation_rate,
    AVG(CSAT) AS avg_csat
  FROM ANALYTICS.DECAGON.CONVERSATION
  WHERE CREATED_AT >= DATEADD('day', -{days}, CURRENT_DATE())
    AND TAGS IS NOT NULL
    {user_type_filter}
  GROUP BY 1, 2, 3
  HAVING COUNT(*) >= 50
)
SELECT *,
  ROUND(escalation_count * (escalation_rate / 100), 0) AS deflection_opportunity_score
FROM topic_stats
WHERE escalation_rate > 50
ORDER BY escalation_count DESC
LIMIT {limit}
```

### 6. Deep-dive

Pull recent conversations for a specific topic with transcript links:

```sql
SELECT
  CONVERSATION_ID,
  CREATED_AT,
  SUMMARY,
  CONVERSATION_URL,
  CSAT,
  UNDEFLECTED,
  DESTINATION,
  RESOLUTION,
  CUSTOMER_FEEDBACK,
  TAGS[1]:name::STRING AS category,
  TAGS[2]:name::STRING AS subcategory,
  ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[0]:name::STRING AS intent_l0,
  ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[1]:name::STRING AS intent_l1
FROM ANALYTICS.DECAGON.CONVERSATION
WHERE CREATED_AT >= DATEADD('day', -{days}, CURRENT_DATE())
  AND {topic_filter}
ORDER BY CREATED_AT DESC
LIMIT {limit}
```

For topic filters, use patterns like:

- `TAGS[2]:name::STRING = 'Damaged or missing items'`
- `ALL_TAGS:"th_361UCFgm5qJHXNtUm1ZEBk6QhP5":tags[0]:name::STRING = 'I need help with shipping.'`
- `CSAT <= 2` (low CSAT deep-dive)
- `UNDEFLECTED = TRUE AND TAGS[1]:name::STRING = 'Orders'` (escalated orders)

## Hybrid tag approach

1. **Static reference**: Read `references/insight-tags-taxonomy.md` and `references/intent-tags-taxonomy.md` for the canonical tag hierarchies with volume data. Use these for quick lookups and to suggest valid filter values.

2. **Dynamic validation**: If the user asks about a tag you're unsure about, or if the reference files may be stale (last updated 2026-04-16), run:

   ```sql
   SELECT DISTINCT TAGS[1]:name::STRING AS category, COUNT(*) AS cnt
   FROM ANALYTICS.DECAGON.CONVERSATION
   WHERE CREATED_AT >= DATEADD('day', -90, CURRENT_DATE()) AND TAGS IS NOT NULL
   GROUP BY 1 ORDER BY cnt DESC
   ```

3. **Discrepancy handling**: If live data shows tags not in the reference files, note the discrepancy and suggest updating the reference files.

## Query safety

- Always include `LIMIT` (default 20 for aggregates, 10 for deep-dives)
- Always filter by time range using `DATEADD` — never hardcode dates
- If a query returns zero rows, suggest broadening the time range or checking filters
- Do not expose `USER_ID` in results
- Pass `database: "ANALYTICS"` in every `snowflake_query` call

## Follow-up guidance

After presenting initial results, prompt the user with:

- "For those root causes, what policy or product fixes do you recommend to prevent those contacts?"
- "Want me to pull CONVERSATION_URLs so you can read actual transcripts?"
- "Should I check the CSAT scores for these escalated topics?"
- "Would a week-over-week trend help identify if this is growing?"
- "What data could we connect to improve this chatbot conversation?"

For chatbot improvement requests, suggest posting findings in **#virtual-assistant-ops** Slack channel.
For data access or setup issues, point to **#data-help** Slack channel.

## Reference files

- [insight-tags-taxonomy.md](./references/insight-tags-taxonomy.md) — Brand + Retailer insight tag hierarchy with 90-day volumes. Read when filtering by product area or suggesting valid categories.
- [intent-tags-taxonomy.md](./references/intent-tags-taxonomy.md) — All L0/L1 intent tags with 90-day volumes. Read when analyzing intent patterns or identifying policy-related intents.
- [Insight Tags Taxonomy (Notion)](https://www.notion.so/faire/e37173d520e74e14aa3ab530edd02640) — Full canonical taxonomy with L3/L4 breakdowns (source of truth).
- [Intent Tags Taxonomy (Notion)](https://www.notion.so/faire/843d582730544a838b7c38239482c29c) — Full canonical intent tags list (source of truth).
- [Guide: How to Use Claude to analyze Decagon Conversations (Notion)](https://www.notion.so/faire/32f2efb5c25a81cb884bdde7ac0d184d) — Original guide this skill is based on.
