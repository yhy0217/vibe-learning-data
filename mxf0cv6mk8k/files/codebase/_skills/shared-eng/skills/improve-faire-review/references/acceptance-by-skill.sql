-- Faire Review: acceptance rate by SOURCE_SKILL
--
-- Mode report (Indigo Faire):
--   Query 1  https://app.mode.com/editor/indigofair/reports/f788ef3f6987/queries/7f014672e79f
--   Query 2  https://app.mode.com/editor/indigofair/reports/f788ef3f6987/queries/ea3a8883162b
--
-- Paste Query 1 into a Mode tile for the ranking dashboard.
-- Paste Query 2 into a second tile (or a drill-down) and set the skill.
--
-- Acceptance matches the existing faire-review resolution_rate:
--   accepted  = llm_verdict actionable AND addressed_level IN ('full', 'partial')
--   judged    = llm_verdict actionable AND addressed_level IN ('full', 'partial', 'none')
--   `obsolete` is excluded from the denominator (same as post_acceptance_verdicts.py).
--
-- Skill attribution:
--   1. ANALYTICS.KINESIS.AI_REVIEWER_FINDINGS.SOURCE_SKILL (posted inline findings)
--   2. fallback: hidden trailer `[//]: # (faire-review-skill-id: …)` on the GitHub comment
--
-- Inline only: posted/verdict rows are restricted to `#discussion_r` URLs.
-- `include_summary: true` top-level PR comments use `#issuecomment-` URLs
-- (post_acceptance_verdicts.py) and are NOT in AI_REVIEWER_FINDINGS. Historical
-- context: these summary comments came from the now-removed
-- post_github_summaries.py; from CREL-423, skill summaries folded into the
-- `#pullrequestreview-…` findings/APPROVE review body instead. Now a visible
-- summary is again one `#issuecomment-` comment per skill, edited in place on
-- later rounds (post_summary_comments.py); only hidden-only search-marker
-- summaries stay in the review body. None are in AI_REVIEWER_FINDINGS. Rank
-- inline noise here; treat always-on summaries as a separate lever. Do not let
-- those rows fall into `unknown`.
--
-- Source: include both `faire-review[bot]` (canonical, after bot-login
-- normalization) and historical `faire-review` (pre-normalization). See
-- stage_pr_comments.py.
--
-- Verdicts: take the latest llm_verdict per comment. Do NOT require
-- concern_id — post_acceptance_verdicts.py omits it for legacy binary
-- verdicts that still carry accepted / addressed_level.
--
-- Tune:
--   posted window ........ '2026-05-18'  (swap for a Mode date parameter)
--   volume floor ......... HAVING posted_comments >= 20
--   reviewer ............. source IN ('faire-review[bot]', 'faire-review')


