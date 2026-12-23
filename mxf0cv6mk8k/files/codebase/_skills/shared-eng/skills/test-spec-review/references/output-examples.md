# Output Examples

Reference for Step 6. The **good** example matches reviewer feedback from
#test-spec-reviews (July 2025).

---

## Bad (too long, duplicative, fluffy)

Problems illustrated:

- Summary repeats what the author already wrote
- Prompts table echoed back
- Separate severity sections and Action Items sections
- Low-priority items get full paragraphs
- Same gap appears multiple times

```markdown
## Test Spec Review: Polish Test Spec

**Status:** Follow-ups 🟡

### Summary

This spec covers Polish language localization across retailer web and mobile...
[4 sentences restating the spec]

### Codebase Signals

| Name | Repo | In Spec? | Gap |
| ... full table ...

### Section Findings

#### Feature Summary — 🟡

The summary describes localization but does not name the experiment key...

#### Test Setup — 🟡

Several TBD items remain...

[continues for Scope, Prompts, Test Plan]

### Prompts Table

| # | Prompt category | Checked? | Notes |
| ... entire table copied from spec ...

### Follow-ups

1. No TestFlight link...
2. TBD sign-up accounts...

### Suggestions

- Add ENABLE_POLISH_LANGUAGE_260624...
- Add control arm instructions...

### Questions

- XP start date (July 31) is after launch (July 27). How will testers bucket?

### Action Items

1. Add mobile build links
2. Fill in TBD setup items
3. Document experiment key
   ...
```

---

## Good (action-items only, scannable)

```markdown
## Test Spec Review: Polish Test Spec

**Status:** Follow-ups 🟡

**Action items**

1. 🟡 [Setup] Replace TBD for sign-up, logged-out, and brand web accounts — sign-up is an XP bucketing moment.
2. 🟡 [Mobile] Add TestFlight + APK links for iOS/Android flows in the test plan — skip if iOS is out of scope per eng spec.
3. 🟡 [Setup] Add `ENABLE_POLISH_LANGUAGE_260624` to Test Setup — required per eng spec, not listed.
4. 🟡 [Test plan] Add control-arm cases for both XP bucketing moments.
5. ❓ [Scope] Confirm how to reproduce bucketing before XP start (July 31) if testing earlier.
```

---

## Good (LGTM)

```markdown
## Test Spec Review: Brand Carousel Refresh

**Status:** LGTM ✅ — no follow-ups; spec is ready for the testing party.
```
