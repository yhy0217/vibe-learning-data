---
name: posthog-replay-artifacts
description:
  Comprehensive catalog of session replay artifacts and limitations inherent to
  rrweb/PostHog recordings. Use when analyzing session videos, verifying issues,
  or filtering false positives from PostHog session replay analysis.
metadata:
  product_area: AI_TOOLS
---

# PostHog Session Replay Artifact Filtering

Session replay recordings have inherent visual and behavioral limitations due to
rrweb/PostHog technology. This skill catalogs all known artifact patterns so
agents can distinguish real bugs from replay limitations.

**Core principle:** Prefer false negatives over false positives. Developer time
is valuable -- only report issues with absolute confidence they are real.

---

## Multi-Tab & Tab-Switching Sessions (always filter)

PostHog session replays frequently span **multiple browser tabs**. This is the
single largest source of false positives. The recording switches between tabs
throughout the session, which creates visual effects that look like bugs but are
completely normal. Always filter the following:

- **Abrupt page/content changes**: The recording jumps from one page to a
  completely different page (e.g., from checkout to homepage, or from one
  product to another). This is the user switching tabs, NOT broken navigation.
- **Content "disappearing" or "resetting"**: A page appears to lose its state
  or revert. This is the recording switching to a different tab where the user
  was on a different page or earlier state.
- **"Random" navigation to unrelated pages**: The user appears to jump to an
  unrelated part of the site mid-flow. This is a tab switch, not confusion.
- **Duplicate page loads**: The same page appears to load multiple times. The
  user likely has the same page open in multiple tabs.
- **Session appears to "restart"**: The recording shows what looks like a fresh
  session start (e.g., landing page) in the middle of an ongoing flow. This is
  a different tab.
- **Inconsistent UI state**: Elements that were filled/selected appear empty
  in a later frame. This is a different tab showing the same page in a
  different state.
- **Sudden context switches**: The user appears to abandon a task and start
  something unrelated, then return. Tab switching, not confusion.

**Rule**: If an apparent issue could be explained by the user having multiple
tabs open and the recording switching between them, it is NOT a bug. Filter it
entirely. Do not report it even as a potential issue.

**How to recognize tab switches**: Look for sudden, unexplained jumps between
pages or states that don't follow a logical navigation flow. If the user was on
page A, suddenly appears on page B with no visible click or navigation, and
later appears back on page A — this is tab switching.

---

## Privacy and Security Masking (always filter)

These are intentional privacy features, not bugs:

- **Obfuscated/masked text fields**: Input fields showing dots, asterisks, or
  `[text hidden]` are rrweb privacy masking
- **Placeholder text in inputs**: Forms showing `********` or masked email
  addresses like `[email protected]`
- **Blurred/pixelated images**: Due to privacy settings in the recording config
- **Masked personal data**: Credit card numbers, SSNs, passwords shown as masked
  characters

## Session Replay Technical Limitations (always filter)

These are known rrweb rendering limitations:

- **Missing hover states**: Hover effects may not replay accurately
- **Font rendering differences**: Slight font differences between replay and live
  site
- **Scroll position jumps**: Occasional scroll position inconsistencies
- **Canvas/WebGL placeholders**: Games, charts, or canvas elements show as blank
  or placeholder
- **iframe content**: Embedded iframes (ads, maps, videos) show as blank due to
  cross-origin restrictions
- **Video/audio placeholders**: Media content appears as static images or blank
- **Shadow DOM limitations**: Custom web components may not render perfectly
- **CSS animations/transitions**: Animations appear choppy or missing in replay

## Interaction Replay Artifacts (critically important -- always filter)

These are the most common source of false positives:

- **Unresponsive UI elements**: Buttons or links that appear not to respond.
  Replay does NOT show new tabs, file downloads, modals in uncaptured layers, or
  same-page updates. Always filter -- do not include in any issue list based
  solely on "no visible response."
- **Export/download buttons**: Downloads do not appear in replay. "No feedback"
  after clicking Export is expected.
- **Links opening in new tab/external**: Replay does not show the new tab. Do
  not report "link broken" based only on no visible navigation.
