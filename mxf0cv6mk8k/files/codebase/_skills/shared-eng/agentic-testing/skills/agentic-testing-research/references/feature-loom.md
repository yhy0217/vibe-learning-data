# Feature research: Loom

Adds Loom transcript context to feature research.

## When to run

Run when `run.json.feature.loom_urls` is non-empty, or when operation 2 of
[`feature.md`](feature.md) found a `loom.com/share/` or `loom.com/embed/` link in a gathered
document.

## Video id

Take the path segment after `share/` or `embed/`. Strip any `?query` or `#fragment` (such as
`?sid=...`), so `video_id` is only the id token.

## Transcript

1. Read the transcript with the session's Loom tool when it has one. When the Atlassian tools are
   available, discover and run its `getLoomVideo` operation with the `videoId`.
2. When no Loom tool is available, record the Loom source as skipped in Sources, with the reason
   (for example `loom_tools_not_available`). Do not fail the run.
3. Write `$RESEARCH_DIR/loom/<video_id>-transcript.md`. When the transcript is under 100 lines, write
   it in full; otherwise write the first 50 lines plus any lines that mention test steps, demos, or
   workflows.
4. In `research.json`, add each URL to `sources` with `kind: "loom"`, and one `artifacts` entry per
   transcript, named `loom_<video_id>`, with its path relative to the research folder
   (`loom/<video_id>-transcript.md`). Leave both out when Loom did not run.
5. Add the Loom context to the summary: workflows (each with `[Loom mm:ss]`) in **Loom walkthrough
   notes**, and the URLs in **Sources**.
