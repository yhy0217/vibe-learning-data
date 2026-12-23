---
name: posthog-issue-classification
description: >
  Confidence classification, severity scoring, and routing rules for issues
  found in PostHog session replay analysis. Use when classifying, verifying,
  or routing issues from video analysis. Use this skill when: analyzing
  PostHog session replays and need to classify found issues; deciding whether
  an issue is HIGH/MEDIUM/LOW confidence; scoring bug severity on a 0-5
  scale; routing issues to "Clear Bugs" vs "Potential Issues" vs filtered;
  deduplicating the same issue across multiple sessions. Example trigger
  phrases: "classify this issue", "what's the severity of this bug", "is
  this a real bug or a replay artifact", "should this go in clear bugs or
  potential issues", "how confident are we in this finding".
metadata:
  product_area: AI_TOOLS
---

# PostHog Issue Classification

Rules for classifying issues found in session replay analysis by confidence
level and severity, and routing them to the appropriate output bucket.

**Core principle:** Prefer false negatives over false positives. Most sessions
will have ZERO high-confidence issues -- that is expected and correct. Do not
inflate issue counts to seem thorough.

**Multi-tab awareness:** PostHog sessions frequently span multiple browser
tabs. The recording switches between tabs, creating visual effects that look
like bugs (abrupt page changes, state resets, "abandoned" flows). Before
classifying ANY issue, ask: "Could this be explained by the user having
multiple tabs open?" If yes, filter it entirely.

---

## Confidence Levels

### HIGH Confidence

An issue can ONLY be classified as HIGH confidence if it meets ALL of these:

1. **Visible on-screen evidence** -- at least ONE of:
   - Visible error message, toast, modal, or alert shown to the user
   - Visible data contradiction (two conflicting values visible simultaneously
     on the SAME screen — not values seen at different points in the recording,
     which could be different tabs)
   - Visible broken state (success message shown but expected next screen never
     appears, with the user clearly stuck on the same view — not switching tabs)
2. **Severity >= 3**
3. **Multiple corroborating signals** (not just one indicator)
4. **Not a replay artifact** (does not match any known rrweb limitation pattern
   from the posthog-replay-artifacts skill)
5. **Not explainable by tab switching** -- the issue cannot be a side effect of
   the recording switching between multiple browser tabs

If an issue fails ANY of these checks:

- Clearly a replay artifact or tab-switch artifact: filter entirely
- Lacks visible evidence but seems potentially real: downgrade to MEDIUM/LOW
- Severity < 3: downgrade to potential issues

**Critical rule:** If the ONLY evidence is "user clicked X multiple times with
no visible response," this is a replay artifact. Always filter it entirely --
do not even downgrade to potential issues.

**Critical rule:** If the issue involves abrupt page changes, "abandoned"
flows, state resets, or the user appearing on a different page unexpectedly,
this is almost certainly a tab switch. Always filter entirely.

### MEDIUM Confidence

- Single signal present but not corroborated by visible on-screen evidence
- Unusual behavior without visible error message or data mismatch
- Severity 1-2 issues
- Something seems off but is NOT a replay artifact

Do NOT put "element appears unresponsive" issues in medium -- filter them
entirely.

### LOW Confidence

- Visual anomalies only without behavior correlation
- Possible replay artifacts (unresponsive elements, modals "not closing")
- Ambiguous interactions
- Severity 0 issues that still seem noteworthy

When in doubt between confidence levels, choose the lower level.

---

## Severity Scoring (0-5 Scale)

- **Default to 0**: Unless there is visible on-screen evidence
- **Severity 1-2**: Minor papercuts; typically MEDIUM or LOW confidence
- **Severity 3**: Only with visible error, data contradiction, or broken state
- **Severity 4-5**: Critical; requires visible evidence (error message or clear
  data mismatch on screen)
- **"Unresponsive in replay" alone**: Do not score >= 3; treat as replay
  artifact (severity 0)

Any issue in the high-confidence bucket must cite visible on-screen evidence as
justification.

---

## Routing Rules

| Confidence            | Severity | Destination                         |
| --------------------- | -------- | ----------------------------------- |
| HIGH                  | >= 3     | **Clear Bugs & Issues**             |
| MEDIUM                | any      | **Potential Issues (Needs Review)** |
| LOW                   | any      | **Potential Issues (Needs Review)** |
| Any (replay artifact) | any      | **Filtered (excluded)**             |

### Quality Gate for "Clear Bugs & Issues"

Before placing an issue in Clear Bugs, apply these checks in order:

1. Could this be a session replay artifact? If yes -> filter entirely
2. Could this be explained by multi-tab session behavior (tab switching)?
   If yes -> filter entirely
3. Is the ONLY evidence "unresponsive element" or "no visible response"?
   If yes -> filter entirely
4. Is the user clearly and visibly impacted (error on screen, stuck in broken
   state, seeing contradictory data on the same view)? If no -> filter or
   downgrade to Potential Issues
5. Does it have confidence = HIGH? If no -> route to Potential Issues
6. Does it have severity >= 3? If no -> route to Potential Issues
7. Are there multiple corroborating signals? If no -> route to Potential Issues

---

## Cross-Session Deduplication

When the same issue appears across multiple sessions:

- **Consolidate**: Combine into a single issue with multiple session references
- **Increase confidence**: Multiple sessions exhibiting the same problem
  strengthens the signal
- **Aggregate evidence**: Combine evidence from all sessions
- **Track session IDs**: List all session IDs where the issue appears
- **Note frequency**: Include count (e.g., "5 out of 10 sessions analyzed")

---

## Issue Data Structure

Each classified issue should include:

```json
{
  "timestamp": "mm:ss",
  "session_id": "...",
  "title": "...",
  "description": "...",
  "evidence": "...",
  "severity": 0-5,
  "confidence": "high|medium|low",
  "confidence_signals": ["visible error message", "user rage clicks"],
  "category": "bugs|weird_behavior|ux_papercuts",
  "verification_notes": "..."
}
```

For potential issues, also include:

- `reason_for_lower_confidence`: Why this isn't HIGH confidence

For filtered items, include:

- `filter_reason`: Why this was removed
- `filter_category`: `replay_artifact|privacy_masking|normal_behavior|duplicate|tab_switch`
