<!-- markdownlint-disable MD036 -->

# Scenario Types Reference

Comprehensive catalog of scenario patterns and templates for generating Gherkin test scenarios from Figma designs.

---

## Table of Contents

1. [Happy Path Scenarios](#happy-path-scenarios)
2. [User Interaction Scenarios](#user-interaction-scenarios)
3. [Error Handling Scenarios](#error-handling-scenarios)
4. [Edge Case Scenarios](#edge-case-scenarios)
5. [Accessibility Scenarios](#accessibility-scenarios)
6. [Responsive Design Scenarios](#responsive-design-scenarios)
7. [Performance Scenarios](#performance-scenarios)
8. [Cross-Cutting Concern Scenarios](#cross-cutting-concern-scenarios)

---

## Happy Path Scenarios

### First-Time User Journey

**When to use:** User encountering feature for the first time

**Template:**

```gherkin
Scenario: First-time user completes [primary action]
  # 📐 Figma: [Frame Name]({figma-url})
  Given I am a new user who has never used [feature]
  And I have [necessary prerequisites]
  When I navigate to [feature entry point]
  Then I should see [welcome/onboarding elements]
  And I should be guided to [primary action]
  When I complete [primary action]
  Then I should see [success confirmation]
  And [data should be saved/state should update]
```

**Example:**

```gherkin
Scenario: First-time brand user sets up catalog connect
  Given I am a new brand user
  And I have products in my catalog
  When I navigate to the Catalog Connect section
  Then I should see a welcome message
  And I should see helpful guidance
  When I select my products and click Continue
  Then I should see a success message
  And my products should be connected to the catalog
```

---

### Returning User Flow

**When to use:** User with existing data/history using the feature

**Template:**

```gherkin
Scenario: Returning user [performs action] with existing data
  Given I am a returning user
  And I have previously [established state]
  When I navigate to [feature]
  Then my previous [data/selections/preferences] should be loaded
  And I should be able to [modify/extend] my existing [data]
  When I save my changes
  Then my updates should be persisted
  And I should see confirmation of changes
```

---

### Power User Shortcuts

**When to use:** Advanced user taking efficient path

**Template:**

```gherkin
Scenario: Power user uses [shortcut/bulk action]
  Given I am an experienced user
  And I understand [feature mechanics]
  When I use [keyboard shortcut / bulk action / advanced feature]
  Then the action should complete efficiently
  And I should see [feedback appropriate for power users]
```

---

## User Interaction Scenarios

### Search and Filter

**Pattern: Real-time search with filtering**

**Template:**

```gherkin
Scenario: User searches for [items] using [search mechanism]
  Given I am viewing [list/table of items]
  And I have [N] items available
  When I type "[search term]" in the search box
  Then the list should filter in real-time
  And I should only see items matching "[search term]"
  And the item count should update to show filtered results

  When I clear the search box
  Then all items should be displayed again

  # Edge case
  When I search for "[nonexistent term]"
  Then I should see a "No items found" message
  And I should see a suggestion to modify my search
```

**Pattern: Filter with multiple criteria**

**Template:**

```gherkin
Scenario: User applies multiple filters to [list]
  Given I am viewing [list of items]
  When I select [filter type]: "[filter value]"
  Then the list should show only items matching the filter
  And the filter count should display

  When I add a second filter [filter type]: "[filter value]"
  Then the list should show items matching both filters (AND logic)

  When I clear all filters
  Then all items should be displayed
```

---

### Single Item Selection

**Template:**

```gherkin
Scenario: User selects individual [items]
  Given I am viewing [list of items]
  And no items are currently selected
  And the [action button] is disabled

  When I click the checkbox next to "[Item 1]"
  Then the item should be marked as selected
  And the item row should have a selected state (highlighted)
  And the selection count should show "1 item selected"
  And the [action button] should become enabled

  When I click the checkbox next to "[Item 2]"
  Then both items should be selected
  And the selection count should show "2 items selected"

  When I deselect "[Item 1]"
  Then only "[Item 2]" should be selected
  And the [action button] should remain enabled
```

---

### Bulk Selection

**Template:**

```gherkin
Scenario: User selects all [items] using bulk control
  Given I am viewing [list of items]
  And I have [N] items available
  And no items are currently selected

  When I click the "Select All" checkbox in the header
  Then all [N] items should be selected
  And all item checkboxes should be checked
  And the selection count should show "[N] items selected"
  And the "Select All" checkbox should show a checked state

  When I click the "Select All" checkbox again
  Then all items should be deselected
  And the selection count should show "0 items selected"

  # Partial selection (indeterminate state)
  When I manually select [X] items
  Then the "Select All" checkbox should show an indeterminate state
  And the selection count should show "[X] items selected"
```

---

### Save/Submit

**Template:**

```gherkin
Scenario: User successfully saves [data/changes]
  Given I am [performing action that requires saving]
  And I have [made changes / entered valid data]
  And the [Save/Submit] button is enabled

  When I click the [Save/Submit] button
  Then a loading indicator should appear
  And the button should be disabled during save
  And a [POST/PUT] request should be sent to [API endpoint]

  When the save completes successfully
  Then a success message should display: "[Message]"
  And I should [transition to next view / see updated state]
  And my changes should be persisted

  # Verification
  When I refresh the page
  Then my saved changes should still be present
```

---

### Cancel/Exit

**Template:**

```gherkin
Scenario: User cancels [action] without saving changes
  Given I am [performing action]
  And I have [made unsaved changes]

  When I click the [Cancel/Close] button
  Then a confirmation dialog should appear
  And the dialog should ask "Discard changes?" or similar
  And the dialog should have "Yes, Discard" and "No, Keep Editing" buttons

  When I click "Yes, Discard"
  Then the [modal/view] should close
  And I should return to the previous screen
  And no changes should be saved

  # Verification
  When I re-open the [modal/view]
  Then my previous state (before changes) should be loaded
  And the unsaved changes should not be present
```

---

### Edit Existing Item

**Template:**

```gherkin
Scenario: User edits [item] from [list/view]
  Given I am viewing [list/details of items]
  And I see [item to edit]

  When I click the "Edit" button for "[Item Name]"
  Then an [edit modal/view] should open
  And I should see the current values pre-filled
  And I should be able to modify [specific fields]

  When I change [field] to "[new value]"
  And I click "Save"
  Then the changes should be persisted
  And the [list/view] should reflect the updated values
  And a success message should display
```

---

### Pagination/Scrolling

**Template:**

```gherkin
Scenario: User navigates through paginated [list]
  Given I am viewing [list of items]
  And I have [large number] items available
  Then I should see the first [page size] items initially
  And I should see pagination controls

  When I click "Next" or page 2
  Then the next [page size] items should load
  And the page indicator should show "Page 2 of [N]"
  And previously selected items should remain selected

  # Infinite scroll variant
  When I scroll to the bottom of the list
  Then the next batch of items should load automatically
  And I should see a loading indicator during fetch
  And scrolling should remain smooth
```

---

### Drag and Drop

**Template:**

```gherkin
Scenario: User reorders [items] via drag and drop
  Given I am viewing [list of reorderable items]
  And items are in order: [Item 1, Item 2, Item 3]

  When I drag "[Item 3]" above "[Item 1]"
  Then I should see a visual drop indicator
  And when I release, the order should update to: [Item 3, Item 1, Item 2]
  And the new order should be saved automatically

  # Accessibility alternative
  When I use keyboard navigation (Tab to item, Space to grab)
  And I press Arrow keys to move
  Then the item should move accordingly
  And I should hear screen reader feedback
```

---

## Error Handling Scenarios

### API Failure

**Template:**

```gherkin
Scenario: [Action] fails due to API error
  Given I am [performing action]
  And the backend API is experiencing issues

  When I [trigger API call]
  Then an error message should display
  And the message should say "[User-friendly error message]"
  And I should remain on the current screen
  And my input/selections should be preserved
  And I should see a "Retry" button

  When I click "Retry"
  Then the operation should be attempted again

  # Optional: Offer alternative
  And I should see a "Save Draft Locally" option
```

---

### Network Timeout

**Template:**

```gherkin
Scenario: [Action] times out during network request
  Given I am [performing action]
  And the network connection is slow

  When I [trigger action]
  Then a loading indicator should appear
  And the action button should be disabled during the request

  When the request takes longer than [timeout threshold] seconds
  Then a timeout error should display
  And I should see "The request is taking longer than expected"
  And I should have options to:
    | Option              | Action                          |
    | Keep Waiting        | Continue waiting for response   |
    | Cancel and Retry    | Abort and try again             |
    | Save Draft Locally  | Save to browser storage         |
```

---

### Validation Errors

**Template:**

```gherkin
Scenario: User submits form with validation errors
  Given I am filling out [form]

  When I leave [required field] empty
  And I click [Submit]
  Then the form should not submit
  And I should see an error message: "[Field] is required"
  And the invalid field should be highlighted
  And focus should move to the first invalid field

  When I fill in the [required field]
  And I click [Submit] again
  Then the error should clear
  And the form should submit successfully
```

---

### Server Errors (4xx, 5xx)

**Template:**

```gherkin
Scenario: [Action] encounters [4xx/5xx] server error
  Given I am [performing action]

  When the server returns a [400/401/403/404/500/503] error
  Then I should see an appropriate error message:
    | Status | Message                                      |
    | 400    | "Invalid request. Please check your input."  |
    | 401    | "Please log in to continue."                 |
    | 403    | "You don't have permission for this action." |
    | 404    | "The requested item was not found."          |
    | 500    | "Something went wrong. Please try again."    |
    | 503    | "Service temporarily unavailable."           |

  And I should see an option to contact support (for 5xx errors)
  And the error should be logged for debugging
```

---

## Edge Case Scenarios

### Empty State

**Template:**

```gherkin
Scenario: User views [feature] with no [items/data]
  Given I am a user with no [items] in my [collection]

  When I navigate to [feature]
  Then I should see an empty state message
  And the message should say "[Helpful empty state message]"
  And I should see a [call-to-action] button
  And functional elements like [search/filters] should be hidden or disabled

  When I click [call-to-action]
  Then I should be guided to [create/add items]
```

---

### Maximum Limits

**Template:**

```gherkin
Scenario: User reaches maximum limit for [items/selections]
  Given I have [max - 1] [items]
  And the maximum limit is [max] [items]

  When I try to add one more [item]
  Then the [item] should be added successfully
  And I should see a warning: "You've reached the maximum limit"

  When I try to add another [item]
  Then the action should be prevented
  And I should see an error: "Maximum limit of [max] [items] reached"
  And I should see guidance on how to proceed
  And the [add button] should be disabled
```

---

### All Items Already Selected/Completed

**Template:**

```gherkin
Scenario: User views [feature] with all [items] already [selected/completed]
  Given I have [N] [items] available
  And all [N] [items] are already [selected/completed]

  When I open [feature]
  Then all checkboxes should be pre-checked
  And the "Select All" checkbox should be checked
  And the count should show "[N] of [N] [items] [selected]"
  And I should see a message: "All [items] are already [selected]"
  And the [Continue/Submit] button should be enabled
```

---

### Duplicate Detection

**Template:**

```gherkin
Scenario: User attempts to create duplicate [item]
  Given I have an existing [item] with [unique identifier]: "[value]"

  When I try to create another [item] with the same [identifier]
  Then the system should detect the duplicate
  And I should see an error: "[Item] with this [identifier] already exists"
  And I should have options to:
    | Option                | Action                                |
    | Edit Existing         | Navigate to existing item             |
    | Use Different Value   | Change identifier and try again       |
    | View Duplicate        | See details of conflicting item       |
```

---

### Boundary Conditions

**Template:**

```gherkin
Scenario Outline: User enters boundary values for [field]
  Given I am entering data in [field]

  When I enter "<value>"
  Then the system should "<result>"
  And I should see "<feedback>"

  Examples:
    | value              | result        | feedback                        |
    | [minimum - 1]      | reject        | "Minimum value is [minimum]"    |
    | [minimum]          | accept        | ""                              |
    | [typical value]    | accept        | ""                              |
    | [maximum]          | accept        | ""                              |
    | [maximum + 1]      | reject        | "Maximum value is [maximum]"    |
    | empty string       | reject        | "This field is required"        |
    | special chars      | [accept/rej]  | [context-dependent]             |
```

---

## Accessibility Scenarios

### Keyboard Navigation

**Template:**

```gherkin
Scenario: User navigates [feature] with keyboard only
  Given I am using keyboard navigation only
  And I am viewing [feature]

  When I press Tab
  Then focus should move to [first interactive element]
  And the focus indicator should be clearly visible

  When I press Tab again
  Then focus should move to [next interactive element]

  When I press Shift+Tab
  Then focus should move back to [previous element]

  When I press Enter or Space on [actionable element]
  Then the action should trigger

  When I press Escape on [modal/dialog]
  Then the [modal/dialog] should close
  And focus should return to the trigger element

  # Arrow key navigation
  When I am in [list/menu]
  And I press Arrow Down
  Then focus should move to next item

  And I press Arrow Up
  Then focus should move to previous item
```

---

### Screen Reader Support

**Template:**

```gherkin
Scenario: Screen reader announces [feature] state correctly
  Given I am using a screen reader
  And I am navigating [feature]

  Then the [container] should have aria-label "[label]"
  And the [container] should have role="[role]"

  When I navigate to [interactive element]
  Then the screen reader should announce:
    """
    [Element label], [role], [state], [position if in list]
    """

  When I interact with [element]
  Then the screen reader should announce the result:
    """
    [Result description]
    """

  # Live regions
  When [dynamic content] changes
  Then the screen reader should announce:
    """
    [Change description]
    """
  And the announcement should be timely (immediate for assertive, polite otherwise)
```

---

### Focus Management

**Template:**

```gherkin
Scenario: Focus is managed correctly in [modal/dynamic content]
  Given I am on [page with triggering element]

  When I open [modal/dialog]
  Then focus should move to [first focusable element in modal]
  And focus should be trapped within the modal
  And I should not be able to Tab to elements outside the modal

  When I reach the last focusable element
  And I press Tab
  Then focus should wrap to the first focusable element

  When I close the modal
  Then focus should return to the trigger element
  And I should be able to continue keyboard navigation from there
```

---

## Responsive Design Scenarios

### Mobile View

**Template:**

```gherkin
Scenario: [Feature] displays correctly on mobile device
  Given I am using a mobile device with [width]px width
  And I am viewing [feature]

  Then the [feature] should be fully visible without horizontal scroll
  And the layout should adapt to mobile (single column, stacked elements)
  And images should be appropriately sized
  And text should be readable without zooming
  And tap targets should be at least 44x44 pixels

  # Mobile-specific interactions
  When I tap [element]
  Then I should see visual feedback (ripple effect)
  And the action should trigger

  When I use touch gestures (swipe, pinch)
  Then the appropriate actions should occur
```

---

### Tablet View

**Template:**

```gherkin
Scenario: [Feature] adapts to tablet viewport
  Given I am using a tablet device with [width]px width

  Then the layout should optimize for tablet (multi-column where appropriate)
  And navigation should be accessible
  And touch targets should be appropriately sized

  When I rotate the device
  Then the layout should adapt to the new orientation
  And content should remain accessible and readable
```

---

## Performance Scenarios

### Load Time

**Template:**

```gherkin
Scenario: [Feature] meets load time requirements
  Given I have [context: empty cache, typical data volume, etc.]

  When I navigate to [feature]
  Then the page should become interactive within [N] seconds

  # Web Vitals
  And First Contentful Paint (FCP) should be < [N] seconds
  And Largest Contentful Paint (LCP) should be < [N] seconds
  And Time to Interactive (TTI) should be < [N] seconds
  And Cumulative Layout Shift (CLS) should be < [threshold]
```

---

### Interaction Responsiveness

**Template:**

```gherkin
Scenario: [Feature] maintains responsive interactions under load
  Given I am using [feature] with [large dataset / high load]

  When I [perform interaction: search, filter, select]
  Then the UI should respond within [N] milliseconds
  And the interaction should feel smooth (60 fps)
  And there should be no perceptible lag

  When I perform rapid successive interactions
  Then each interaction should be processed
  And the UI should remain responsive
  And no interactions should be dropped
```

---

## Cross-Cutting Concern Scenarios

### Analytics Tracking

**Template:**

```gherkin
Scenario: User interactions are properly tracked
  Given analytics tracking is enabled
  And I am using [feature]

  When [event occurs: page view, click, completion]
  Then an analytics event should fire:
    | Event Name        | Properties                    |
    | [event_name]      | [property]: [value]           |
    |                   | [property]: [value]           |
    |                   | [property]: [value]           |

  And the event should be sent to [analytics service]
  And the event data should include:
    • User ID
    • Timestamp
    • Session ID
    • [Context-specific properties]
```

---

### State Persistence

**Template:**

```gherkin
Scenario: [State/selections] persist after browser refresh
  Given I am using [feature]
  And I have [made selections / entered data]
  But I have not saved/submitted yet

  When I refresh the browser
  Then [feature] should still be in the same state
  And my [selections/data] should still be present
  And I should see a notification: "Your draft has been restored"
  And I should have the option to "Clear Draft"

  # Expiration
  When [N] days pass
  And I return to the feature
  Then the draft should be expired and cleared
```

---

### Feature Flags

**Template:**

```gherkin
Scenario: Feature flag controls [feature] availability
  Given the feature flag "[flag_name]" is [enabled/disabled]

  When I navigate to [entry point]
  Then I should [see/not see] [feature]

  # Enabled behavior
  When the flag is enabled
  Then [new behavior] should occur

  # Disabled behavior
  When the flag is disabled
  Then [old behavior / default behavior] should occur

  # Graceful degradation
  And no errors should occur
  And the user experience should remain coherent
```

---

### Integration Points

**Template:**

```gherkin
Scenario Outline: User can access [feature] from multiple entry points
  Given I am on the <start_page>

  When I click <action>
  Then I should navigate to [feature]
  And I should see [expected initial state]
  And [relevant context] should be passed through

  Examples:
    | start_page        | action                    |
    | [Page 1]          | [Action 1]                |
    | [Page 2]          | [Action 2]                |
    | [Page 3]          | [Action 3]                |
    | [Email CTA]       | [Link click]              |
```

---

## Usage Guidelines

**When generating scenarios:**

1. **Choose appropriate templates** based on detected UI patterns
2. **Customize templates** with specific feature details
3. **Combine templates** when scenarios have multiple concerns
4. **Add Figma references** to link visuals to scenarios
5. **Use data tables** for parameterized examples
6. **Keep scenarios independent** - no shared state between scenarios
7. **Use business language** - avoid technical implementation details

**Coverage recommendations:**

- **Minimum:** 1-2 scenarios per dimension (8-16 total)
- **Standard:** 3-4 scenarios per dimension (24-32 total)
- **Comprehensive:** 4-5 scenarios per dimension (32-40 total)

**Prioritization:**

1. Happy paths (must have)
2. Critical user interactions (must have)
3. Error handling (must have)
4. Edge cases (should have)
5. Accessibility (should have)
6. Responsive design (should have)
7. Performance (nice to have)
8. Cross-cutting concerns (nice to have)
