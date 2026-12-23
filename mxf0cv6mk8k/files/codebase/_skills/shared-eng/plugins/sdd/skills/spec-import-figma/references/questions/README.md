<!-- markdownlint-disable MD040 -->

# Clarifying Questions Reference

Question templates for gathering information needed to generate comprehensive test scenarios from Figma designs.

---

## Question Strategy

**Goals:**

1. Understand feature purpose and user goals
2. Identify specific behaviors not visible in designs
3. Clarify edge cases and error scenarios
4. Determine integration points and dependencies
5. Specify non-functional requirements

**Approach:**

- Ask 5-7 targeted questions
- Always ask core questions
- Add pattern-specific questions based on detected UI patterns
- Keep questions focused and actionable
- Provide examples to guide answers

---

## Core Questions (Always Ask)

### 1. Feature Purpose

**Question:**

```
What is the main goal of this feature from the user's perspective?

Example: "Allow brands to connect their catalog products without friction"
```

**Why ask:**

- Frames all scenarios around user value
- Helps write user-focused Gherkin
- Identifies primary happy path

**Follow-up if unclear:**

```
What problem does this feature solve for users?
What would success look like?
```

---

### 2. Target Users

**Question:**

```
Who are the primary users of this feature?

Options:
□ First-time users (no prior experience)
□ Returning users (have used before)
□ Admin/power users (advanced capabilities)
□ Multiple user types (specify roles/permissions)
□ Other: [specify]
```

**Why ask:**

- Different user types have different flows
- Affects onboarding/guidance scenarios
- Identifies permission-based scenarios

**Follow-up:**

```
Do different user types see different UI or have different capabilities?
Are there role-based access controls?
```

---

### 3. Primary User Flow

**Question:**

```
What is the happy path through this experience?

Describe the key steps a user takes from start to completion.

Example:
1. User clicks "Setup Catalog" button
2. User sees product selection modal
3. User selects products
4. User clicks "Continue"
5. User sees success confirmation
```

**Why ask:**

- Establishes the main scenario to test
- Identifies sequence of actions
- Reveals multi-step flows

**Follow-up:**

```
Are there any steps users can skip?
Can users go back to previous steps?
Is progress saved between steps?
```

---

## Pattern-Specific Questions

### Modal/Dialog Patterns

**Trigger Behavior:**

```
What triggers this modal to open?

Options:
□ Button click: [button name]
□ Link click: [link text]
□ Automatic on page load
□ Timed delay (e.g., after 10 seconds)
□ User action completion (e.g., after saving)
□ Feature flag: [flag name]
□ Other: [specify]
```

**Close Behavior:**

```
How can users close this modal?

Select all that apply:
□ X button in corner
□ Cancel button
□ Escape key
□ Click on backdrop/overlay
□ After successful form submission
□ Other: [specify]
```

**Unsaved Changes:**

```
What happens if users try to close the modal with unsaved changes?

Options:
□ Warning dialog: "Are you sure you want to discard changes?"
□ Changes auto-save
□ No warning (changes are discarded)
□ Modal cannot be closed until saved
```

**Content:**

```
Does the modal content scroll, or is it fixed height?
Are there tabs or multiple sections within the modal?
```

---

### List/Table Patterns

**Data Source:**

```
What data populates this list?

□ API endpoint: [specify]
□ Static data
□ User-generated content
□ Real-time updates
□ Paginated response

How many items would a typical user have?
- Minimum: [N]
- Typical: [N]
- Maximum: [N]
```

**Search & Filter:**

```
What search and filter capabilities exist?

Search:
□ Real-time (as you type)
□ On Enter key
□ Search button click
□ Search across fields: [list fields]

Filters:
□ Filter by: [dimension 1]
□ Filter by: [dimension 2]
□ Multiple filters use AND / OR logic?
□ Saved filter presets?
```

**Sorting:**

```
What sorting options are available?

□ Sort by: [column/field 1]
□ Sort by: [column/field 2]
□ Default sort: [field] [asc/desc]
□ Multiple column sorting?
□ Remember user's sort preference?
```

**Pagination:**

```
How is pagination handled?

Options:
□ Offset pagination (page 1, 2, 3...)
□ Cursor pagination (next/previous)
□ Infinite scroll (load more on scroll)
□ "Load More" button
□ Virtual scrolling

Items per page: [N]
```

**Selection:**

```
Can users select items? What happens then?

□ Single selection only
□ Multiple selection (checkboxes)
□ Select all (current page / all pages)

Bulk actions available:
□ Delete selected
□ Export selected
□ Update selected
□ Other: [specify]
```

