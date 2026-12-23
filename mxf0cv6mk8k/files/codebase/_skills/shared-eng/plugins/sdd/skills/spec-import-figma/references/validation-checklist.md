# Validation & Quality Checklist

Use this checklist to ensure generated test scenarios meet quality standards.

---

## Pre-Generation Validation

Run these checks **before** generating scenarios to ensure sufficient information:

### Input Validation

- [ ] Figma URL is valid and accessible
- [ ] File/node structure was successfully analyzed OR user provided manual description
- [ ] At least 1 UI pattern detected or identified

### Question Response Validation

- [ ] Feature purpose is clear and specific (not vague like "manage things")
- [ ] Target users are identified (first-time, returning, admin, etc.)
- [ ] Primary user flow described with at least 3 steps
- [ ] At least 3 clarifying questions answered with meaningful responses
- [ ] At least 1 edge case identified
- [ ] At least 1 error scenario identified

### Minimum Requirements

- [ ] At least 1 happy path can be derived from responses
- [ ] At least 3 user interactions can be identified
- [ ] Feature context is sufficient to write testable scenarios

**If validation fails:**

- Prompt user for additional information
- Ask follow-up questions to fill gaps
- Explain what information is still needed
- Offer to proceed with limited scenario generation if user prefers

---

## Post-Generation Validation

Run these checks **after** generating scenarios to ensure quality output:

### Coverage Validation

**Scenario Count:**

- [ ] Minimum 25 scenarios generated (target: 30-35)
- [ ] All 8 coverage dimensions represented
  - [ ] Happy paths: 3-5 scenarios
  - [ ] User interactions: 8-12 scenarios
  - [ ] Error handling: 3-5 scenarios
  - [ ] Edge cases: 3-5 scenarios
  - [ ] Accessibility: 2-3 scenarios
  - [ ] Responsive design: 1-2 scenarios
  - [ ] Performance: 1-2 scenarios
  - [ ] Cross-cutting concerns: 2-4 scenarios

**Coverage Quality:**

- [ ] Each dimension has unique scenarios (no duplicates across sections)
- [ ] Scenarios are appropriately categorized
- [ ] No obvious gaps in coverage

### Gherkin Syntax Validation

**Structure:**

- [ ] All scenarios follow proper Gherkin format
- [ ] Feature and Background blocks present
- [ ] Scenario names are descriptive and user-focused

**Steps:**

- [ ] "Given" steps set up context/preconditions
- [ ] "When" steps describe single user actions
- [ ] "Then" steps assert expected outcomes
- [ ] "And" steps used appropriately
- [ ] No missing or empty steps

**Language:**

- [ ] Present tense used consistently
- [ ] User-focused language (not technical)
- [ ] Specific and testable assertions
- [ ] No placeholder text like [TODO], [FILL IN], etc.

### Figma References

- [ ] At least 50% of scenarios include Figma frame references
- [ ] Figma links are properly formatted with node-id
- [ ] Links are embedded as markdown comments
- [ ] Links point to relevant frames for each scenario

### Content Quality

**Scenario Names:**

- [ ] Names are user-focused (not developer-focused)
- [ ] Names describe behavior, not implementation
- [ ] Names are unique and distinguishable
- [ ] Names are concise (under 100 characters)

**Scenario Steps:**

- [ ] Steps are clear and unambiguous
- [ ] One action per "When" step
- [ ] Assertions are specific and testable
- [ ] Business language used (not technical jargon)

### Test Data

- [ ] Test data requirements section present
- [ ] At least 2 test user personas defined
- [ ] Test data sets identified (minimal, standard, large)
- [ ] Edge case data defined (empty, max, boundary values)

### Metadata

- [ ] Feature overview present and accurate
- [ ] Coverage summary shows counts per dimension
- [ ] Total scenario count is accurate
- [ ] Estimated test execution time provided
- [ ] Summary statistics section complete

---

## Quality Indicators

Use these indicators to assess overall quality:

### ✅ Good Quality Indicators

**Scenario Names:**

- ✅ "User bypasses landing modal to select products"
- ✅ "Search filters products by category and price range"
- ✅ "Empty state displays call-to-action for new users"

**Step Language:**

- ✅ "Given I am a logged-in brand user"
- ✅ "When I click the 'Connect Products' button"
- ✅ "Then I should see the product selection modal"

**Coverage:**

- ✅ Multiple happy paths for different user types
- ✅ Comprehensive interaction coverage (all buttons, forms, lists tested)
- ✅ Specific error messages validated
- ✅ Edge cases are realistic and relevant

**Figma Integration:**

- ✅ Links to specific frames, not just file root
- ✅ Frame names match scenario context
- ✅ Visual assertions reference Figma designs

### ❌ Bad Quality Indicators

**Scenario Names (Too Technical):**

- ❌ "API call to /products endpoint succeeds"
- ❌ "Modal component renders correctly"
- ❌ "Database query returns results"

**Step Language (Too Vague):**

- ❌ "Given the system is ready"
- ❌ "When I do something"
- ❌ "Then it works"

**Coverage Issues:**

- ❌ Only happy paths, no error scenarios
- ❌ Generic scenarios that could apply to any feature
- ❌ No accessibility or performance scenarios
- ❌ Duplicate scenarios in different sections

**Missing Details:**

- ❌ Placeholder text like [TODO] or [FILL IN]
- ❌ No Figma references at all
- ❌ No test data requirements
- ❌ Vague assertions ("should work properly")

---

## Quality Score

Calculate a quality score to assess generated scenarios:

### Scoring Rubric (100 points total)

**Coverage (40 points):**

- All 8 dimensions represented (30 points)
- Minimum scenario counts met (10 points)

**Gherkin Quality (25 points):**

- Valid syntax (10 points)
- Business language (10 points)
- Specific assertions (5 points)

**Figma Integration (15 points):**

- References embedded (10 points)
- Links are relevant (5 points)

**Completeness (20 points):**

- No placeholder text (5 points)
- Test data defined (5 points)
- Metadata complete (5 points)
- Proper categorization (5 points)

### Quality Levels

- **90-100:** Excellent - Production ready
- **75-89:** Good - Minor refinements needed
- **60-74:** Acceptable - Review and enhance
- **Below 60:** Poor - Significant rework required

---

## Common Issues & Fixes

### Issue: Too few scenarios generated

**Fix:** Review clarifying question responses, ask additional questions, expand coverage in weak dimensions

### Issue: Scenarios are too technical

**Fix:** Rewrite scenario names and steps using business language, focus on user behavior not implementation

### Issue: Duplicate scenarios

**Fix:** Review and consolidate, ensure each scenario tests unique behavior

### Issue: Missing Figma references

**Fix:** Go back to Figma analysis, identify relevant frames for each scenario, add links

### Issue: Vague assertions

**Fix:** Make assertions specific and testable, define exact expected values

### Issue: Invalid Gherkin syntax

**Fix:** Review Gherkin reference guide, correct step keywords and structure

### Issue: No test data

**Fix:** Analyze scenarios to identify required test data, define user personas and data sets

### Issue: Placeholder text remains

**Fix:** Replace all [TODO], [FILL IN], etc. with actual content based on user responses

---

## Final Checklist

Before delivering generated scenarios to user:

- [ ] Ran all pre-generation validation checks
- [ ] Ran all post-generation validation checks
- [ ] Quality score is 75 or above
- [ ] No common issues detected
- [ ] File structure matches template
- [ ] All sections are complete
- [ ] Ready for user review

**If all checks pass:** Deliver scenarios with confidence

**If any checks fail:** Fix issues or notify user of limitations and offer to iterate
