---
name: posthog-video-rendering
description: >
  rrvideo rendering workflow for converting PostHog sessions into video files.
  Use this skill when: converting PostHog session recordings to MP4/WebM
  videos; fetching and processing raw session data for rendering; batch
  rendering multiple session replays; trimming videos to a specific page
  interaction. Example trigger phrases: "render this session as a video",
  "convert recording to MP4", "generate video from PostHog session",
  "download session replay as video", "render these sessions".
metadata:
  product_area: AI_TOOLS
  id: 85720a80-d9c8-42f4-b6b8-12f785f84ba2
  version: 2
---

# PostHog Video Rendering (rrvideo)

Workflow for converting PostHog session recordings into rendered video files.

---

## Tool Chain

The rendering pipeline has three stages, each using a different tool:

### 1. Fetch Raw Session

**MCP tool**: `posthog-analyze:posthog_fetch_session`

```yaml
projectId: 210078
sessionId: <session_id>
output: "<output_dir>/<session_id>.json"
```

Produces a raw JSON file fetched directly from PostHog.

### 2. Process to rrweb Format

**MCP tool**: `posthog-analyze:posthog_process_session`

```yaml
input: "<output_dir>/<session_id>.json"
output: "<output_dir>/<session_id>-processed.json"
```

Converts raw PostHog format into rrweb-compatible JSON.

### 3. Render to Video

**CLI command** (via bash): `rrvideo`

Use `rrvideo` only. Do **not** call `posthog_frames_to_webm` or any
frames-to-webm MCP tool.

Before rendering, create a config file once per batch:

```bash
echo '{"skipInactive": true}' > "<output_dir>/rrvideo-config.json"
```

Then render each processed file:

```bash
rrvideo --input "<output_dir>/<id>-processed.json" \
        --output "<output_dir>/<id>.mp4" \
        --config "<output_dir>/rrvideo-config.json"
```

Capture duration, frame count, and file size from stdout.

One render attempt per session. On failure, hang, timeout, or missing output,
record `status: "error"` and continue the batch. Do not retry render tools.

---

## Replay Availability Validation

Before fetching sessions, validate replay data exists and is old enough:

**MCP tool**: `posthog-official:execute-sql` (pass `query` and `context`)

Batch session IDs (<=50 per query) and run:

```sql
SELECT DISTINCT session_id
FROM raw_session_replay_events
WHERE team_id = {project_id}
  AND max_last_timestamp < now() - INTERVAL 6 HOUR
  AND session_id IN ({batched_ids})
```

Only keep IDs returned by these queries. Record any dropped IDs as skipped
(too new or no replay data).

---

## Page-Centered Rendering

When `center_on_page` / `page_focused` is set (including when `session_ids` are
explicit), page focus is **required procedure**, not a prompt hint:

1. **Materialize analytics events via HogQL** (`posthog-official:execute-sql`) and
   write them to `<output_dir>/<id>-events.json` before clipping. Pass both
   `query` and `context` (15–25 words). The tool returns at most **500 rows**;
   prefer the pathname filter below on page-focused runs. This is the
   pathname/timestamp source of truth. Do **not** derive page timing from
   fetch-session blobs or processed rrweb (they lack reliable `$pathname`
   analytics events).
2. Multi-visit policy: one window from the **first matching pageview entry**
   through the **last matching event** on the pattern (regex such as
   `/welcome/r/.*`).
3. Calculate video bounds (absolute Unix epoch ms, same domain as rrweb
   `event.timestamp`):
   - `video_start = page_enter - 60s` (floored at 0)
   - `video_end = page_exit + 60s`
4. Clip processed rrweb events to that window with
   `scripts/prepare_page_focused_rrweb.py`, retaining a FullSnapshot (and
   bound Meta) at or before the window start so rrvideo can initialize. The
   helper rejects timestamp-domain mismatches instead of emitting an empty
   clip.
5. Invoke `rrvideo` on the **clipped** file only.
6. If the target page never matches, mark the session `status: "skipped"`.
   Do **not** fall back to rendering the full session.

HogQL materialization (required):