**Empty State:**

```
What message should users see when the list is empty?

Empty state message: "[your message]"
Call-to-action: "[button text]" → [action]
```

---

### Form Patterns

**Required Fields:**

```
Which fields are required?

List all required fields and their validation rules:
- [Field 1]: Required, [additional rules]
- [Field 2]: Required, [additional rules]
```

**Validation Rules:**

```
What validation rules apply?

For each field, specify:
- [Field name]:
  • Type: [text/email/phone/number/date/etc.]
  • Min length: [N]
  • Max length: [N]
  • Pattern: [regex or description]
  • Custom rule: [describe]
```

**Validation Timing:**

```
When is validation performed?

□ Real-time (as user types)
□ On blur (when field loses focus)
□ On submit (when user clicks submit)
□ Combination: [specify]
```

**Error Display:**

```
How are validation errors displayed?

□ Inline below field
□ At top of form
□ Toast notification
□ Field border turns red
□ Error summary at bottom

Error message format: [example]
```

**Conditional Fields:**

```
Are there conditional fields that show/hide?

If [field A] = [value], then show [field B]
List all conditional field rules:
- [Rule 1]
- [Rule 2]
```

**Submit Behavior:**

```
What happens when the form is submitted?

□ API call to: [endpoint]
□ Navigate to: [page]
□ Show success message: "[message]"
□ Close modal/dialog
□ Stay on page with updated state
□ Other: [specify]
```

---

### Navigation Patterns

**Tab Navigation:**

```
How do tabs work?

□ URL updates when tab changes
□ Deep linking supported (can link directly to tab)
□ State preserved when switching tabs
□ Can switch tabs with unsaved changes in current tab?
□ Default tab: [tab name]
```

**Multi-Step Wizard:**

```
Describe the wizard flow:

Steps:
1. [Step 1 name] - Purpose: [brief description]
2. [Step 2 name] - Purpose: [brief description]
3. [Step 3 name] - Purpose: [brief description]

□ Can users skip steps?
□ Can users go back to previous steps?
□ Is progress saved between steps?
□ What happens if user abandons mid-flow?
```

**Breadcrumbs:**

```
What should the breadcrumb trail show?

Current path: [Parent] > [Child] > [Current Page]

□ All levels clickable
□ Shows current location only
□ Reflects navigation hierarchy
```

---

### Search Patterns

**Search Behavior:**

```
How does search work?

□ Real-time results (as you type)
□ Search on Enter key
□ Minimum characters before searching: [N]
□ Debounce delay: [ms]

Search scope:
□ Searches across: [field 1, field 2, field 3]
□ Exact match / Partial match / Fuzzy match
□ Case sensitive / Case insensitive
```

**Search Suggestions:**

```
Are there search suggestions or autocomplete?

□ Yes, suggestions appear after [N] characters
□ Suggestions based on: [recent searches / popular terms / matching items]
□ Maximum suggestions shown: [N]
□ Can navigate with keyboard arrows
```

**Search History:**

```
Is search history saved?

□ Yes, recent searches saved (how many: [N])
□ Can clear search history
□ Persists across sessions
```

---

## Domain-Specific Questions

### Data & Integration

**Question:**

```
What backend systems or APIs does this feature interact with?

For each integration:
- API endpoint: [URL/path]
- Method: [GET/POST/PUT/DELETE]
- Request payload: [describe]
- Response format: [describe]
- Authentication: [type]

External services:
□ Stripe (payments)
□ Auth provider: [name]
□ Email service: [name]
□ Analytics: [name]
□ Other: [specify]
```

**Question:**

```
What test data is needed?

User accounts:
- [User type 1]: [attributes]
- [User type 2]: [attributes]

Test data:
- [Data type 1]: [quantity and attributes]
- [Data type 2]: [quantity and attributes]

Special cases:
- Empty state data
- Maximum limit data
- Edge case data
```

---

### Edge Cases

**Question:**

```
What edge cases should we cover?

Select all that apply:
□ Empty state (no data available)
□ Single item (minimum data)
□ Maximum limit reached
□ Duplicate items/conflicts
□ Very long text/names (overflow)
□ Special characters in input
□ Expired data/sessions
□ Already completed/selected
□ Other: [specify]

Describe any specific edge cases for this feature:
[Free form response]
```

---

### Permissions & Access

**Question:**

```
Are there role-based access controls or permissions?

User roles:
□ [Role 1]: Can [capabilities]
□ [Role 2]: Can [capabilities]
□ [Role 3]: Can [capabilities]

Feature permissions:
□ All users can access
□ Requires: [permission/flag]
□ Restricted to: [user types]

What happens when unauthorized users try to access?
□ Redirect to login
□ Show "Access Denied" message
□ Hide feature entirely
□ Other: [specify]
```

