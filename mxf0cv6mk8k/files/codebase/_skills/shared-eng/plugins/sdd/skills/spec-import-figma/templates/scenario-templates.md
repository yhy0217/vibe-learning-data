# Scenario Templates

Reusable Gherkin scenario patterns for common test cases. Use these as starting points and customize with feature-specific details.

---

## Template Usage

1. **Select appropriate template** based on scenario type
2. **Replace variables** in `{BRACKETS}` with actual values
3. **Add Figma reference** as comment before scenario
4. **Customize steps** to match specific feature behavior
5. **Add assertions** relevant to your use case

---

## Happy Path Templates

### Template 1: First-Time User

```gherkin
# 📐 Figma: [{FRAME_NAME}]({FIGMA_URL})

Scenario: First-time user completes {PRIMARY_ACTION}
  Given I am a new {USER_TYPE}
  And I have never used {FEATURE_NAME} before
  And I have {PREREQUISITES}
  When I navigate to {ENTRY_POINT}
  Then I should see {ONBOARDING_ELEMENTS}
  And I should see guidance explaining {PURPOSE}

  When I {PRIMARY_ACTION}
  Then I should see {SUCCESS_CONFIRMATION}
  And {DATA_SHOULD_BE_SAVED}
  And I should be able to {NEXT_ACTION}
```

### Template 2: Returning User

```gherkin
Scenario: Returning user {PERFORMS_ACTION} with existing data
  Given I am a returning {USER_TYPE}
  And I have previously {ESTABLISHED_STATE}
  When I navigate to {FEATURE_NAME}
  Then my previous {DATA_TYPE} should be pre-loaded
  And I should see {COUNT} {ITEMS}

  When I {MODIFY_ACTION}
  And I save my changes
  Then my updates should be persisted
  And I should see confirmation: "{MESSAGE}"
```

---

## User Interaction Templates

### Template 3: Search

```gherkin
Scenario: User searches {LIST_NAME} by {CRITERIA}
  Given I am viewing {LIST_NAME}
  And I have {COUNT} {ITEMS} available
  When I type "{SEARCH_TERM}" in the search box
  Then the list should filter in real-time
  And I should only see items matching "{SEARCH_TERM}"
  And the item count should show "{COUNT} items found"

  When I clear the search box
  Then all {ITEMS} should be displayed again

  # No results case
  When I search for "{NONEXISTENT_TERM}"
  Then I should see a "No items found" message
  And I should see a suggestion to modify my search
```

### Template 4: Single Selection

```gherkin
Scenario: User selects individual {ITEMS}
  Given I am viewing {LIST_NAME}
  And no items are currently selected
  And the "{ACTION_BUTTON}" button is disabled

  When I click the checkbox next to "{ITEM_1}"
  Then the item should be marked as selected
  And the item row should be highlighted
  And the selection count should show "1 item selected"
  And the "{ACTION_BUTTON}" button should become enabled

  When I click the checkbox next to "{ITEM_2}"
  Then both items should be selected
  And the selection count should show "2 items selected"

  When I deselect "{ITEM_1}"
  Then only "{ITEM_2}" should be selected
  And the "{ACTION_BUTTON}" button should remain enabled
```

### Template 5: Bulk Selection

```gherkin
Scenario: User selects all {ITEMS} using bulk control
  Given I am viewing {LIST_NAME}
  And I have {COUNT} {ITEMS} available
  And no items are currently selected

  When I click the "Select All" checkbox
  Then all {COUNT} items should be selected
  And all item checkboxes should be checked
  And the selection count should show "{COUNT} items selected"

  When I click the "Select All" checkbox again
  Then all items should be deselected
  And the selection count should show "0 items selected"
  And the "{ACTION_BUTTON}" button should be disabled

  # Indeterminate state
  When I manually select {PARTIAL_COUNT} items
  Then the "Select All" checkbox should show an indeterminate state
  And the selection count should show "{PARTIAL_COUNT} items selected"
```

