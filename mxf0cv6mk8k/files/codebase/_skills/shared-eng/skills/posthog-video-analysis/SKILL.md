---
name: posthog-video-analysis
description: >
  Video analysis methodology via Faire CLI for inspecting PostHog session
  recordings. Use this skill when: analyzing rendered session videos for bugs,
  UX issues, or usability friction; scoring sessions by severity; deciding
  which sessions need human review; running the Faire CLI video analyzer.
  Example trigger phrases: "analyze this session video", "check this
  recording for bugs", "review this session for UX issues", "score this
  session", "does this session need human review".
metadata:
  product_area: AI_TOOLS
---

# PostHog Video Analysis

Methodology for analyzing rendered PostHog session videos using the Faire CLI.

---

## Invocation

**MCP tool**: `faire-cli:run_cli_command`

```bash
faire analyze video "<video_path>" --prompt "<compiled_prompt>"
```

Escape quotes in the prompt as needed. Capture stdout/stderr verbatim.

---

## Prompt Construction

The analysis prompt has two parts:

### Base Instructions (always include)

The base prompt must instruct the analyzer to:

1. Provide a chronological summary of the user's actions with `mm:ss` timestamps
2. Score the session in four categories (0-5 severity scale):
   - `bugs` -- functional defects
   - `weird_behavior` -- unexpected but non-breaking behavior
   - `ux_papercuts` -- minor usability friction
   - `human_review` -- whether a human should double-check this session
3. List every concrete issue with: timestamp, title, description, evidence,
   severity, confidence level, and category
4. Apply artifact filtering (see Artifact Filtering below)
5. Apply confidence classification (see Confidence Classification below)

### Custom Analysis Prompt (append if provided)

If an `analysis_prompt` / `analysis_focus` is supplied, append it after the
base instructions separated by two newlines. Never replace the base
instructions.

---

## Analysis Objectives

Every reference to an action, issue, or observation must include an explicit
`mm:ss` timestamp or range from the video.

### Chronological Summary

Produce a concise, chronological narrative of the user's journey: key steps,
goals, blockers.

### Severity Scoring

For each category (`bugs`, `weird_behavior`, `ux_papercuts`, `human_review`),
provide:

- Score (0-5)
- Justification
- List of issues with timestamps

### Issue Classification

Separate issues into two arrays:

- `high_confidence_issues` -- clear bugs meeting ALL high-confidence criteria
  (visible on-screen evidence, severity >= 3, multiple corroborating signals,
  not a replay artifact)
- `potential_issues` -- lower confidence items needing review (medium/low
  confidence)

Include `confidence_signals` and `reason_for_lower_confidence` for each issue.

---

## Multi-Tab Session Awareness

PostHog sessions frequently span multiple browser tabs. The recording switches
between tabs throughout the session. This is the **single largest source of
false positives**. Before reporting any issue, consider whether the behavior
could be a tab switch.

Signs of tab switching (always filter):

- Abrupt jump to a different page with no visible click or navigation
- Page state "resets" or content "disappears"
- User appears to "abandon" a flow and start something unrelated
- The same page appears in different states at different points
- Navigation that doesn't follow a logical flow

**Rule**: If ANY apparent issue could be explained by the user switching between
tabs, filter it entirely. Do not report it even as a potential issue.

---

## Artifact Filtering

Always filter these from reported issues -- they are replay limitations, not
real bugs:

- **Multi-tab artifacts**: Abrupt page changes, state resets, "abandoned"
  flows, duplicate page loads, inconsistent state across time. See the
  Multi-Tab Session Awareness section above.
- **Privacy masking**: Obfuscated text, masked inputs, blurred images
- **rrweb rendering**: Missing hover states, font differences, choppy
  animations, blank iframes/canvas/video elements
- **Interaction artifacts**: Buttons appearing unresponsive, downloads not
  shown, new-tab navigations invisible, checkboxes with no visible state
  change. If the ONLY evidence is "user clicked X with no visible response,"
  filter entirely.
- **User behavior**: Long idle periods, clicking non-clickable elements,
  backtracking
- **Normal states**: Loading spinners, ad delays, cookie banners

**Only report** issues where the user is clearly running into a problem:
visible error messages/toasts on screen, data contradictions (conflicting
values visible simultaneously on the SAME view), or broken states (user is
visibly stuck with no way to proceed). Ambiguous situations are not reportable.

---

## Confidence Classification

### HIGH (route to `high_confidence_issues`)

Must meet ALL of: (1) visible on-screen evidence, (2) severity >= 3,
(3) multiple corroborating signals, (4) not a replay artifact.

### MEDIUM / LOW (route to `potential_issues`)

- Single signal without corroboration, unusual behavior without visible error,
  severity < 3, or visual anomalies only
- Include `reason_for_lower_confidence` for each

### Routing

| Confidence      | Severity | Destination              |
| --------------- | -------- | ------------------------ |
| HIGH            | >= 3     | `high_confidence_issues` |
| MEDIUM / LOW    | any      | `potential_issues`       |
| Replay artifact | any      | Filtered (excluded)      |

When in doubt between confidence levels, choose the lower level. Prefer false
negatives over false positives.

---

## Long-Running Analysis Expectations

| Video Length     | Expected Analysis Time |
| ---------------- | ---------------------- |
| < 5 minutes      | 1-3 minutes            |
| 5-15 minutes     | 3-10 minutes           |
| 15+ minutes      | 10-20 minutes          |
| Complex sessions | 20-30 minutes          |

Do NOT terminate the Faire CLI analysis based on elapsed time. Allow it to
complete naturally.

---

## Response Structure

Parse the CLI output into this structure:

```json
{
  "session_id": "...",
  "replay_url": "https://us.posthog.com/project/210078/replay/...",
  "video_path": "...",
  "summary": "chronological narrative",
  "high_confidence_issues": [
    {
      "timestamp": "00:42",
      "title": "...",
      "description": "...",
      "evidence": "...",
      "severity": 3,
      "confidence": "high",
      "confidence_signals": ["visible error message", "user rage clicks"],
      "category": "bugs"
    }
  ],
  "potential_issues": [
    {
      "timestamp": "01:23",
      "title": "...",
      "description": "...",
      "evidence": "...",
      "severity": 1,
      "confidence": "medium",
      "confidence_signals": ["single signal only"],
      "reason_for_lower_confidence": "...",
      "category": "ux_papercuts"
    }
  ],
  "categories": [
    {
      "name": "bugs",
      "score": 0,
      "justification": "...",
      "issues": []
    }
  ],
  "recommend_human_review": false,
  "custom_prompt_applied": false,
  "metadata_path": "...",
  "notes": []
}
```

If `metadata_path` exists, read its JSON to enrich the summary with session
timing, duration, and command history. If timestamps are unavailable from the
CLI output, flag the omission in notes.
