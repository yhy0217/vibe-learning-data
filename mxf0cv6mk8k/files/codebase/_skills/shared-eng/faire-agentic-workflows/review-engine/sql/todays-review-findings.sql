-- Today's Faire Review findings that were posted on production runs, one row
-- per finding. Run it in Snowflake, export the result as CSV or JSON, and pass
-- the file to the collector with --todays-file.
--
-- Change the window to cover the collector's --since. The table has no
-- approval verdict, so the comparison leaves today's approval empty for this
-- source; use the GitHub source (GITHUB_TOKEN) to fill it.
SELECT
    repo,
    pr_number,
    sha,
    path,
    start_line,
    end_line
FROM analytics.kinesis.ai_reviewer_findings
WHERE run_mode = 'production'
    AND posted
    AND created_at >= DATEADD('day', -7, CURRENT_TIMESTAMP())
ORDER BY repo, pr_number, sha, path, start_line;
