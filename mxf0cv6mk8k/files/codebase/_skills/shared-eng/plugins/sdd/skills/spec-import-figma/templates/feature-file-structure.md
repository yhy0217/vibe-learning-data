# Feature File Structure Template

This template shows the complete structure for generated `.feature` files.

---

## Complete Structure

````markdown
# Feature: [Feature Name from Figma]

**Figma Design Reference:**

- File: [File Name]
- Link: [Figma URL]
- Node: [Node ID if specified]
- Last Modified: [Date]

**Feature Overview:**
[Brief description based on user responses - 2-3 sentences explaining the feature's purpose and primary user goals]

**Test Coverage:**
This test specification covers:

- ✅ Happy paths ([X] scenarios)
- ✅ User interactions ([X] scenarios)
- ✅ Error handling ([X] scenarios)
- ✅ Edge cases ([X] scenarios)
- ✅ Accessibility ([X] scenarios)
- ✅ Responsive design ([X] scenarios)
- ✅ Performance ([X] scenarios)
- ✅ Cross-cutting concerns ([X] scenarios)

---

## Background Context

```gherkin
Feature: [Feature Name]
  As a [user type from clarifying questions]
  I want to [capability from user responses]
  So that [benefit from user responses]

  Background:
    Given [common preconditions that apply to all scenarios]
    And [additional setup if needed]
```

---

## Section 1: Happy Path Scenarios

[3-5 scenarios demonstrating successful user journeys]

```gherkin
Scenario: [First-time user journey]
  # 📐 Figma: [Frame Name](https://www.figma.com/design/{fileKey}?node-id={nodeId}&m=dev)
  Given [preconditions]
  When [user action]
  Then [expected outcome]

Scenario: [Returning user journey]
  # 📐 Figma: [Frame Name](https://www.figma.com/design/{fileKey}?node-id={nodeId}&m=dev)
  Given [preconditions]
  When [user action]
  Then [expected outcome]
```

---

## Section 2: User Interaction Scenarios

[8-12 scenarios covering all interactive elements and workflows]

```gherkin
Scenario: [Interaction 1 - e.g., Search functionality]
  Given [context]
  When [user interacts]
  Then [result]

Scenario: [Interaction 2 - e.g., Filtering]
  Given [context]
  When [user interacts]
  Then [result]

Scenario: [Interaction 3 - e.g., Bulk selection]
  Given [context]
  When [user interacts]
  Then [result]
```

---

## Section 3: Error Handling Scenarios

[3-5 scenarios for error states and recovery]

```gherkin
Scenario: [Error 1 - e.g., API failure]
  Given [context]
  When [action triggers error]
  And [error condition]
  Then [error message displayed]
  And [recovery option available]

Scenario: [Error 2 - e.g., Network timeout]
  Given [context]
  When [action triggers timeout]
  Then [timeout handling behavior]
```

---

## Section 4: Edge Case Scenarios

[3-5 scenarios for boundary conditions]

```gherkin
Scenario: [Edge case 1 - e.g., Empty state]
  Given [unusual condition]
  When [user action]
  Then [graceful handling]

Scenario: [Edge case 2 - e.g., Maximum limit]
  Given [boundary condition]
  When [user action]
  Then [expected behavior]
```

---

## Section 5: Accessibility Scenarios

[2-3 scenarios for accessibility compliance]

```gherkin
Scenario: [A11y 1 - e.g., Keyboard navigation]
  Given [starting point]
  When [keyboard interaction]
  Then [accessible behavior]
  And [focus management correct]

Scenario: [A11y 2 - e.g., Screen reader support]
  Given [context]
  When [user with screen reader]
  Then [appropriate announcements]
  And [semantic HTML used]
```

---

## Section 6: Responsive Design Scenarios

[1-2 scenarios for different viewports]

```gherkin
Scenario: [Responsive 1 - e.g., Mobile viewport]
  Given [viewport size]
  When [page loads]
  Then [mobile-optimized layout]
  And [touch-friendly interactions]
```

---

## Section 7: Performance Scenarios

[1-2 scenarios for performance requirements]

```gherkin
Scenario: [Performance 1 - e.g., Load time]
  Given [context with data]
  When [page loads]
  Then [meets FCP/LCP targets]
  And [interactive quickly]

Scenario: [Performance 2 - e.g., Large dataset handling]
  Given [large amount of data]
  When [user interacts]
  Then [smooth performance]
  And [virtualization/lazy loading used]
```

---

## Section 8: Cross-Cutting Concern Scenarios

[2-4 scenarios for integrations and non-functional requirements]

```gherkin
Scenario: [Cross-cutting 1 - e.g., Analytics tracking]
  Given [context]
  When [user action]
  Then [analytics event fired]
  And [correct event properties]

Scenario: [Cross-cutting 2 - e.g., State persistence]
  Given [user has state]
  When [browser refresh]
  Then [state preserved]
```

---

## Non-Functional Requirements

```gherkin
Feature: Non-Functional Requirements for [Feature Name]

Scenario: Performance Requirements
  * First Contentful Paint (FCP) achieves < 1.8s
  * Largest Contentful Paint (LCP) achieves < 2.5s
  * Time to Interactive (TTI) achieves < 3.8s
  * Interaction responsiveness < 100ms

Scenario: Accessibility Requirements
  * WCAG 2.1 Level AA compliance
  * Keyboard navigation support for all interactive elements
  * Screen reader compatibility (NVDA, JAWS, VoiceOver)
  * Color contrast ratios meet 4.5:1 minimum

Scenario: Security Requirements
  * [Security requirement 1 - e.g., Input sanitization]
  * [Security requirement 2 - e.g., CSRF protection]
  * [Security requirement 3 - e.g., Authentication required]

Scenario: Browser Compatibility
  * Chrome (latest 2 versions)
  * Firefox (latest 2 versions)
  * Safari (latest 2 versions)
  * Edge (latest 2 versions)
```

---

## Test Data Requirements

```yaml
# Test Accounts
test_users:
  - id: "user_001"
    type: "first_time"
    role: "[role]"
    permissions: ["[permission1]", "[permission2]"]
    state: "no_prior_data"

  - id: "user_002"
    type: "returning"
    role: "[role]"
    permissions: ["[permission1]", "[permission2]"]
    state: "has_existing_data"

  - id: "user_003"
    type: "power_user"
    role: "[admin/advanced]"
    permissions: ["[all_permissions]"]
    state: "extensive_data"

# Test Data Sets
test_data:
  minimal_dataset:
    - id: "data_001"
      type: "[type]"
      attributes: "[minimal_attrs]"

  standard_dataset:
    - id: "data_002"
      type: "[type]"
      attributes: "[standard_attrs]"
    - id: "data_003"
      type: "[type]"
      attributes: "[standard_attrs]"

  large_dataset:
    # 1000+ items for performance testing
    count: 1000
    type: "[type]"
    generated: true

# Edge Case Data
edge_cases:
  empty: []
  max_limit: # [Maximum allowed items]
  boundary_values:
    min: "[minimum_value]"
    max: "[maximum_value]"
```

---

## Summary Statistics

**Total Scenarios:** [X]

**Coverage Areas:**

- ✅ Happy paths ([X] scenarios)
- ✅ User interactions ([X] scenarios)
- ✅ Error handling ([X] scenarios)
- ✅ Edge cases ([X] scenarios)
- ✅ Accessibility ([X] scenarios)
- ✅ Responsive design ([X] scenarios)
- ✅ Performance ([X] scenarios)
- ✅ Cross-cutting concerns ([X] scenarios)

**Estimated Test Execution Time:** ~[X]-[Y] hours for full manual regression

**Automation Priority:** [High/Medium/Low]

- High: Critical user flows, regressions, happy paths
- Medium: Error handling, edge cases
- Low: Visual validation, exploratory testing

**Figma References:** [X] frames referenced throughout scenarios

**Test Data Fixtures:** [Y] data sets defined

---

## Maintenance Notes

**Last Generated:** [Date]
**Generated By:** import-functional-requirements-from-figma skill
**Figma File Version:** [Last modified date from Figma]

**Update Triggers:**

- Figma designs change significantly
- New user flows added
- Edge cases discovered in production
- Accessibility requirements updated
- Performance targets adjusted

**Review Cadence:** Review test scenarios quarterly or when designs change
````

---

## Usage Notes

**When generating:**

1. Replace all `[placeholder]` text with actual values
2. Ensure all 8 coverage dimensions are represented
3. Include Figma links as comments on relevant scenarios
4. Generate at least 25 scenarios total, target 30-35
5. Include test data fixtures that support the scenarios
6. Calculate estimated test execution time based on scenario count

**After generation:**

- Share with QA team for review
- Use scenarios to inform Engineering Design Doc (EDD)
- Generate Playwright test stubs from scenarios
- Create test data fixtures in actual format (JSON/YAML)
- Set up continuous validation against Figma updates