### Template 6: Save/Submit

```gherkin
Scenario: User successfully saves {DATA_TYPE}
  Given I have {MADE_CHANGES}
  And the "{SAVE_BUTTON}" button is enabled

  When I click the "{SAVE_BUTTON}" button
  Then a loading indicator should appear
  And the button should be disabled during save
  And a {HTTP_METHOD} request should be sent to {API_ENDPOINT}

  When the save completes successfully
  Then a success message should display: "{MESSAGE}"
  And I should {NEXT_STATE}
  And my changes should be persisted

  # Verification
  When I refresh the page
  Then my saved changes should still be present
```

### Template 7: Cancel

```gherkin
Scenario: User cancels {ACTION} without saving changes
  Given I am {PERFORMING_ACTION}
  And I have made unsaved changes

  When I click the "{CANCEL_BUTTON}" button
  Then a confirmation dialog should appear
  And the dialog should ask "Discard changes?"
  And the dialog should have "Yes, Discard" and "No, Keep Editing" buttons

  When I click "Yes, Discard"
  Then the {MODAL_OR_VIEW} should close
  And I should return to {PREVIOUS_STATE}
  And no changes should be saved

  # Verification
  When I re-open {FEATURE}
  Then my previous state should be loaded
  And the unsaved changes should not be present
```

---

## Error Handling Templates

### Template 8: API Failure

```gherkin
Scenario: {ACTION} fails due to API error
  Given I am {PERFORMING_ACTION}
  And the backend API is experiencing issues

  When I {TRIGGER_API_CALL}
  Then an error message should display
  And the message should say "{USER_FRIENDLY_MESSAGE}"
  And I should remain on the current screen
  And my {INPUT_OR_SELECTIONS} should be preserved
  And I should see a "Retry" button

  When I click "Retry"
  Then the operation should be attempted again
```

### Template 9: Network Timeout

```gherkin
Scenario: {ACTION} times out during network request
  Given I am {PERFORMING_ACTION}
  And the network connection is slow

  When I {TRIGGER_ACTION}
  Then a loading indicator should appear
  And the action button should be disabled

  When the request takes longer than {TIMEOUT_SECONDS} seconds
  Then a timeout error should display
  And I should see "The request is taking longer than expected"
  And I should have options to:
    | Option              | Action                          |
    | Keep Waiting        | Continue waiting for response   |
    | Cancel and Retry    | Abort and try again             |
    | Save Draft Locally  | Save to browser storage         |
```

### Template 10: Validation Error

```gherkin
Scenario: User submits {FORM} with validation errors
  Given I am filling out {FORM_NAME}

  When I leave {REQUIRED_FIELD} empty
  And I click "{SUBMIT_BUTTON}"
  Then the form should not submit
  And I should see an error message: "{FIELD} is required"
  And the invalid field should be highlighted
  And focus should move to the first invalid field

  When I fill in the {REQUIRED_FIELD}
  And I click "{SUBMIT_BUTTON}" again
  Then the error should clear
  And the form should submit successfully
```

---

## Edge Case Templates

### Template 11: Empty State

```gherkin
Scenario: User views {FEATURE} with no {ITEMS}
  Given I am a {USER_TYPE} with no {ITEMS}

  When I navigate to {FEATURE}
  Then I should see an empty state message
  And the message should say "{HELPFUL_MESSAGE}"
  And I should see a "{CTA_BUTTON}" button
  And {FUNCTIONAL_ELEMENTS} should be hidden or disabled

  When I click "{CTA_BUTTON}"
  Then I should be guided to {CREATE_OR_ADD_FLOW}
```

### Template 12: Maximum Limit

```gherkin
Scenario: User reaches maximum limit for {ITEMS}
  Given I have {MAX_MINUS_ONE} {ITEMS}
  And the maximum limit is {MAX_LIMIT}

  When I try to add one more {ITEM}
  Then the {ITEM} should be added successfully
  And I should see a warning: "You've reached the maximum limit"

  When I try to add another {ITEM}
  Then the action should be prevented
  And I should see an error: "Maximum limit of {MAX_LIMIT} reached"
  And I should see guidance on how to proceed
  And the "{ADD_BUTTON}" should be disabled
```