---

### Error Scenarios

**Question:**

```
What error scenarios should we test?

API/Backend errors:
□ 400 Bad Request → Show: "[message]"
□ 401 Unauthorized → Action: [redirect to login]
□ 403 Forbidden → Show: "[message]"
□ 404 Not Found → Show: "[message]"
□ 500 Server Error → Show: "[message]"
□ 503 Service Unavailable → Show: "[message]"
□ Network timeout → Action: [retry / show error]

Validation errors:
□ [Error type 1] → Message: "[message]"
□ [Error type 2] → Message: "[message]"

Data errors:
□ Duplicate detection
□ Conflict resolution
□ Stale data handling
```

---

### Feature Flags

**Question:**

```
Are there feature flags controlling this feature?

□ Yes, flag name: "[flag_name]"
  - When enabled: [behavior]
  - When disabled: [behavior]

□ No feature flags
□ Multiple flags (list them):
  - [Flag 1]: [purpose]
  - [Flag 2]: [purpose]
```

---

### Performance & Scale

**Question:**

```
What are the performance requirements?

Load time:
- Initial page load: < [N] seconds
- Search/filter response: < [N] ms
- Form submission: < [N] seconds

Scale:
- Expected concurrent users: [N]
- Maximum items to display: [N]
- Pagination/virtualization threshold: [N] items

Performance optimizations:
□ Lazy loading images
□ Virtual scrolling
□ Debounced search
□ Cached results
□ Other: [specify]
```

---

### Analytics

**Question:**

```
What analytics events should be tracked?

For each key interaction:
- Event name: "[event_name]"
- Properties: [property1: value, property2: value]
- When: [trigger condition]

Examples:
- page_viewed: { page: "product_selection", user_type: "brand" }
- product_selected: { product_id: "123", method: "search" }
- form_submitted: { form: "catalog_connect", success: true }
```

---

## Question Sequencing

### Recommended Order

1. **Start with Core Questions** (feature purpose, users, happy path)
2. **Add Pattern-Specific Questions** (based on detected UI patterns)
3. **Follow Up with Domain Questions** (data, permissions, errors)
4. **Finish with Non-Functional** (performance, analytics)

### Example Sequence

For a **Modal with Product Selection List:**

```
1. What is the main goal of this feature? (core)
2. Who are the primary users? (core)
3. What is the happy path? (core)
4. What triggers the modal to open? (modal-specific)
5. What filtering/search capabilities exist? (list-specific)
6. What happens when users select products? (interaction-specific)
7. What APIs does this call? (domain)
8. What error scenarios should we cover? (domain)
```

---

## Question Customization

### When to Ask More Questions

- **Complex flows:** Add questions about navigation, state management
- **Critical features:** Add questions about error handling, rollback
- **Data-heavy:** Add questions about pagination, performance
- **Multi-user:** Add questions about permissions, collaboration
- **New/experimental:** Add questions about feature flags, analytics

### When to Skip Questions

- **Obvious from design:** Don't ask if Figma clearly shows the answer
- **Standard patterns:** Skip if using common, well-understood patterns
- **Redundant:** Don't ask multiple questions about the same thing

---

## Answer Format Guidance

**For users:**
Encourage specific, actionable answers:

✅ Good:

```
Q: What triggers the modal?
A: Clicking the "Add to Catalog" button in the Products page header
```

❌ Bad:

```
Q: What triggers the modal?
A: A button
```

✅ Good:

```
Q: What validation rules apply?
A:
- Email: Must match format name@domain.com
- Password: Min 8 chars, 1 uppercase, 1 number
- Phone: Optional, format (XXX) XXX-XXXX
```

❌ Bad:

```
Q: What validation rules apply?
A: Standard validation
```

---

## Usage in Skill

**In Phase 3 (Ask Clarifying Questions):**

1. Review Figma structure analysis
2. Identify detected patterns
3. Select relevant question templates
4. Customize questions with specific details from Figma
5. Ask 5-7 most important questions
6. Use answers to generate comprehensive scenarios

**Template Application:**

```
Detected: Modal + List + Selection

Questions to ask:
- Core: Feature purpose ✓
- Core: User types ✓
- Core: Happy path ✓
- Modal: What triggers it? ✓
- List: Search/filter capabilities? ✓
- Selection: Bulk actions? ✓
- Domain: What APIs? ✓

Total: 7 questions
```
