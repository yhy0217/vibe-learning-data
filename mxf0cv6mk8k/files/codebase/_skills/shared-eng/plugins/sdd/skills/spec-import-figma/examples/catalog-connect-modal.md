<!-- markdownlint-disable MD036 MD040 -->

# Example: Catalog Connect - Bypass Landing Modal

This example demonstrates the full flow of using the skill to generate test scenarios from a Figma design.

## Input

**Figma URL:**

```
https://www.figma.com/design/abc123/?node-id=2002-6
```

**Feature:** Catalog Connect fast-follows - Bypassing landing modal for direct product selection

---

## Execution Flow

### Step 1: Skill Invocation

```
User: /import-functional-requirements-from-figma https://www.figma.com/design/abc123/?node-id=2002-6
```

### Step 2: Figma Analysis

AI fetches the Figma file and presents analysis:

```
📊 Figma Design Analysis

File: Catalog Connect fast-follows
Section: Bypassing landing modal; straight to product selection

🎨 Design Structure:
  ├─ Frame: Products / Review products (FRAME)
  ├─ Frame: Bypass initial landing modal (FRAME)
  └─ Frame: Product selection modal (FRAME)

📦 Design System: 76 component sets, 116 components

🎯 Detected Patterns:
  • Modal workflow
  • Product list with selection
  • Multi-step flow (bypass → select → review)

🔄 Inferred User Flow:
User bypasses landing modal → selects products from list → reviews selection
```

**Validation:**

```
Does this analysis match your understanding? [Yes]
```

### Step 3: Clarifying Questions

AI asks targeted questions based on detected patterns:

**Question 1: Feature Goal**

```
Q: What is the main goal of this feature from the user's perspective?
A: "Allow brands to quickly connect catalog products"
```

**Question 2: Trigger**

```
Q: What triggers the product selection modal?
A: "Direct navigation when feature flag enabled"
```

**Question 3: Modal Behavior**

```
Q: How can users close the product selection modal?
A: "X button, Cancel button, Escape key"
```

**Question 4: Product Selection**

```
Q: What list features are available for product selection?
A: "Search, filters, bulk selection"
```

**Question 5: Edge Cases**

```
Q: What edge cases should we test?
A: "Empty product list, maximum selection limits, already-connected products"
```

**Question 6: Error Scenarios**

```
Q: What error scenarios should we test?
A: "API failures, network timeouts, permission errors"
```

### Step 4: File Location

```
Q: Where would you like to save the test scenarios?

Options:
  • Current directory: ./
  • Custom path

User selects: Current directory
```

### Step 5: Generation Complete

```
✅ Generated comprehensive test scenarios

📄 File: ./catalog-connect-bypass-modal.feature
📊 Statistics:
  • 32 total scenarios
  • ~7 hours estimated testing time

🎯 Coverage:
  ✅ Happy paths (4 scenarios)
  ✅ User interactions (10 scenarios)
  ✅ Error handling (5 scenarios)
  ✅ Edge cases (4 scenarios)
  ✅ Accessibility (3 scenarios)
  ✅ Responsive design (2 scenarios)
  ✅ Performance (2 scenarios)
  ✅ Cross-cutting concerns (2 scenarios)

📐 Figma references embedded throughout scenarios
```

---

## Output Sample

The generated `.feature` file includes scenarios like:

```gherkin
Feature: Bypass Landing Modal for Product Selection
  As a brand user
  I want to skip the landing modal and go directly to product selection
  So that I can complete catalog connection faster

  Background:
    Given I am a logged-in brand user
    And I have the "bypass_modal" feature flag enabled
    And I have products in my catalog

  # Happy Path Scenarios

  Scenario: First-time user bypasses landing modal
    # 📐 Figma: Bypass initial landing modal (https://figma.com/design/abc123/?node-id=2002-6)
    Given I navigate to the catalog connect page
    When the page loads
    Then I should see the product selection modal directly
    And the landing modal should not appear
    And I should see a list of my catalog products

  Scenario: User selects products from bypass modal
    # 📐 Figma: Product selection modal (https://figma.com/design/abc123/?node-id=2002-7)
    Given I am on the product selection modal
    When I select 3 products from the list
    And I click "Continue"
    Then I should proceed to the review step
    And the 3 selected products should be displayed

  # User Interaction Scenarios

  Scenario: User searches for products in selection modal
    Given I am on the product selection modal
    And I have 50 products in my catalog
    When I type "widget" in the search field
    Then I should see only products matching "widget"
    And the product count should update to show filtered results

  # Error Handling Scenarios

  Scenario: API fails to load products
    Given I am on the product selection modal
    When the products API returns a 500 error
    Then I should see an error message "Unable to load products"
    And I should see a "Retry" button
    And the modal should remain open

  # Edge Case Scenarios

  Scenario: User has no products to connect
    # 📐 Figma: Empty state (https://figma.com/design/abc123/?node-id=2002-8)
    Given I am a logged-in brand user
    And I have zero products in my catalog
    When I navigate to the catalog connect page
    Then I should see an empty state message
    And I should see a link to "Add products"

  # Accessibility Scenarios

  Scenario: Keyboard navigation through product selection modal
    Given I am on the product selection modal
    When I press Tab
    Then focus should move to the first product checkbox
    When I press Space
    Then the product should be selected
    When I press Escape
    Then the modal should close

  # Performance Scenarios

  Scenario: Large product list loads efficiently
    Given I have 1000 products in my catalog
    When I navigate to the product selection modal
    Then the modal should open within 2 seconds
    And I should see the first 50 products (virtual scrolling)
    And scrolling should be smooth (60fps)
```

---

## Key Takeaways

**What worked well:**

- Pattern detection correctly identified modal workflow
- Questions were targeted and relevant
- Generated scenarios covered all 8 dimensions
- Figma references provided visual context

**Coverage achieved:**

- ✅ 32 comprehensive scenarios
- ✅ All interaction patterns covered
- ✅ Error and edge cases well-represented
- ✅ Accessibility and performance included

**Next steps after generation:**

- Share with QA team for review
- Use scenarios to inform EDD (Engineering Design Doc)
- Generate Playwright test stubs from scenarios
- Create test data fixtures