```sql
SELECT
  timestamp,
  event,
  properties.$pathname AS pathname,
  properties.$current_url AS current_url
FROM events
WHERE properties.$session_id = '{session_id}'
  AND timestamp >= now() - INTERVAL 30 DAY
  AND (
    match(properties.$pathname, '{target_page_regex}')
    OR match(properties.$current_url, '{target_page_regex}')
  )
ORDER BY timestamp ASC
LIMIT 500
```

Write the result rows to `<output_dir>/<id>-events.json`, then:

```bash
python3 scripts/prepare_page_focused_rrweb.py \
  --processed-json "<output_dir>/<id>-processed.json" \
  --output "<output_dir>/<id>-page-focused.json" \
  --target-page "/welcome/r/.*" \
  --events-json "<output_dir>/<id>-events.json" \
  --metadata-json "<output_dir>/<id>-page-focus.json"

# exit 2 / status=skipped => no match; skip rrvideo for this session
# exit 1 / missing events file or timestamp_domain_mismatch => status=error
rrvideo --input "<output_dir>/<id>-page-focused.json" \
        --output "<output_dir>/<id>.mp4" \
        --config "<output_dir>/rrvideo-config.json"
```

Document timing decisions in metadata. Canonical default output directory for
the session reviewer is `/tmp/posthog_sessions` when `output_dir` is null.

---

## Long-Running Operation Expectations

Video rendering is CPU/memory intensive. These durations are normal:

| Scope                | Expected Duration            |
| -------------------- | ---------------------------- |
| Single short session | 1-5 minutes                  |
| Single long session  | Up to 15 minutes             |
| Batch of 20 videos   | 20-300 minutes (0.5-5 hours) |
| Batch of 100 videos  | 2-25 hours                   |
| Large batches (100+) | 12-30 hours or longer        |

Healthy `rrvideo` runs can take a long time. Do **not** terminate a live
`rrvideo` process based on elapsed time alone. Multi-hour batch processing is
normal. That patience does **not** justify unbounded retries, hanging MCP
alternatives such as `posthog_frames_to_webm`, or returning non-terminal
statuses.

---

## Error Handling

When rrvideo exits with a non-zero exit code:

1. Record the exit code and capture full stderr output
2. Store error details for the session:

```json
{
  "session_id": "...",
  "status": "error",
  "error": {
    "type": "rrvideo_failure",
    "message": "RRVideo command failed",
    "exit_code": 1,
    "stderr": "...",
    "command": "rrvideo --input ... --output ..."
  }
}
```

3. **Continue processing** remaining sessions -- do not stop the batch
4. Aggregate all errors in the final response
5. Do not retry the failed render for that session

---

## Batch Completion Verification

Before returning results, verify ALL sessions have been processed:

1. Count `total_requested` (input sessions)
2. Legal statuses only: `rendered` | `skipped` | `error`
3. `pending` and any other value are illegal. Coerce them to `error` with
   `error.type = "illegal_status"` before counting
4. Recount from final statuses: `total_rendered` + `total_skipped` +
   `total_errored`
5. Verify `total_rendered + total_skipped + total_errored == total_requested`
6. Verify every input session ID has an entry in the output array
7. Set `processing_complete = true` only when all checks pass

If any session is missing, add it with `status: "error"` and an appropriate
message. Do NOT return until `processing_complete == true`.

Write the full batch payload to `<output_dir>/build_videos_batch.json` so the
downstream normalize step can reconcile counts deterministically.

---

## Output Format

**Videos array** -- one entry per input session:

```json
{
  "session_id": "...",
  "replay_url": "https://us.posthog.com/project/210078/replay/...",
  "video_path": "...",
  "duration": 123.4,
  "metadata_path": "...",
  "status": "rendered|skipped|error",
  "error": {}
}
```

`status` must be one of `rendered`, `skipped`, or `error`. Never return
`pending`.

**Meta object**:

```json
{
  "total_requested": 20,
  "total_processed": 20,
  "processing_complete": true,
  "total_rendered": 18,
  "total_skipped": 1,
  "total_errored": 1,
  "output_dir": "...",
  "errors": [],
  "warnings": []
}
```
