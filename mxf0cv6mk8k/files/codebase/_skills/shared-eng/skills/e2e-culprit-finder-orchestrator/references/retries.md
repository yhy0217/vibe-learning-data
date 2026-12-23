# Transient E2E lookup retries

Use this policy for read-only E2E MCP lookups in intake and investigation.
It does not authorize retries of reverts, jail changes, tickets or notifications.

1. Retry transient failures for **10 total attempts**: the initial call and at most nine retries.
   Transient failures include HTTP 408, 429, 502, 503 and 504, timeouts, and a closed transport.
   Do not retry permission errors, invalid arguments or missing results without correcting the input.
2. Before each retry, wait 1, 2, 4, 8, 16, 30, 30, 30 and 30 seconds, respectively.
   Honor a longer server-provided `Retry-After` instead. Keep the wait in the foreground.
3. Stop retrying when the lookup succeeds. Reuse its result; do not repeat successful lookups
   while another lookup retries. Count attempts across aliases of the same server.
4. After the tenth failed attempt, use an alternate authoritative source where the active stage
   permits one. Record the tool, exact arguments, attempt count, errors and alternate-source result.
   Do not restart the same exhausted lookup with a fresh budget.
5. Continue work whose required evidence is already usable. A failed historical or project lookup
   must not discard independently verified current failures or completed sibling investigations.
   Keep the missing evidence attached to the affected bucket.

Intake may return `investigate` for verified current hard failures while a broader project-history
lookup remains incomplete. Record the gap in `intake-lookups.json` and the project bucket; never
invent missing failures, passes, run counts or a complete history.
Investigation returns `follow-up` / `investigation-incomplete` only for a bucket whose required
evidence remains unavailable. An exhausted required lookup still blocks actions for that bucket;
it does not establish recovery or authorize a weaker revert.

## Cases to check

- A 504 on attempts one through five followed by success on attempt six continues normally.
- Ten failed attempts with usable current-test evidence preserve those test buckets and report
  the missing project history separately.
- A permission denial is reported without ten identical retries; a failed write is not replayed
  under this read-only policy.