- **Checkboxes/toggles with no visible state change**: Often a replay artifact.
- **Modals that "don't close"**: Overlay behavior often fails to replay.
- **Product clicks with no visible effect**: Replay may not capture all state
  changes.
- **Related search/autocomplete interactions**: Dropdown or suggestion
  interactions may not replay properly.

**Rule**: If the ONLY evidence for an issue is "user clicked X (possibly
multiple times) and there was no visible response in the replay," do NOT report
it at all. Filter entirely from all output -- not even as a potential issue.

## User Behavior Patterns (not bugs -- filter)

Normal user behavior that should not be reported:

- **Long idle periods**: User may have switched tabs, been reading, or been
  interrupted. Do not treat idle time alone as evidence of confusion.
- **Inactivity timeouts**: User being AFK is not a bug.
- **Clicking non-clickable elements**: User exploring or clicking something that
  works but doesn't show in replay.
- **Multiple clicks on same element**: Could be user impatience, not necessarily
  a bug (unless a visible error appears).
- **Backtracking/navigation changes**: Normal user exploration, not necessarily
  confusion.

## Normal Application Behavior (filter)

Expected application states that are not issues:

- **Loading states**: Spinners, skeleton screens, "Loading..." text
- **Ad rendering delays**: Brief delays or placeholder boxes for ads
- **Cookie banners**: Standard cookie consent banners
- **Third-party widget delays**: Chat widgets, analytics, integrations loading
- **Network delays**: Brief pauses while data loads
- **Progressive enhancement**: Features loading in stages

---

## What TO Report (real issues)

Only report issues with VISIBLE ON-SCREEN evidence that represent a **clearly
broken user experience**. The user must be visibly impacted — seeing an error,
stuck in a broken state, or confronted with contradictory data. Ambiguous
situations are NOT reportable.

**Before reporting ANY issue, ask:** "Could this be explained by the user
having multiple tabs open?" If yes, do NOT report it.

At least one of these must be directly observable in the replay (not inferred):

1. **Visible error message**: Error message, toast, modal, or "Something went
   wrong" text actually shown on screen to the user.
   - Example: Red error banner saying "Payment failed" visible on screen
   - Example: Toast "Unable to save changes" visible

2. **Visible data contradiction**: Two conflicting values visible at the same
   time on the SAME screen/view (not across tab switches).
   - Example: Cart shows "3 items" but list displays 5 products
   - Example: Shipping shows $23.54 in one place and $0.00 in another
   - NOT: Different values seen at different points in the recording (could be
     different tabs)

3. **Visible broken state**: Success/next step expected but never appears and
   user is clearly stuck on the same view with no tab switching occurring.
   - Example: Form shows "Submitted" but next screen never appears
   - Example: Loading completes but page content never renders
   - NOT: User "abandons" a flow (they may have completed it in another tab)

4. **Visible accessibility failure**: User clearly cannot proceed due to
   something visible (e.g., unreadable text, unfindable button) and gives up.

---

## Quick Reference: Filter vs Report

| Signal                                       | Action                                      |
| -------------------------------------------- | ------------------------------------------- |
| Password field showing dots/asterisks        | **Filter** (privacy masking)                |
| Blurry profile image                         | **Filter** (privacy setting)                |
| Empty iframe box                             | **Filter** (cross-origin restriction)       |
| Button appears unresponsive                  | **Filter** (replay artifact)                |
| Export button "no feedback"                  | **Filter** (downloads not in replay)        |
| Link "no visible navigation"                 | **Filter** (new tab not shown)              |
| Long idle period                             | **Filter** (user may have switched tabs)    |
| Abrupt jump to unrelated page                | **Filter** (tab switch)                     |
| Page state resets unexpectedly               | **Filter** (tab switch to different tab)    |
| User "abandons" flow then returns            | **Filter** (tab switch)                     |
| Content differs between two points in time   | **Filter** (likely different tabs)          |
| User appears confused by navigation          | **Filter** (unless visible error on screen) |
| Visible error toast on screen                | **Report** (real bug)                       |
| Two different prices on same screen/view     | **Report** (data contradiction)             |
| Form says "Submitted" but stuck on same view | **Report** (broken state)                   |
