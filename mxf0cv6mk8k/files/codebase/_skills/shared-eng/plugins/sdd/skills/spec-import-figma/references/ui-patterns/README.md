<!-- markdownlint-disable MD024 -->

# UI Patterns to Test Scenarios

Mapping of common UI patterns to test scenarios. Use this reference to identify patterns in Figma designs and generate appropriate test coverage.

---

## Table of Contents

1. [Modal/Dialog Patterns](#modaldialog-patterns)
2. [List/Table Patterns](#listtable-patterns)
3. [Form Patterns](#form-patterns)
4. [Navigation Patterns](#navigation-patterns)
5. [Search Patterns](#search-patterns)
6. [Selection Patterns](#selection-patterns)
7. [Notification Patterns](#notification-patterns)
8. [Loading State Patterns](#loading-state-patterns)

---

## Modal/Dialog Patterns

### Pattern Detection

**Figma Indicators:**

- Frame names containing: "modal", "dialog", "popup", "overlay"
- Overlay/backdrop layers
- Close button (X) in corner
- Action buttons at bottom

### Test Coverage Checklist

```gherkin
□ Modal opens correctly
  - What triggers the modal?
  - Does background dim/overlay appear?
  - Does modal appear centered/positioned correctly?
  - Is focus moved to modal?

□ Modal content displays
  - All content visible
  - Scrollable if content exceeds viewport
  - Images/icons load properly

□ Close mechanisms work
  - X button in corner
  - Cancel button
  - Escape key
  - Click on backdrop (if applicable)
  - Each should close modal and restore focus

□ Form submission (if applicable)
  - Validation works
  - Submit action completes
  - Success/error feedback shown
  - Modal closes on success

□ Unsaved changes warning
  - Warning appears if user tries to close with unsaved changes
  - User can choose to discard or continue editing

□ Accessibility
  - Focus trap within modal
  - Screen reader announces modal role and label
  - Keyboard navigation works
  - Focus returns to trigger on close

□ Responsive behavior
  - Full screen on mobile
  - Appropriate sizing on desktop
  - Content adapts to viewport
```

### Scenario Templates

**Basic Modal Flow:**

```gherkin
Scenario: User opens and closes [modal name]
  Given I am on [page]
  When I click [trigger element]
  Then the [modal name] should open
  And the background should be dimmed
  And focus should move to the modal

  When I click the X button
  Then the modal should close
  And focus should return to the trigger element
```

**Modal with Form Submission:**

```gherkin
Scenario: User submits [form] via modal
  Given the [modal name] is open
  When I fill in [required fields]
  And I click "Submit"
  Then the form should be submitted
  And I should see a success message
  And the modal should close
  And the underlying page should reflect the changes
```

---

## List/Table Patterns

### Pattern Detection

**Figma Indicators:**

- Frame names containing: "list", "table", "grid", "items"
- Repeating row/card components
- Column headers (for tables)
- Pagination controls
- Search box above list
- Filter controls

### Test Coverage Checklist

```gherkin
□ List displays correctly
  - Items render in correct order
  - All columns/fields visible
  - Images/icons load
  - Empty state shown when no items

□ Search functionality
  - Real-time filtering works
  - Search across relevant fields
  - Clear button resets search
  - "No results" message for no matches

□ Filtering
  - Single filter works
  - Multiple filters work (AND/OR logic)
  - Filter counts update
  - Clear filters button resets all

□ Sorting
  - Click column header to sort
  - Ascending/descending toggle
  - Sort indicator shows current state
  - Multiple column sorting (if applicable)

□ Pagination
  - Correct number of items per page
  - Next/Previous work
  - Page numbers work
  - Jump to specific page
  - "Showing X-Y of Z items" accurate

□ Selection
  - Single item selection
  - Multiple item selection (checkboxes)
  - Select all (current page / all pages)
  - Selection count updates
  - Selection persists across pages

□ Row actions
  - Inline actions (edit, delete, etc.)
  - Bulk actions on selected items
  - Action confirmation dialogs

□ Performance
  - Loads quickly with large datasets
  - Smooth scrolling
  - Virtual scrolling for very large lists
  - Lazy loading of images
```

### Scenario Templates

**List with Search:**

```gherkin
Scenario: User searches [list] by [criteria]
  Given I am viewing a list of [N] [items]
  When I type "[search term]" in the search box
  Then the list should filter to show only matching items
  And the item count should update
  When I clear the search
  Then all items should be displayed
```

**List with Pagination:**

```gherkin
Scenario: User navigates through paginated [list]
  Given I have [large number] [items]
  And the list shows [page size] items per page
  Then I should see page 1 with items 1-[page size]
  When I click "Next"
  Then I should see page 2 with items [page size + 1]-[page size * 2]
  And the page indicator should show "Page 2 of [total pages]"
```

---

## Form Patterns

### Pattern Detection

**Figma Indicators:**

- Frame names containing: "form", "input", "field", "submit"
- Input fields (text, dropdown, checkbox, radio)
- Labels above/beside fields
- Submit/Cancel buttons
- Error state variants

### Test Coverage Checklist

```gherkin
□ Form displays correctly
  - All fields visible
  - Labels associated with inputs
  - Placeholders helpful
  - Default values populated if applicable

□ Input validation
  - Required fields validated
  - Format validation (email, phone, etc.)
  - Length validation (min/max)
  - Custom validation rules
  - Real-time vs. on-submit validation

□ Error display
  - Error messages appear near fields
  - Clear, actionable error text
  - Multiple errors shown simultaneously
  - Error styles (red border, icon, etc.)

□ Field interactions
  - Text inputs accept typing
  - Dropdowns show all options
  - Checkboxes toggle
  - Radio buttons select one
  - Date pickers work
  - File uploads work

□ Conditional fields
  - Fields show/hide based on other selections
  - Validation adjusts for conditional fields

□ Form submission
  - Disabled until valid (or shows errors on attempt)
  - Loading state during submission
  - Success message/redirect on completion
  - Errors shown for server-side failures

□ Form reset/cancel
  - Cancel button returns without saving
  - Reset button clears all fields
  - Unsaved changes warning if applicable

□ Accessibility
  - Labels have for/id associations
  - Error messages announced to screen readers
  - Keyboard navigation through fields
  - Focus on first error field when validation fails
```

### Scenario Templates

**Form with Validation:**

```gherkin
Scenario: User submits form with validation errors
  Given I am filling out [form name]
  When I leave [required field] empty
  And I click "Submit"
  Then the form should not submit
  And I should see an error: "[Field] is required"
  And the field should be highlighted
  And focus should move to the invalid field

  When I fill in the required field
  And click "Submit" again
  Then the error should clear
  And the form should submit successfully
```

**Form with Conditional Fields:**

```gherkin
Scenario: Form shows conditional fields based on selection
  Given I am filling out [form name]
  And [conditional field B] is hidden
  When I select "[option]" for [field A]
  Then [field B] should become visible
  And [field B] should be required
  When I change [field A] to a different option
  Then [field B] should be hidden
  And its value should be cleared
```

---

## Navigation Patterns

### Pattern Detection

**Figma Indicators:**

- Tab components
- Breadcrumb trails
- Step indicators (1, 2, 3 or progress bar)
- Side navigation menus
- Top navigation bars

### Test Coverage Checklist

```gherkin
□ Tab navigation
  - Click tab to switch content
  - Active tab highlighted
  - Content area updates
  - URL updates (if applicable)
  - Deep linking works

□ Breadcrumbs
  - Show current location
  - Clickable to navigate back
  - Update as user navigates

□ Multi-step wizards
  - Step indicator shows progress
  - Next/Previous buttons work
  - Can navigate back to previous steps
  - Progress saved between steps
  - Can't skip required steps
  - Complete/Submit on final step

□ Side navigation
  - Expands/collapses sections
  - Highlights active item
  - Deep linking works
  - Mobile: hamburger menu

□ Keyboard navigation
  - Tab through nav items
  - Arrow keys in menus
  - Enter to select
```

### Scenario Templates

**Tab Navigation:**

```gherkin
Scenario: User switches between tabs
  Given I am viewing [page with tabs]
  And "[Tab 1]" is active
  When I click "[Tab 2]"
  Then [Tab 2] content should display
  And [Tab 2] should be highlighted as active
  And [Tab 1] content should be hidden
```

**Multi-Step Wizard:**

```gherkin
Scenario: User completes multi-step [wizard]
  Given I am on step 1 of [N] steps
  When I fill in required information
  And click "Next"
  Then I should advance to step 2
  And the progress indicator should show "Step 2 of [N]"
  And my step 1 data should be saved

  When I click "Back"
  Then I should return to step 1
  And my previous input should still be present
```

---

## Search Patterns

### Pattern Detection

**Figma Indicators:**

- Search icon (magnifying glass)
- Search input field
- "Search" placeholder text
- Search suggestions dropdown
- Recent searches
- Search filters

### Test Coverage Checklist

```gherkin
□ Search input
  - Accepts text input
  - Shows search icon
  - Clear button appears when text entered
  - Placeholder text helpful

□ Search execution
  - Real-time search (as you type)
  - Search on Enter key
  - Search on button click
  - Debounced to avoid excessive requests

□ Search suggestions
  - Suggestions appear while typing
  - Can navigate with arrow keys
  - Can select with click or Enter
  - Suggestions relevant to query

□ Search results
  - Relevant results displayed
  - Highlighting of search terms
  - Result count shown
  - "No results" message when appropriate
  - Filters persist with search

□ Search history
  - Recent searches saved
  - Can select from recent searches
  - Can clear search history

□ Advanced search
  - Multiple criteria
  - Boolean operators
  - Field-specific search
  - Date range filtering
```

### Scenario Templates

**Real-Time Search:**

```gherkin
Scenario: User searches with real-time filtering
  Given I am on [page with search]
  When I type "abc" in the search box
  Then results should filter in real-time
  And I should see only items matching "abc"
  When I type more characters
  Then results should continue filtering
  When I clear the search box
  Then all items should be displayed
```

**Search with Suggestions:**

```gherkin
Scenario: User selects from search suggestions
  Given I am typing in the search box
  When I type "pro"
  Then I should see search suggestions:
    | Suggestion        |
    | Products          |
    | Profile Settings  |
    | Projects          |
  When I click "Products"
  Then the search should execute for "Products"
  And I should see product results
```

---

## Selection Patterns

### Pattern Detection

**Figma Indicators:**

- Checkboxes
- Radio buttons
- "Select All" checkbox in header
- Selection count ("3 selected")
- Bulk action buttons

### Test Coverage Checklist

```gherkin
□ Single selection
  - Click item to select
  - Visual feedback (highlight, checkmark)
  - Selection count updates
  - Actions enabled based on selection

□ Multiple selection
  - Click multiple items
  - Each shows selected state
  - Selection count accurate
  - Can deselect individual items

□ Select all
  - Selects all visible items
  - Or all items across pagination
  - Updates to indeterminate when partial
  - Click again to deselect all

□ Selection persistence
  - Selections persist across pagination
  - Selections preserved on filter/search
  - Clear all button resets selections

□ Bulk actions
  - Actions only enabled when items selected
  - Action applies to all selected items
  - Confirmation dialog for destructive actions
  - Success/error feedback

□ Keyboard selection
  - Space to select/deselect
  - Shift+Arrow for range selection
  - Ctrl/Cmd+A for select all
```

### Scenario Templates

See "Bulk Selection" template in scenario-types/README.md

---

## Notification Patterns

### Pattern Detection

**Figma Indicators:**

- Toast/snackbar frames
- Alert banners
- Notification icons (bell with badge)
- Success/error/warning/info variants

### Test Coverage Checklist

```gherkin
□ Toast notifications
  - Appears in correct position
  - Shows appropriate icon/color
  - Message text clear
  - Action button (if applicable)
  - Auto-dismisses after timeout
  - Can manually dismiss
  - Multiple toasts stack correctly

□ Alert banners
  - Appears at top/bottom of page
  - Appropriate severity color
  - Message clear and actionable
  - Close button works
  - Persists until dismissed (or auto-expire)

□ Notification badge
  - Shows unread count
  - Updates in real-time
  - Clicking opens notifications
  - Marking as read updates count

□ Accessibility
  - Announced to screen readers
  - Appropriate ARIA role (alert, status)
  - Focus management (if interactive)
```

### Scenario Templates

**Toast Notification:**

```gherkin
Scenario: User sees success toast after [action]
  Given I am on [page]
  When I successfully complete [action]
  Then a success toast should appear
  And the toast should display "[Success message]"
  And the toast should have a green checkmark icon
  And the toast should auto-dismiss after 5 seconds

  # Manual dismiss
  When I click the X button on the toast
  Then the toast should disappear immediately
```

---

## Loading State Patterns

### Pattern Detection

**Figma Indicators:**

- Skeleton screens
- Spinner/loading indicators
- Progress bars
- "Loading..." text
- Disabled state while loading

### Test Coverage Checklist

```gherkin
□ Initial page load
  - Loading indicator shows immediately
  - Content replaced when data loads
  - No flash of empty state

□ Skeleton screens
  - Matches layout of actual content
  - Smooth transition to real content
  - Number of skeletons matches expected items

□ Inline loading
  - Spinner shows during async action
  - Button disabled during submission
  - Other interactions prevented
  - Loading state replaces content

□ Progress indicators
  - Shows progress percentage if applicable
  - Updates as operation progresses
  - Completion triggers next state

□ Error states
  - Loading fails gracefully
  - Error message shown
  - Retry option available
  - Doesn't leave page in broken state

□ Performance
  - Loading indicator shows within 100-200ms
  - Doesn't show for very fast operations
  - Throttled to avoid flicker
```

### Scenario Templates

**Loading with Skeleton:**

```gherkin
Scenario: User sees skeleton screen while [content] loads
  Given I navigate to [page]
  Then I should immediately see skeleton screens
  And the skeleton layout should match the expected content
  When the data finishes loading
  Then the skeletons should be replaced with actual content
  And the transition should be smooth
```

**Button Loading State:**

```gherkin
Scenario: Button shows loading state during [action]
  Given I am on [page]
  When I click [action button]
  Then the button should show a loading spinner
  And the button should be disabled
  And I should not be able to click it again
  When the action completes
  Then the loading spinner should disappear
  And the button should return to normal state
```

---

## Pattern Combination Examples

### Modal + Form + Validation

```gherkin
Scenario: User submits form in modal with validation
  # Combines: Modal, Form, Validation, Error Handling
  When I click "Add Item"
  Then the "Add Item" modal should open
  When I leave required fields empty
  And I click "Submit"
  Then validation errors should appear
  And the form should not submit
  When I fill in all required fields correctly
  And click "Submit"
  Then the form should submit
  And I should see a success toast
  And the modal should close
  And the new item should appear in the list
```

### List + Search + Filter + Pagination + Selection

```gherkin
Scenario: User searches, filters, and selects items from paginated list
  # Combines: List, Search, Filter, Pagination, Selection
  Given I have 500 items
  When I search for "widget"
  And I filter by category "Electronics"
  Then I should see filtered results
  When I select 5 items on page 1
  And I navigate to page 2
  Then my selections should be preserved
  And I should see page 2 results
  When I click "Select All"
  Then all items matching my search and filter should be selected
  And the count should show "50 items selected" (across all pages)
```

---

## Usage Guide

### Step 1: Identify Patterns in Figma

Look for these indicators:

- Frame names (modal, list, form, etc.)
- Component types (buttons, inputs, checkboxes)
- Layout structure (rows, columns, grids)
- State variants (default, hover, error, loading)

### Step 2: Map to Coverage Checklist

For each identified pattern:

1. Review the coverage checklist
2. Check which items apply to your design
3. Note any custom variations

### Step 3: Generate Scenarios

1. Start with provided templates
2. Customize with your specific details
3. Combine templates for complex patterns
4. Add Figma references to scenarios

### Step 4: Validate Coverage

Ensure you have scenarios for:

- ✅ Happy path (pattern works as intended)
- ✅ User interactions (all clickable/interactive elements)
- ✅ Error states (what goes wrong)
- ✅ Edge cases (empty, full, boundaries)
- ✅ Accessibility (keyboard, screen reader)
- ✅ Responsive (mobile, tablet, desktop)

---

## Pattern Priority

**High Priority (must test):**

1. Modal/Dialog
2. Form
3. List/Table
4. Navigation
5. Search

**Medium Priority (should test):** 6. Selection 7. Notification 8. Loading States

**Pattern Complexity:**

**Simple:** Single pattern (e.g., just a modal)

- Generate 3-5 scenarios

**Medium:** 2-3 combined patterns (e.g., modal + form)

- Generate 8-12 scenarios

**Complex:** 4+ combined patterns (e.g., list + search + filter + selection + pagination)

- Generate 15-20 scenarios
