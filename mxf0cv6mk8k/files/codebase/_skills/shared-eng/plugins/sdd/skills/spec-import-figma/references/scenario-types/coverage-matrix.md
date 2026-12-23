# Scenario Coverage Matrix

Generate comprehensive acceptance criteria across **8 dimensions** to ensure thorough coverage.

## Target Coverage

Aim for **30+ acceptance criteria** total with representation across all 8 dimensions.

---

## 1. Happy Paths (3-5 acceptance criteria)

**Purpose:** Validate core user journeys work as expected

**Examples:**

- First-time user journey (brand new to the feature)
- Returning user with existing data (familiar workflow)
- Power user shortcuts (advanced usage patterns)

**When to include:**

- Always include at least one happy path
- Cover different user personas if applicable
- Show progression from simple to advanced usage

---

## 2. User Interactions (8-12 acceptance criteria)

**Purpose:** Test all interactive elements and workflows

**Common interactions to test:**

- Search and filtering
- Single item selection
- Bulk selection (select all, partial selection)
- Saving/submitting data
- Canceling/exiting workflows
- Editing existing items
- Navigation between views
- Drag and drop (if applicable)
- Sorting and reordering
- Toggle states (expand/collapse, show/hide)

**Pattern-specific interactions:**

**For Modals:**

- Opening modal (various triggers)
- Closing modal (X button, Cancel, Escape, backdrop)
- Modal with unsaved changes
- Nested modals

**For Lists/Tables:**

- Pagination (page numbers, infinite scroll, load more)
- Filtering (single filter, multiple filters, clear filters)
- Sorting (column sort, multi-column sort)
- Row selection (single, multiple, all)
- Empty state handling

**For Forms:**

- Field validation (on blur, on submit)
- Conditional fields (show/hide based on values)
- Multi-step forms (next, back, skip)
- Draft saving
- Form reset

---

## 3. Error Handling (3-5 acceptance criteria)

**Purpose:** Ensure graceful degradation and clear error messaging

**Error types to cover:**

- **API failures:** 4xx, 5xx responses from backend
- **Network timeouts:** Slow or interrupted connections
- **Validation errors:** Client-side and server-side validation failures
- **Permission errors:** Unauthorized or forbidden access
- **Retry mechanisms:** Automatic retry vs. user-initiated retry

**Error acceptance criterion template:**

```gherkin
Scenario: API returns 500 error
  Given I am on [page/modal]
  When I [action that triggers API call]
  And the API returns a 500 error
  Then I should see an error message "[specific message]"
  And I should see a "Retry" button
  And the [UI state] should remain unchanged
```

---

## 4. Edge Cases (3-5 acceptance criteria)

**Purpose:** Test boundary conditions and unusual states

**Common edge cases:**

- **Empty state:** No data available or loaded yet
- **Maximum limits:** Character limits, item count limits, file size limits
- **Minimum requirements:** Too few items, insufficient data
- **All selected:** User selects all available items
- **Duplicate detection:** Handling duplicate entries
- **Boundary values:** Min/max numbers, date ranges, string lengths
- **Already exists:** User tries to create something that already exists

**Edge case template:**

```gherkin
Scenario: User has no items available
  Given I have zero items in my inventory
  When I navigate to [page]
  Then I should see an empty state message
  And I should see a call-to-action to "Add items"
  And the [main UI] should not be visible
```

---

## 5. Accessibility (2-3 acceptance criteria)

**Purpose:** Ensure feature is usable by everyone

**Areas to cover:**

**Keyboard Navigation:**

- Tab order is logical
- Enter/Space activate controls
- Escape closes modals/dropdowns
- Arrow keys navigate lists/menus
- Focus trap in modals

**Screen Reader Support:**

- ARIA labels on interactive elements
- ARIA roles for custom components
- Live regions announce dynamic changes
- Form error announcements
- Status messages

**Focus Management:**

- Visible focus indicators
- Focus restored after modal closes
- Skip links for long content
- No keyboard traps

**Accessibility template:**