### Template 13: All Items Already Selected

```gherkin
Scenario: User views {FEATURE} with all {ITEMS} already selected
  Given I have {COUNT} {ITEMS} available
  And all {COUNT} {ITEMS} are already selected

  When I open {FEATURE}
  Then all checkboxes should be pre-checked
  And the "Select All" checkbox should be checked
  And the count should show "{COUNT} of {COUNT} selected"
  And I should see a message: "All {ITEMS} are already selected"
  And the "{ACTION_BUTTON}" should be enabled
```

---

## Accessibility Templates

### Template 14: Keyboard Navigation

```gherkin
Scenario: User navigates {FEATURE} with keyboard only
  Given I am using keyboard navigation only
  And I am viewing {FEATURE}

  When I press Tab
  Then focus should move to {FIRST_ELEMENT}
  And the focus indicator should be clearly visible

  When I press Tab again
  Then focus should move to {NEXT_ELEMENT}

  When I press Shift+Tab
  Then focus should move back to {PREVIOUS_ELEMENT}

  When I press Enter or Space on {ACTIONABLE_ELEMENT}
  Then the action should trigger

  When I press Escape on {MODAL_OR_DIALOG}
  Then the {ELEMENT} should close
  And focus should return to the trigger element
```

### Template 15: Screen Reader

```gherkin
Scenario: Screen reader announces {FEATURE} state correctly
  Given I am using a screen reader
  And I am navigating {FEATURE}

  Then the {CONTAINER} should have aria-label "{LABEL}"
  And the {CONTAINER} should have role="{ROLE}"

  When I navigate to {INTERACTIVE_ELEMENT}
  Then the screen reader should announce:
    """
    {ELEMENT_LABEL}, {ROLE}, {STATE}, {POSITION}
    """

  When I interact with {ELEMENT}
  Then the screen reader should announce the result:
    """
    {RESULT_DESCRIPTION}
    """

  # Live regions
  When {DYNAMIC_CONTENT} changes
  Then the screen reader should announce:
    """
    {CHANGE_DESCRIPTION}
    """
```

---

## Responsive Design Templates

### Template 16: Mobile View

```gherkin
Scenario: {FEATURE} displays correctly on mobile device
  Given I am using a mobile device with {WIDTH}px width
  And I am viewing {FEATURE}

  Then the {FEATURE} should be fully visible without horizontal scroll
  And the layout should adapt to mobile ({LAYOUT_DESCRIPTION})
  And images should be appropriately sized
  And text should be readable without zooming
  And tap targets should be at least 44x44 pixels

  # Mobile-specific interactions
  When I tap {ELEMENT}
  Then I should see visual feedback (ripple effect)
  And the action should trigger

  When I use touch gestures (swipe, pinch)
  Then the appropriate actions should occur
```

---

## Performance Templates

### Template 17: Load Time

```gherkin
Scenario: {FEATURE} meets load time requirements
  Given I have {CONTEXT}

  When I navigate to {FEATURE}
  Then the page should become interactive within {N} seconds

  # Web Vitals
  And First Contentful Paint (FCP) should be < {N} seconds
  And Largest Contentful Paint (LCP) should be < {N} seconds
  And Time to Interactive (TTI) should be < {N} seconds
  And Cumulative Layout Shift (CLS) should be < {THRESHOLD}
```

---

## Cross-Cutting Concern Templates

### Template 18: Analytics Tracking

```gherkin
Scenario: User interactions are properly tracked
  Given analytics tracking is enabled
  And I am using {FEATURE}

  When {EVENT_OCCURS}
  Then an analytics event should fire:
    | Event Name      | Properties              |
    | {EVENT_NAME}    | {PROPERTY}: {VALUE}     |
    |                 | {PROPERTY}: {VALUE}     |

  And the event should be sent to {ANALYTICS_SERVICE}
```

