<!-- markdownlint-disable MD040 -->

# Feature Header Template

Template for the header section of generated `.feature` files.

---

## Standard Feature Header

````gherkin
# Feature: {FEATURE_NAME}

**Figma Design Reference:**
- File: {FIGMA_FILE_NAME}
- Link: {FIGMA_URL}
- Node: {NODE_ID} (if specified)
- Last Modified: {LAST_MODIFIED_DATE}

**Feature Overview:**
{BRIEF_DESCRIPTION}

As a {USER_TYPE}
I want to {CAPABILITY}
So that {BENEFIT}

**Test Coverage:**
This test specification covers:
- ✅ Happy paths ({X} scenarios)
- ✅ User interactions ({X} scenarios)
- ✅ Error handling ({X} scenarios)
- ✅ Edge cases ({X} scenarios)
- ✅ Accessibility ({X} scenarios)
- ✅ Responsive design ({X} scenarios)
- ✅ Performance ({X} scenarios)
- ✅ Cross-cutting concerns ({X} scenarios)

**Total:** {TOTAL} scenarios

---

## Background Context

```gherkin
Feature: {FEATURE_NAME}
  As a {USER_TYPE}
  I want to {CAPABILITY}
  So that {BENEFIT}

  Background:
    Given {COMMON_PRECONDITION_1}
    And {COMMON_PRECONDITION_2}
````

````

---

## Variables to Replace

### Required

- `{FEATURE_NAME}` - Name of the feature from Figma or user input
  - Example: "Bypass Landing Modal for Product Selection"

- `{FIGMA_FILE_NAME}` - Name from Figma file metadata
  - Example: "Catalog Connect fast-follows"

- `{FIGMA_URL}` - Full Figma URL
  - Example: "https://www.figma.com/design/hdcvpXRiAEVbVZPmEx7em8/?node-id=2002-6"

- `{LAST_MODIFIED_DATE}` - From Figma metadata
  - Example: "January 29, 2026"

- `{BRIEF_DESCRIPTION}` - From user responses to clarifying questions
  - Example: "Streamline catalog connection by allowing brands to skip the initial landing modal and proceed directly to product selection."

- `{USER_TYPE}` - Primary user type
  - Example: "brand user", "retailer", "admin"

- `{CAPABILITY}` - What user wants to do
  - Example: "connect my catalog products quickly"

- `{BENEFIT}` - Why user wants to do it
  - Example: "I can complete setup faster with less friction"

- `{X}` - Scenario counts per dimension
  - Count scenarios in each category during generation

- `{TOTAL}` - Total scenario count
  - Sum of all scenarios

- `{COMMON_PRECONDITION_1}`, `{COMMON_PRECONDITION_2}` - Shared preconditions
  - Example: "I am a logged-in brand user", "I have products in my catalog"

### Optional

- `{NODE_ID}` - Only if specific node was targeted
  - Example: "2002-6"
  - If not specified, omit this line

---

## Conditional Sections

### With Specific Node

```gherkin
**Figma Design Reference:**
- File: {FIGMA_FILE_NAME}
- Section: {SECTION_NAME}
- Link: {FIGMA_URL}
- Node: {NODE_ID}
- Last Modified: {LAST_MODIFIED_DATE}
````

### Whole File (No Node)

```gherkin
**Figma Design Reference:**
- File: {FIGMA_FILE_NAME}
- Link: {FIGMA_URL}
- Last Modified: {LAST_MODIFIED_DATE}
```

---

## Footer Template

````gherkin
---

## Non-Functional Requirements

```gherkin
Feature: Non-Functional Requirements for {FEATURE_NAME}

Scenario: Performance Requirements
  * {METRIC_1} achieves {TARGET_1}
  * {METRIC_2} achieves {TARGET_2}
  * {METRIC_3} achieves {TARGET_3}

Scenario: Accessibility Requirements
  * WCAG 2.1 Level AA compliance
  * Keyboard navigation for all interactions
  * Screen reader compatible with ARIA labels
  * Color contrast ratio ≥ 4.5:1 for text
  * Focus indicators visible and clear

Scenario: Security Requirements
  * User authentication required
  * CSRF tokens included in all form submissions
  * Data encrypted in transit (HTTPS)
  * Authorization checks prevent unauthorized access

Scenario: Reliability Requirements
  * {AVAILABILITY_REQUIREMENT}
  * Graceful degradation when API is slow
  * Auto-save draft state every {N} seconds
  * Retry logic for failed API calls ({N} attempts)
````

---

## Test Data Requirements

```yaml
# Test User Accounts
test_users:
  - id: "{USER_ID_1}"
    type: "{USER_TYPE_1}"
    {ATTRIBUTES}

  - id: "{USER_ID_2}"
    type: "{USER_TYPE_2}"
    {ATTRIBUTES}

# Test Data
test_data:
  - id: "{DATA_ID_1}"
    {DATA_ATTRIBUTES}

  - id: "{DATA_ID_2}"
    {DATA_ATTRIBUTES}

# Special Cases
edge_cases:
  - empty_state: {DESCRIPTION}
  - max_limit: {DESCRIPTION}
  - boundary: {DESCRIPTION}
```

---

## Summary Statistics

**Total Scenarios:** {TOTAL}

**Coverage Areas:**

- ✅ Happy paths ({X} scenarios)
- ✅ User interactions ({X} scenarios)
- ✅ Error handling ({X} scenarios)
- ✅ Edge cases ({X} scenarios)
- ✅ Accessibility ({X} scenarios)
- ✅ Responsive design ({X} scenarios)
- ✅ Performance ({X} scenarios)
- ✅ Cross-cutting concerns ({X} scenarios)

**Estimated Test Execution Time:** ~{LOW}-{HIGH} hours for full manual regression
**Automation Priority:** {HIGH/MEDIUM/LOW} (critical user flow)

**Figma References:** Embedded throughout scenarios for visual context

**Next Steps:**

1. Review scenarios for completeness
2. Create test data fixtures
3. Implement automation (if applicable)
4. Add to test execution plan

```

---

## Usage in Generation

1. Start with header template
2. Replace all `{VARIABLES}` with actual values
3. Add Background if common preconditions exist
4. Generate scenario sections
5. Add footer with non-functional requirements
6. Add test data requirements
7. Add summary statistics
```