```gherkin
Scenario: Keyboard-only navigation through modal
  Given I am on [page]
  When I press Tab
  Then focus should move to [first interactive element]
  When I press Enter
  Then [modal] should open
  And focus should move to [modal's first element]
  When I press Escape
  Then [modal] should close
  And focus should return to the trigger element
```

---

## 6. Responsive Design (1-2 acceptance criteria)

**Purpose:** Validate feature works across devices

**Viewports to test:**

- **Mobile:** 375px (iPhone SE)
- **Tablet:** 768px (iPad)
- **Desktop:** 1440px+ (standard laptop/desktop)

**Interaction differences:**

- Touch vs. mouse interactions
- Hover states (not available on touch)
- Swipe gestures
- Mobile-specific UI patterns (hamburger menus, bottom sheets)

**Responsive template:**

```gherkin
Scenario: Mobile viewport displays compact layout
  Given I am viewing the page on a mobile device (375px)
  When the page loads
  Then the navigation should be collapsed to a hamburger menu
  And the [table/list] should be stacked vertically
  And touch targets should be at least 44x44 pixels
```

---

## 7. Performance (1-2 acceptance criteria)

**Purpose:** Ensure feature meets performance standards

**Metrics to test:**

**Load Time:**

- **FCP (First Contentful Paint):** < 1.8s
- **LCP (Largest Contentful Paint):** < 2.5s
- **TTI (Time to Interactive):** < 3.8s

**Interaction Responsiveness:**

- Button clicks respond within 100ms
- Input fields show typed characters immediately
- Animations run at 60fps

**Large Dataset Handling:**

- Virtualization for long lists (1000+ items)
- Lazy loading for images/components
- Debounced search (300ms delay)
- Progressive loading indicators

**Performance template:**

```gherkin
Scenario: Page loads efficiently with large dataset
  Given I have 1000 items in my list
  When I navigate to the page
  Then the page should be interactive within 3 seconds
  And I should see the first 50 items (virtualized)
  And scrolling should be smooth at 60fps
  And the total page weight should be under 1MB
```

---

## 8. Cross-Cutting Concerns (2-4 acceptance criteria)

**Purpose:** Test non-functional requirements and integrations

**Areas to cover:**

**Analytics Tracking:**

- Page views tracked
- User interactions tracked
- Error events tracked
- Conversion funnels tracked

**State Persistence:**

- Browser refresh preserves state
- Tab close/reopen restores progress
- LocalStorage/SessionStorage usage
- Cache invalidation

**Feature Flags:**

- Feature enabled/disabled toggles
- A/B test variants
- Gradual rollout states

**Integration Points:**

- Deep linking to specific states
- URL parameter handling
- Third-party service integration
- API versioning

**Cross-cutting template:**

```gherkin
Scenario: State persists across browser refresh
  Given I am on [page]
  And I have [performed some actions]
  When I refresh the browser
  Then my [state] should be preserved
  And I should remain on the same [page/step]
  And my [selections/inputs] should still be present
```

---

## Scenario Template Reference

Use this structure for all acceptance criteria:

```gherkin
Scenario: [User-focused description in present tense]
  # 📐 Figma: [Frame Name](https://www.figma.com/design/{fileKey}?node-id={nodeId}&m=dev)
  Given [context and preconditions]
  And [additional context if needed]
  When [single user action]
  Then [expected outcome]
  And [additional expectations]
  And [visual assertions if applicable]
```

**Best Practices:**

- Use business language, not technical jargon
- Focus on user behavior, not implementation
- One action per "When" step
- Multiple assertions in "Then/And" steps are acceptable
- Use data tables for repetitive assertions
- Add Figma links as comments for visual reference

---

## Coverage Checklist

Before finalizing acceptance criteria, ensure:

- ✅ At least 3 happy path acceptance criteria
- ✅ At least 8 user interaction acceptance criteria
- ✅ At least 3 error handling acceptance criteria
- ✅ At least 3 edge case acceptance criteria
- ✅ At least 2 accessibility acceptance criteria
- ✅ At least 1 responsive design acceptance criterion
- ✅ At least 1 performance acceptance criterion
- ✅ At least 2 cross-cutting concern acceptance criteria

**Total minimum:** 25 acceptance criteria
**Target:** 30-35 acceptance criteria for comprehensive coverage
