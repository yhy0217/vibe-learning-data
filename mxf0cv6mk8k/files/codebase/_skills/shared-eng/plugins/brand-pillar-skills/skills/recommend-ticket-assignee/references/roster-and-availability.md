# Roster and vacation availability

Build the candidate pool from Snowflake, not Linear. Check vacation on Google
Calendar when those tools exist. Fit is the selection question; current ticket
load, capacity, and sprint commitments are not.

## Discover the pod display name

Derive a human search string from the mapping's Linear team or pod enum
(`FAIRE_POD_BRAND_CATALOG_GROWTH` → `Catalog Growth`). Then:

```sql
SELECT DISTINCT POD
FROM ANALYTICS.PROJ_ENG_SCORECARD_METRICS.ENGINEERING_WORKDAY_EXTENDED
WHERE POD ILIKE '%' || '<pod human name>' || '%'
ORDER BY POD;
```

If several names match, prefer the exact Linear team string, then the shortest
name that still contains the pod phrase. Use that exact `POD` value below.

## Active engineers in the owning pod

```sql
SELECT EMPLOYEE_NAME, EMAIL_WORK, ROLE, JOB_LEVEL, MANAGER, TEAM, POD,
       GIT_HUB_USERNAME, PILLAR
FROM ANALYTICS.PROJ_ENG_SCORECARD_METRICS.ENGINEERING_WORKDAY_EXTENDED
WHERE POD = '<exact pod name>'
  AND IS_ACTIVE = TRUE
  AND IS_DEPARTED = FALSE
ORDER BY MANAGER, EMPLOYEE_NAME;
```

## Pillar mobile engineers (when the ticket is mobile)

Brand (and other pillar) tickets often carry `ios`, `Android`, or `web` labels.
When the issue is mobile, also query:

```sql
SELECT EMPLOYEE_NAME, EMAIL_WORK, ROLE, JOB_LEVEL, MANAGER, TEAM, POD,
       GIT_HUB_USERNAME, PILLAR
FROM ANALYTICS.PROJ_ENG_SCORECARD_METRICS.ENGINEERING_WORKDAY_EXTENDED
WHERE IS_ACTIVE = TRUE
  AND IS_DEPARTED = FALSE
  AND PILLAR = '<pillar from mapping>'
  AND POD ILIKE '%Mobile%'
  AND (
    TEAM ILIKE '%iOS%'
    OR TEAM ILIKE '%Android%'
    OR TEAM ILIKE '%Mobile%'
  )
ORDER BY EMPLOYEE_NAME;
```

## Candidate pool filters

Include engineers whose `TEAM` is one of:

- `Engineering, Back End`
- `Engineering, Front End`
- `Engineering, Management`

Exclude Data Science from recommendations. Include managers in the roster table
for visibility, but do not recommend a manager unless no qualified IC exists.

Do not hardcode names. Rebuild the roster from Snowflake on every run.

## Vacation / OOO (next 7 days)

Discover calendar tools in this session (free/busy or event-list reads on the
work email). Window: now through 7 days from now.

Treat someone as unavailable only for vacation / OOO / PTO / holiday / leave
signals, such as:

- an out-of-office event type
- all-day or multi-day events whose title matches `OOO`, `PTO`, `vacation`,
  `holiday`, `leave`, `parental`, `sabbatical` (case-insensitive)
- a busy block spanning the majority of upcoming working days

Ordinary meetings, focus blocks, and partial-day busyness do **not** make
someone unavailable. This is not a workload check.

If the top candidate is out, pick the next best-fit available engineer and note
the substitution. If every qualified engineer is out, mark **No Available Owner**
and list who is out and until when.

If calendar access fails or a calendar is not visible, recommend anyway and flag
**availability unverified**.
