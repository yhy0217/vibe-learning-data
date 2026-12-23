-- Where pi's operation telemetry falls short of production's, for heads both
-- engines reviewed: one row per production operation that ran (not skipped),
-- with whether pi ran it too and the `data` keys production has that pi's
-- row lacks. Pi's rows carry data:engine = 'pi'. Keys only faire-agent's
-- runner writes (session_id, loop_item, mcp_tool_errors) and keys that only a
-- failed or skipped row has (error, skip_reason) are left out of the gap.
--
-- Change the window as needed. Production runs a head more than once at
-- times, so its keys are the union over its runs of that head.
WITH window_rows AS (
    SELECT *
    FROM analytics.kinesis.ai_reviewer_operations
    WHERE created_at >= DATEADD('day', -7, CURRENT_TIMESTAMP())
),

production AS (
    SELECT
        repo,
        pr_number,
        sha,
        operation_id,
        ARRAY_UNION_AGG(OBJECT_KEYS(COALESCE(data::OBJECT, OBJECT_CONSTRUCT()))) AS data_keys
    FROM window_rows
    WHERE run_mode = 'production'
        AND data:engine IS NULL
        AND row_type = 'operation'
        AND NOT COALESCE(skipped, FALSE)
    GROUP BY repo, pr_number, sha, operation_id
),

pi AS (
    SELECT
        repo,
        pr_number,
        sha,
        operation_id,
        ARRAY_UNION_AGG(OBJECT_KEYS(data::OBJECT)) AS data_keys
    FROM window_rows
    WHERE data:engine::string = 'pi'
        AND row_type = 'operation'
        AND NOT COALESCE(skipped, FALSE)
    GROUP BY repo, pr_number, sha, operation_id
),

both_reviewed AS (
    SELECT DISTINCT repo, pr_number, sha FROM production
    INTERSECT
    SELECT DISTINCT repo, pr_number, sha FROM pi
)

SELECT
    p.repo,
    p.pr_number,
    p.sha,
    p.operation_id,
    pi.operation_id IS NOT NULL AS pi_ran_it,
    ARRAY_EXCEPT(
        ARRAY_EXCEPT(p.data_keys, COALESCE(pi.data_keys, ARRAY_CONSTRUCT())),
        ARRAY_CONSTRUCT(
            'session_id', 'loop_item', 'mcp_tool_errors', 'error', 'skip_reason'
        )
    ) AS data_keys_pi_lacks
FROM production AS p
INNER JOIN both_reviewed AS b
    ON p.repo = b.repo AND p.pr_number = b.pr_number AND p.sha = b.sha
LEFT JOIN pi
    ON p.repo = pi.repo
    AND p.pr_number = pi.pr_number
    AND p.sha = pi.sha
    AND p.operation_id = pi.operation_id
ORDER BY p.repo, p.pr_number, p.sha, pi_ran_it, p.operation_id;