-- =============================================================================
-- Query 1 — Rank skills: lowest acceptance among high posted volume
-- =============================================================================
-- Mode: https://app.mode.com/editor/indigofair/reports/f788ef3f6987/queries/7f014672e79f
-- Sort: noise_priority DESC.
--   useful_rate    = accepted / (judged + non_actionable)
--   noise_priority = (1 - useful_rate) * LN(1 + posted_comments)
-- High score = lots of comments AND they are not useful (unaccepted *or*
-- non-actionable). `acceptance_rate` stays accepted/judged so it still matches
-- the existing resolution_rate dashboard; do not sort by that alone — a skill
-- that posts only non-actionable comments has NULL acceptance and would rank
-- last despite being pure noise (Query 2's suppress_non_actionable role).
--
-- Alternate "confidently bad" sort: wilson_ub ASC on useful_rate
-- (95% Wilson *upper* bound). Do not sort wilson_lb ASC — that ranks a 1/3
-- unlucky skill ahead of 30/100.

WITH posted AS (
    SELECT
        repo,
        pr_number,
        comment_url,
        MIN(created_at) AS posted_at
    FROM analytics.kinesis.pr_review_comments
    WHERE event_type = 'posted'
      AND source IN ('faire-review[bot]', 'faire-review')
      AND comment_url ILIKE '%#discussion_r%'
    GROUP BY 1, 2, 3
),

latest_verdict AS (
    SELECT
        repo,
        pr_number,
        comment_url,
        created_at AS verdict_at,
        verdict_actionable,
        verdict_addressed_level
    FROM analytics.kinesis.pr_review_comments
    WHERE event_type = 'llm_verdict'
      AND source IN ('faire-review[bot]', 'faire-review')
      AND comment_url ILIKE '%#discussion_r%'
    QUALIFY ROW_NUMBER() OVER (
        PARTITION BY repo, pr_number, comment_url
        ORDER BY created_at DESC
    ) = 1
),

github_inline AS (
    SELECT
        c.id AS comment_id,
        c.body,
        REGEXP_SUBSTR(
            c.body,
            'faire-review-finding-id:[[:space:]]*([^)\\s]+)',
            1, 1, 'e', 1
        ) AS finding_id,
        REGEXP_SUBSTR(
            c.body,
            'faire-review-skill-id:[[:space:]]*([^)\\s]+)',
            1, 1, 'e', 1
        ) AS skill_from_trailer
    FROM analytics.github.pull_request_review_comments c
    WHERE c.body ILIKE '%[//]: # (faire-review-bot)%'
       OR c.body ILIKE '%faire-review-skill-id:%'
),

latest_posted_finding AS (
    SELECT
        f.finding_id,
        f.source_skill
    FROM analytics.kinesis.ai_reviewer_findings f
    WHERE f.posted = TRUE
      AND f.finding_id IS NOT NULL
    QUALIFY ROW_NUMBER() OVER (
        PARTITION BY f.finding_id
        ORDER BY f.created_at DESC
    ) = 1
),

joined AS (
    SELECT
        p.repo,
        p.pr_number,
        p.comment_url,
        p.posted_at,
        v.verdict_at,
        v.verdict_actionable,
        v.verdict_addressed_level,
        COALESCE(
            pf.source_skill,
            g.skill_from_trailer,
            'unknown'
        ) AS source_skill
    FROM posted p
    LEFT JOIN latest_verdict v
        USING (repo, pr_number, comment_url)
    LEFT JOIN github_inline g
        ON p.comment_url = 'https://github.com/Faire/'
            || p.repo
            || '/pull/'
            || p.pr_number::STRING
            || '#discussion_r'
            || g.comment_id::STRING
    LEFT JOIN latest_posted_finding pf
        ON pf.finding_id = g.finding_id
),

by_skill AS (
    SELECT
        source_skill,
        COUNT(*) AS posted_comments,
        COUNT(DISTINCT repo || '|' || pr_number::STRING) AS pr_count,
        COUNT_IF(verdict_at IS NULL) AS unjudged_comments,
        COUNT_IF(
            verdict_at IS NOT NULL
            AND NOT verdict_actionable
        ) AS non_actionable,
        COUNT_IF(
            verdict_at IS NOT NULL
            AND verdict_actionable
            AND verdict_addressed_level IN ('full', 'partial')
        ) AS accepted_comments,
        COUNT_IF(
            verdict_at IS NOT NULL
            AND verdict_actionable
            AND verdict_addressed_level IN ('full', 'partial', 'none')
        ) AS judged_comments
    FROM joined
    WHERE posted_at >= '2026-05-18'
    GROUP BY source_skill
    HAVING COUNT(*) >= 20
),

with_rates AS (
    SELECT
        source_skill,
        posted_comments,
        pr_count,
        unjudged_comments,
        non_actionable,
        accepted_comments,
        judged_comments,
        judged_comments + non_actionable AS ranked_comments,
        accepted_comments::FLOAT / NULLIF(judged_comments, 0)
            AS acceptance_p,
        accepted_comments::FLOAT
            / NULLIF(judged_comments + non_actionable, 0) AS useful_p,
        NULLIF(judged_comments + non_actionable, 0) AS n
    FROM by_skill
)

SELECT
    source_skill,
    posted_comments,
    pr_count,
    unjudged_comments,
    non_actionable,
    accepted_comments,
    judged_comments,
    ranked_comments,
    ROUND(acceptance_p, 3) AS acceptance_rate,
    ROUND(useful_p, 3) AS useful_rate,
    ROUND(non_actionable::FLOAT / NULLIF(posted_comments, 0), 3)
        AS non_actionable_rate,
    ROUND((1 - useful_p) * LN(1 + posted_comments), 3) AS noise_priority,
    -- Wilson is on useful_rate (accepted / ranked_comments). Skills with
    -- posted volume but no ranked verdicts get NULL bounds instead of
    -- dividing by zero.
    ROUND(
        (
            (useful_p + 1.96 * 1.96 / (2 * n))
            - 1.96 * SQRT(
                (useful_p * (1 - useful_p) + 1.96 * 1.96 / (4 * n)) / n
            )
        ) / (1 + 1.96 * 1.96 / n),
        3
    ) AS wilson_lb,
    ROUND(
        (
            (useful_p + 1.96 * 1.96 / (2 * n))
            + 1.96 * SQRT(
                (useful_p * (1 - useful_p) + 1.96 * 1.96 / (4 * n)) / n
            )
        ) / (1 + 1.96 * 1.96 / n),
        3
    ) AS wilson_ub
FROM with_rates
ORDER BY noise_priority DESC NULLS LAST, useful_rate ASC NULLS LAST,
    posted_comments DESC;


-- =============================================================================
-- Query 2 — Drill-down: sample comments for one skill (feeds improve-faire-review)
-- =============================================================================
-- Mode: https://app.mode.com/editor/indigofair/reports/f788ef3f6987/queries/ea3a8883162b
-- Set source_skill in the WHERE below. Returns suppress candidates (unaccepted
-- or non-actionable) plus accepted catch-guards so the eval does not gut useful
-- findings. Copy comment_url into resolve_comment.py one SHA pair at a time:
--   python3 skills/improve-faire-review/scripts/resolve_comment.py \
--     --polarity suppress <urls from one PR>
--   python3 skills/improve-faire-review/scripts/resolve_comment.py \
--     --polarity catch <urls from one PR>
-- Mixed --suppress/--catch and targets[] grouping ship in stacked PR #1290.
--
-- Caps: at most 3 rows per (sample_role, repo, pr_number), then 25 per role,
-- so one high-volume PR cannot fill the sample. Prefer 1–2 URLs per
-- failure-mode cluster, across different PRs/repos. See skill-calibration.md.

WITH posted AS (
    SELECT
        repo,
        pr_number,
        comment_url,
        MIN(created_at) AS posted_at
    FROM analytics.kinesis.pr_review_comments
    WHERE event_type = 'posted'
      AND source IN ('faire-review[bot]', 'faire-review')
      AND comment_url ILIKE '%#discussion_r%'
    GROUP BY 1, 2, 3
),

latest_verdict AS (
    SELECT
        repo,
        pr_number,
        comment_url,
        created_at AS verdict_at,
        verdict_actionable,
        verdict_addressed_level
    FROM analytics.kinesis.pr_review_comments
    WHERE event_type = 'llm_verdict'
      AND source IN ('faire-review[bot]', 'faire-review')
      AND comment_url ILIKE '%#discussion_r%'
    QUALIFY ROW_NUMBER() OVER (
        PARTITION BY repo, pr_number, comment_url
        ORDER BY created_at DESC
    ) = 1
),

github_inline AS (
    SELECT
        c.id AS comment_id,
        c.body,
        REGEXP_SUBSTR(
            c.body,
            'faire-review-finding-id:[[:space:]]*([^)\\s]+)',
            1, 1, 'e', 1
        ) AS finding_id,
        REGEXP_SUBSTR(
            c.body,
            'faire-review-skill-id:[[:space:]]*([^)\\s]+)',
            1, 1, 'e', 1
        ) AS skill_from_trailer
    FROM analytics.github.pull_request_review_comments c
    WHERE c.body ILIKE '%[//]: # (faire-review-bot)%'
       OR c.body ILIKE '%faire-review-skill-id:%'
),

latest_posted_finding AS (
    SELECT
        f.finding_id,
        f.source_skill,
        f.comment AS finding_comment,
        f.confidence,
        f.severity
    FROM analytics.kinesis.ai_reviewer_findings f
    WHERE f.posted = TRUE
      AND f.finding_id IS NOT NULL
    QUALIFY ROW_NUMBER() OVER (
        PARTITION BY f.finding_id
        ORDER BY f.created_at DESC
    ) = 1
),

labeled AS (
    SELECT
        COALESCE(pf.source_skill, g.skill_from_trailer, 'unknown') AS source_skill,
        p.repo,
        p.pr_number,
        p.comment_url,
        p.posted_at,
        LEFT(COALESCE(pf.finding_comment, g.body), 400) AS comment_excerpt,
        pf.confidence,
        pf.severity,
        v.verdict_actionable,
        v.verdict_addressed_level,
        CASE
            WHEN v.verdict_at IS NOT NULL
             AND v.verdict_actionable
             AND v.verdict_addressed_level = 'none'
                THEN 'suppress_unaccepted'
            WHEN v.verdict_at IS NOT NULL
             AND NOT v.verdict_actionable
                THEN 'suppress_non_actionable'
            WHEN v.verdict_at IS NOT NULL
             AND v.verdict_actionable
             AND v.verdict_addressed_level IN ('full', 'partial')
                THEN 'catch_guard'
            ELSE 'unjudged'
        END AS sample_role
    FROM posted p
    LEFT JOIN latest_verdict v
        USING (repo, pr_number, comment_url)
    LEFT JOIN github_inline g
        ON p.comment_url = 'https://github.com/Faire/'
            || p.repo
            || '/pull/'
            || p.pr_number::STRING
            || '#discussion_r'
            || g.comment_id::STRING
    LEFT JOIN latest_posted_finding pf
        ON pf.finding_id = g.finding_id
    WHERE p.posted_at >= '2026-05-18'
),

capped_per_pr AS (
    SELECT *
    FROM labeled
    WHERE source_skill = 'data-impact-check'  -- <-- set skill from Query 1
      AND sample_role IN (
          'suppress_unaccepted',
          'suppress_non_actionable',
          'catch_guard'
      )
    QUALIFY ROW_NUMBER() OVER (
        PARTITION BY sample_role, repo, pr_number
        ORDER BY posted_at DESC
    ) <= 3
)

SELECT
    sample_role,
    repo,
    pr_number,
    comment_url,
    posted_at,
    confidence,
    severity,
    verdict_actionable,
    verdict_addressed_level,
    comment_excerpt
FROM capped_per_pr
QUALIFY ROW_NUMBER() OVER (
    PARTITION BY sample_role
    ORDER BY posted_at DESC
) <= 25
ORDER BY sample_role, posted_at DESC;
