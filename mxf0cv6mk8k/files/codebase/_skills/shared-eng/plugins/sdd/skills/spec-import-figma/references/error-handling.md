<!-- markdownlint-disable MD040 -->

# Error Handling Patterns

This document defines how to handle errors gracefully during skill execution.

---

## Error Categories

### 1. Input Errors

Errors from invalid or malformed user input

### 2. API Errors

Errors from Figma MCP or external service failures

### 3. Structure Errors

Errors from unexpected or empty Figma file structure

### 4. Generation Errors

Errors during scenario generation process

---

## 1. Invalid Figma URL

**Trigger:** User provides malformed or invalid Figma URL

**Error Message:**

```
⚠️ Invalid Figma URL format

Expected format:
  https://www.figma.com/design/{fileKey}/?node-id={nodeId}
  https://www.figma.com/file/{fileKey}/

Example:
  https://www.figma.com/design/abc123xyz/?node-id=2002-6

Please provide a valid Figma URL.
```

**Recovery Flow:**

Prompt user to provide corrected URL:

```
What's the correct Figma URL?
```

**Validation:**

- Check for `figma.com` domain
- Check for `/design/` or `/file/` path
- Extract file key (alphanumeric string)
- Extract optional node-id parameter

---

## 2. Figma API Failure

**Trigger:** Figma MCP cannot fetch the file (4xx, 5xx, network error)

**Error Message:**

```
⚠️ Unable to fetch Figma file

This could be due to:
  • File permissions (is it private?)
  • Authentication (are you logged into Figma?)
  • Network issues
  • Invalid file key
```

**Recovery Flow:**

Use AskUserQuestion to offer options:

```javascript
{
  question: "How would you like to proceed?",
  header: "API Failure",
  options: [
    {
      label: "Retry with same URL",
      description: "Attempt to fetch the file again"
    },
    {
      label: "Try different URL",
      description: "Provide an alternative Figma link"
    },
    {
      label: "Continue without Figma",
      description: "Manually describe the design structure"
    }
  ],
  multiSelect: false
}
```

**If "Retry":**

- Wait 2 seconds
- Attempt API call again
- If fails again, offer same options

**If "Try different URL":**

- Prompt for new URL
- Validate and retry

**If "Continue without Figma":**

- Skip to Phase 3 (Ask Clarifying Questions)
- Ask additional questions to compensate for missing design analysis
- Note in output that scenarios were generated without Figma reference

---

## 3. No Frames Found

**Trigger:** Figma file/node exists but contains no frames to analyze

**Error Message:**

```
⚠️ No frames found in the specified node

The node might be:
  • Empty
  • A single component (not a frame)
  • Incorrectly specified
```

**Recovery Flow:**

Use AskUserQuestion:

```javascript
{
  question: "How would you like to proceed?",
  header: "No Frames",
  options: [
    {
      label: "Try whole file",
      description: "Fetch the entire Figma file (omit node-id)"
    },
    {
      label: "Different node ID",
      description: "Specify a different node to fetch"
    },
    {
      label: "Manual description",
      description: "Describe the structure manually"
    }
  ],
  multiSelect: false
}
```

**If "Try whole file":**

- Remove node-id parameter from URL
- Fetch entire file
- Present full file structure

**If "Different node ID":**

- Prompt: "What node ID would you like to try?"
- Update URL and retry

**If "Manual description":**

- Proceed without Figma structure
- Ask compensatory questions about design patterns

---

## 4. Empty or Minimal Structure

**Trigger:** Figma file has very limited structural information

**Warning Message:**

```
⚠️ Minimal structure detected

The Figma file has limited structural information.
I'll ask additional questions to ensure comprehensive test coverage.

Proceeding with guided questioning...
```

**Recovery Flow:**

**No user action needed.** Continue to Phase 3 but:

- Ask additional clarifying questions
- Rely more on user descriptions than automated analysis
- Request manual identification of UI patterns
- Ask for explicit frame/state descriptions

**Additional questions to ask:**

- "What UI components are visible in the design?"
- "What states or variations exist for each component?"
- "What interactions are possible in this design?"
- "Are there any flows or sequences shown?"

---

## 5. Authentication Required

**Trigger:** Figma API returns 401 or 403 (unauthorized/forbidden)

**Error Message:**

```
⚠️ Authentication required

You need to be logged into Figma to access this file.

Please:
  1. Open https://www.figma.com in your browser
  2. Log in to your Figma account
  3. Ensure you have access to the file
  4. Try again
```

**Recovery Flow:**

Wait for user confirmation:

```
Have you logged into Figma? Ready to retry?
```

Then retry the API call once.

---

## 6. Incomplete Question Responses

**Trigger:** User provides insufficient answers to clarifying questions

**Detection:**

- Feature purpose is vague or missing
- User flow unclear
- Fewer than 3 meaningful question responses

**Recovery Flow:**

**Before generation**, validate responses and prompt for clarification:

```
I need a bit more detail to generate comprehensive scenarios:

• Feature purpose: Can you elaborate on what users are trying to accomplish?
• User flow: Can you describe the step-by-step journey?
• [Other specific gaps]

Would you like to provide more details now?
```

If user declines or provides minimal detail:

- Generate fewer scenarios (15-20 instead of 30+)
- Note limitations in output
- Recommend reviewing and expanding scenarios manually

---

## 7. Generation Failures

**Trigger:** Unexpected error during scenario generation

**Error Message:**

```
⚠️ An error occurred during scenario generation

Error details: [error message]

I'll attempt to generate scenarios with a simplified approach.
```

**Recovery Flow:**

Attempt fallback generation:

1. Generate basic happy path scenarios only (5-10)
2. Use simpler templates
3. Skip complex coverage dimensions if needed
4. Deliver partial results with note about what's missing

---

## Error Handling Principles

### 1. Graceful Degradation

**Never completely fail.** Always offer:

- Retry option
- Alternative approach
- Manual fallback
- Partial results

### 2. Clear Communication

**Users should understand:**

- What went wrong
- Why it went wrong (if known)
- What options they have
- What to expect next

### 3. Actionable Recovery

**Every error should have:**

- At least 2 recovery paths
- Clear next steps
- User control over decision

### 4. Progressive Fallback

**Fallback chain:**

1. Retry with same inputs
2. Try alternative inputs
3. Manual user input
4. Simplified generation
5. Partial results

### 5. Context Preservation

**When recovering:**

- Retain previous valid responses
- Don't make user repeat themselves
- Resume from point of failure
- Maintain conversation state

---

## Error Messaging Best Practices

**DO:**

- ✅ Use friendly, non-technical language
- ✅ Explain what happened in user terms
- ✅ Offer concrete next steps
- ✅ Provide examples of correct inputs
- ✅ Use emoji sparingly for visual scanning (⚠️)

**DON'T:**

- ❌ Show raw error messages to users
- ❌ Blame the user ("You entered...")
- ❌ Use jargon ("API endpoint failed")
- ❌ Leave users stuck without options
- ❌ Lose work-in-progress

---

## Testing Error Handling

**Test these scenarios:**

1. Completely invalid URL (not a URL at all)
2. Valid URL but wrong domain
3. Figma URL but file doesn't exist (404)
4. Figma URL but no access (403)
5. Figma URL but network timeout
6. Empty Figma file
7. Single frame in file
8. User skips all clarifying questions
9. User provides one-word responses
10. API rate limiting

**Expected outcome for all:**

- Clear error message displayed
- At least 2 recovery options offered
- Skill completes (even if with partial results)
- User can always proceed somehow