### Template 19: State Persistence

```gherkin
Scenario: {STATE} persists after browser refresh
  Given I am using {FEATURE}
  And I have {MADE_CHANGES}
  But I have not saved yet

  When I refresh the browser
  Then {FEATURE} should still be in the same state
  And my {CHANGES} should still be present
  And I should see a notification: "Your draft has been restored"
  And I should have the option to "Clear Draft"
```

### Template 20: Feature Flag

```gherkin
Scenario: Feature flag controls {FEATURE} availability
  Given the feature flag "{FLAG_NAME}" is {ENABLED_OR_DISABLED}

  When I navigate to {ENTRY_POINT}
  Then I should {SEE_OR_NOT_SEE} {FEATURE}

  # Enabled behavior
  When the flag is enabled
  Then {NEW_BEHAVIOR} should occur

  # Disabled behavior
  When the flag is disabled
  Then {OLD_BEHAVIOR} should occur
  And no errors should occur
  And the user experience should remain coherent
```

---

## Scenario Outline Template

```gherkin
Scenario Outline: {DESCRIPTION} with various {INPUTS}
  Given {PRECONDITION}
  When I {ACTION} with "<input>"
  Then I should see "<result>"
  And {ADDITIONAL_ASSERTION} should be "<state>"

  Examples:
    | input              | result                  | state    |
    | {VALID_INPUT_1}    | {EXPECTED_RESULT_1}     | {STATE}  |
    | {VALID_INPUT_2}    | {EXPECTED_RESULT_2}     | {STATE}  |
    | {INVALID_INPUT}    | {ERROR_MESSAGE}         | {STATE}  |
    | {EDGE_CASE}        | {EDGE_RESULT}           | {STATE}  |
```

---

## Variable Reference

Common variables used in templates:

**User & Context:**

- `{USER_TYPE}` - Type of user (brand, retailer, admin, etc.)
- `{FEATURE_NAME}` - Name of the feature being tested
- `{PREREQUISITES}` - Required setup or state
- `{ENTRY_POINT}` - Where user starts (page, button, link)

**UI Elements:**

- `{FRAME_NAME}` - Name from Figma frame
- `{FIGMA_URL}` - Link to Figma with node ID
- `{ACTION_BUTTON}` - Primary action button name
- `{CANCEL_BUTTON}` - Cancel/close button name
- `{SAVE_BUTTON}` - Save/submit button name

**Data:**

- `{ITEMS}` - Type of items (products, users, orders, etc.)
- `{COUNT}` - Number of items
- `{DATA_TYPE}` - Type of data being managed
- `{LIST_NAME}` - Name of list or collection

**Actions:**

- `{PRIMARY_ACTION}` - Main user action
- `{MODIFY_ACTION}` - Editing/changing action
- `{TRIGGER_ACTION}` - Action that starts a process

**Results:**

- `{SUCCESS_CONFIRMATION}` - Success message or state
- `{ERROR_MESSAGE}` - Error message text
- `{NEXT_STATE}` - Where user goes after action

**Technical:**

- `{API_ENDPOINT}` - API URL or path
- `{HTTP_METHOD}` - GET, POST, PUT, DELETE
- `{TIMEOUT_SECONDS}` - Timeout threshold

---

## Usage Example

**Starting with template:**

```gherkin
Scenario: User searches {LIST_NAME} by {CRITERIA}
  When I type "{SEARCH_TERM}" in the search box
  Then I should see items matching "{SEARCH_TERM}"
```

**After customization:**

```gherkin
# 📐 Figma: [Product Selection Modal](https://figma.com/...)

Scenario: User searches product list by name
  Given I am viewing the product selection modal
  And I have 150 products available
  When I type "ceramic" in the search box
  Then the list should filter in real-time
  And I should only see products matching "ceramic"
  And the product count should show "12 products found"
```
