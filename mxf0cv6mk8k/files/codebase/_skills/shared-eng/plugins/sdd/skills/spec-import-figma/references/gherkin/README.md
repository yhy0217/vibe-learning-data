# Gherkin Best Practices

Comprehensive guide to writing high-quality Gherkin scenarios for behavior-driven development (BDD).

---

## Table of Contents

1. [Gherkin Syntax Basics](#gherkin-syntax-basics)
2. [Writing Style Guidelines](#writing-style-guidelines)
3. [Scenario Organization](#scenario-organization)
4. [Data Tables](#data-tables)
5. [Tags and Organization](#tags-and-organization)
6. [Common Antipatterns](#common-antipatterns)
7. [Examples](#examples)

---

## Gherkin Syntax Basics

### Feature

Container for related scenarios testing a specific feature.

```gherkin
Feature: User Authentication
  As a user
  I want to log in securely
  So that I can access my account
```

**Components:**

- **Feature name:** Brief, descriptive title
- **Narrative (optional):** As a / I want / So that format
- **Description (optional):** Additional context

---

### Background

Common setup steps that run before each scenario in the feature.

```gherkin
Background:
  Given I am on the login page
  And the database is in a clean state
```

**When to use:**

- Repeated preconditions across scenarios
- Test data setup
- Navigation to starting point

**When not to use:**

- Complex setup (extract to test helpers)
- Scenario-specific setup (include in scenario)

---

### Scenario

Individual test case describing a specific behavior.

```gherkin
Scenario: Successful login with valid credentials
  Given I am on the login page
  When I enter valid credentials
  And I click the "Login" button
  Then I should be redirected to the dashboard
  And I should see a welcome message
```

**Components:**

- **Scenario name:** User-focused description of behavior
- **Given:** Preconditions and context
- **When:** Actions taken by user
- **Then:** Expected outcomes
- **And/But:** Continuation of previous step type

---

### Scenario Outline

Template for testing same behavior with multiple data sets.

```gherkin
Scenario Outline: Login with various credentials
  Given I am on the login page
  When I enter email "<email>" and password "<password>"
  And I click "Login"
  Then I should see "<result>"

  Examples:
    | email              | password   | result                    |
    | valid@example.com  | correct123 | Welcome message           |
    | invalid@example.com| wrong456   | Invalid credentials error |
    | valid@example.com  |            | Password is required      |
```

**When to use:**

- Same behavior, different data
- Boundary value testing
- Multiple similar cases

---

## Writing Style Guidelines

### Use Business Language

❌ **Bad - Technical jargon:**

```gherkin
When I POST to /api/users with payload {"name": "John"}
Then the HTTP status code should be 201
And the database should have a new row in users table
```

✅ **Good - Business language:**

```gherkin
When I create a new user "John"
Then the user should be created successfully
And "John" should appear in the user list
```

**Why:** Gherkin should be readable by non-technical stakeholders.

---

### Focus on Behavior, Not Implementation

❌ **Bad - Implementation details:**

```gherkin
When I click the button with id "submit-btn"
And the form data is serialized to JSON
And an AJAX POST request is made
```

✅ **Good - User behavior:**

```gherkin
When I submit the form
```

**Why:** Tests should survive implementation changes.

---

### One Action Per "When" Step

❌ **Bad - Multiple actions:**

```gherkin
When I enter "john@example.com", type "password123", and click "Login"
```

✅ **Good - Separate steps:**

```gherkin
When I enter email "john@example.com"
And I enter password "password123"
And I click "Login"
```

**Why:** Clear, traceable actions; easier to debug failures.

---

### Multiple Assertions in "Then" Are OK

✅ **Good - Multiple assertions:**

```gherkin
Then I should see a success message
And I should be on the dashboard page
And my email should be displayed in the header
And the notification badge should show "0"
```

**Why:** Related outcomes of a single action can be grouped.

---

### Be Specific and Concrete

❌ **Bad - Vague:**

```gherkin
Given there are some products
When I search for stuff
Then I see results
```

✅ **Good - Specific:**

```gherkin
Given there are 50 products in the catalog
When I search for "ceramic vase"
Then I should see 5 products matching "ceramic vase"
And the search took less than 2 seconds
```

---

### Use Present Tense

✅ **Good:**

```gherkin
Given I am logged in
When I click "Settings"
Then I see the settings page
```

❌ **Bad:**

```gherkin
Given I was logged in
When I clicked "Settings"
Then I saw the settings page
```

---

## Scenario Organization

### Group Related Scenarios

Organize scenarios by:

1. Feature area
2. User type
3. Happy path → edge cases → errors
4. Complexity (simple → complex)

```gherkin
# Happy Paths
Scenario: User successfully logs in
Scenario: User successfully signs up

# Edge Cases
Scenario: User login with caps lock on
Scenario: User login with leading/trailing spaces

# Error Cases
Scenario: User login with invalid password
Scenario: User login when account is locked
```

---

### Keep Scenarios Independent

❌ **Bad - Dependent scenarios:**

```gherkin
Scenario: Create a product
  When I create product "Widget"
  Then the product should be saved

Scenario: Edit the product  # Depends on previous scenario!
  When I edit product "Widget"
  Then the changes should be saved
```

✅ **Good - Independent:**

```gherkin
Scenario: Create a product
  When I create product "Widget"
  Then the product should be saved

Scenario: Edit a product
  Given a product "Widget" exists
  When I edit the product
  Then the changes should be saved
```

---

### Use Background for Common Setup

```gherkin
Feature: Product Management

  Background:
    Given I am logged in as a brand user
    And I am on the Products page

  Scenario: Create a new product
    When I click "Add Product"
    # ... rest of scenario

  Scenario: Edit an existing product
    Given a product "Widget" exists
    When I click "Edit" for "Widget"
    # ... rest of scenario
```

---

### Logical Scenario Length

**Good length:** 5-10 steps
**Maximum:** 15 steps

❌ **Too long:**

```gherkin
Scenario: Complete checkout process  # 25 steps
  Given I am on the homepage
  When I search for "widget"
  And I click the first result
  And I select quantity "2"
  And I click "Add to Cart"
  And I click "View Cart"
  And I click "Checkout"
  And I enter shipping address
  And I enter billing address
  And I select shipping method
  And I review order
  And I enter payment info
  And I enter card number
  # ... 13 more steps
```

✅ **Better - Split into multiple scenarios:**

```gherkin
Scenario: Add product to cart
  When I add "Widget" to my cart
  Then my cart should contain 1 item

Scenario: Checkout with shipping address
  Given I have items in my cart
  When I complete checkout with my shipping address
  Then my order should be placed successfully
```

---

## Data Tables

### Use for Multiple Similar Assertions

```gherkin
Scenario: User profile displays all fields correctly
  Given I view my profile
  Then I should see the following information:
    | Field        | Value                |
    | Name         | John Doe             |
    | Email        | john@example.com     |
    | Phone        | (555) 123-4567       |
    | Member Since | January 1, 2024      |
```

---

### Use for Parameterized Examples

```gherkin
Scenario Outline: Password validation
  When I enter password "<password>"
  Then I should see "<message>"

  Examples:
    | password    | message                                 |
    | abc         | Password must be at least 8 characters  |
    | abcdefgh    | Password must contain a number          |
    | Abc12345    | Valid password                          |
```

---

### Keep Tables Readable

✅ **Good - Aligned columns:**

```gherkin
| Name         | Email                | Status   |
| John Doe     | john@example.com     | Active   |
| Jane Smith   | jane@example.com     | Inactive |
```

❌ **Bad - Unaligned:**

```gherkin
| Name | Email | Status |
| John Doe | john@example.com | Active |
| Jane Smith | jane@example.com | Inactive |
```

---

### Use Tables for Lists

```gherkin
Then I should see the following products:
  | Product Name      | Price  | Stock |
  | Ceramic Vase      | $45.00 | 12    |
  | Ceramic Bowl      | $32.00 | 8     |
  | Ceramic Plate Set | $89.00 | 5     |
```

---

## Tags and Organization

### Common Tags

```gherkin
@smoke
Scenario: Critical login functionality
  # Test runs in smoke test suite

@regression
Scenario: Edge case in login
  # Test runs in full regression suite

@wip
Scenario: New feature in development
  # Test is work in progress

@bug-12345
Scenario: Regression test for bug 12345
  # Links to specific bug report

@slow
Scenario: Load test with large dataset
  # Test takes longer to run

@accessibility
Scenario: Login form is keyboard navigable
  # Accessibility test

@mobile
Scenario: Login on mobile device
  # Mobile-specific test
```

---

### Feature-Level Tags

```gherkin
@authentication @critical
Feature: User Login
  # All scenarios in this feature inherit tags

  Scenario: Login with valid credentials
    # This scenario has tags: @authentication, @critical
```

---

### Tag Organization Strategy

**By Priority:**

- `@smoke` - Critical happy paths (run on every commit)
- `@regression` - Full test suite (run before release)
- `@wip` - In development (excluded from CI)

**By Type:**

- `@ui` - User interface tests
- `@api` - API tests
- `@integration` - Integration tests
- `@e2e` - End-to-end tests

**By Feature Area:**

- `@authentication`
- `@catalog`
- `@checkout`
- `@search`

**By Concern:**

- `@accessibility`
- `@performance`
- `@security`
- `@mobile`

---

## Common Antipatterns

### 1. Incidental Details

❌ **Bad:**

```gherkin
Given I am on the page "https://example.com/products?sort=name&page=1"
When I click the button at coordinates (245, 367)
```

✅ **Good:**

```gherkin
Given I am on the Products page
When I click the "Add Product" button
```

---

### 2. Conjunction Steps (And in description)

❌ **Bad:**

```gherkin
When I enter my email and password and click login
```

✅ **Good:**

```gherkin
When I enter my email
And I enter my password
And I click "Login"
```

---

### 3. Testing Implementation

❌ **Bad:**

```gherkin
Then the "success" CSS class should be added to the button
And the Redux store should have action type "LOGIN_SUCCESS"
```

✅ **Good:**

```gherkin
Then I should see a success message
And I should be logged in
```

---

### 4. Too Abstract

❌ **Bad:**

```gherkin
Given the system is in the right state
When I do the thing
Then the outcome should be correct
```

✅ **Good:**

```gherkin
Given I am logged in as a brand user
When I create a new product
Then the product should appear in my catalog
```

---

### 5. Too Detailed

❌ **Bad:**

```gherkin
When I move my mouse to coordinates (100, 200)
And I click the left mouse button
And I wait for 500ms
And I see the DOM element with id "modal" has class "visible"
```

✅ **Good:**

```gherkin
When I click "Add Product"
Then I should see the product modal
```

---

### 6. Testing Multiple Behaviors

❌ **Bad:**

```gherkin
Scenario: User can login and create products and edit them and delete them
  # Tests login + create + edit + delete in one scenario
```

✅ **Good:**

```gherkin
Scenario: User can login
Scenario: User can create products
Scenario: User can edit products
Scenario: User can delete products
```

---

### 7. Brittle Tests (UI-coupled)

❌ **Bad:**

```gherkin
When I click the third button in the second row of the products table
```

✅ **Good:**

```gherkin
When I click "Edit" for product "Ceramic Vase"
```

---

## Examples

### Example 1: E-commerce Checkout

```gherkin
@checkout @critical @smoke
Feature: Checkout Process
  As a customer
  I want to purchase products
  So that I can receive them

  Background:
    Given I am logged in as a customer
    And I have items in my cart

  @happy-path
  Scenario: Successful checkout with saved payment method
    When I proceed to checkout
    And I select my saved shipping address
    And I select my saved payment method
    And I review my order
    And I click "Place Order"
    Then I should see an order confirmation
    And I should receive an order confirmation email
    And my cart should be empty

  @payment @error
  Scenario: Checkout fails with invalid payment
    When I proceed to checkout
    And I enter invalid credit card information
    And I click "Place Order"
    Then I should see an error message: "Invalid payment information"
    And my order should not be placed
    And my cart should still contain my items

  @edge-case
  Scenario: Product becomes unavailable during checkout
    Given product "Widget" has 1 item in stock
    And I have "Widget" in my cart
    When another customer purchases the last "Widget"
    And I try to complete checkout
    Then I should see a message: "Widget is no longer available"
    And I should have the option to remove it from my cart
```

---

### Example 2: Search Functionality

```gherkin
@search @core-feature
Feature: Product Search
  Users should be able to search for products by keyword

  Background:
    Given the following products exist:
      | Name              | Category    | Price  |
      | Ceramic Vase      | Home Decor  | $45.00 |
      | Ceramic Bowl      | Kitchen     | $32.00 |
      | Glass Vase        | Home Decor  | $55.00 |

  Scenario: Search returns relevant results
    When I search for "ceramic"
    Then I should see 2 products:
      | Name         |
      | Ceramic Vase |
      | Ceramic Bowl |
    And the results should be sorted by relevance

  Scenario: Search with no results
    When I search for "xyz123nonexistent"
    Then I should see a message: "No products found"
    And I should see suggestions to modify my search
    And I should see popular categories as alternatives

  Scenario Outline: Search with filters
    When I search for "<term>"
    And I filter by category "<category>"
    Then I should see <count> product(s)

    Examples:
      | term    | category   | count |
      | ceramic | Home Decor | 1     |
      | ceramic | Kitchen    | 1     |
      | vase    | Home Decor | 2     |
```

---

### Example 3: Form Validation

```gherkin
@forms @validation
Feature: User Registration Form

  Background:
    Given I am on the registration page

  @happy-path
  Scenario: Successful registration with valid data
    When I enter email "john@example.com"
    And I enter password "SecurePass123"
    And I enter password confirmation "SecurePass123"
    And I accept the terms of service
    And I click "Register"
    Then my account should be created
    And I should receive a welcome email
    And I should be logged in automatically

  @validation
  Scenario Outline: Password validation rules
    When I enter password "<password>"
    Then I should see "<message>"

    Examples:
      | password    | message                                      |
      | abc         | Password must be at least 8 characters       |
      | abcdefgh    | Password must contain at least one number    |
      | 12345678    | Password must contain at least one letter    |
      | Abc12345    | ✓ Password meets requirements                |

  @error
  Scenario: Registration with existing email
    Given a user with email "john@example.com" exists
    When I try to register with email "john@example.com"
    Then I should see an error: "This email is already registered"
    And I should see a "Login instead" link
```

---

## Best Practices Summary

**Do:**

- ✅ Use business language
- ✅ Focus on behavior, not implementation
- ✅ Keep scenarios independent
- ✅ Use present tense
- ✅ Be specific and concrete
- ✅ One action per "When" step
- ✅ Use data tables for lists and examples
- ✅ Tag scenarios appropriately
- ✅ Keep scenarios short (5-10 steps)

**Don't:**

- ❌ Include technical implementation details
- ❌ Test multiple behaviors in one scenario
- ❌ Make scenarios depend on each other
- ❌ Use vague or abstract language
- ❌ Couple tests to UI structure
- ❌ Combine multiple actions in one step
- ❌ Create overly long scenarios (>15 steps)
- ❌ Include incidental details

---

## Readability Checklist

Before finalizing scenarios, check:

□ Can a non-technical stakeholder understand what this tests?
□ Is the scenario name clear and descriptive?
□ Are the steps written in business language?
□ Does the scenario test one specific behavior?
□ Are implementation details hidden?
□ Is the scenario independent of other scenarios?
□ Would this test still be valid if the UI changed?
□ Are all steps necessary (no redundant steps)?
□ Is the expected outcome clear?
□ Are data tables properly formatted and aligned?

---

## Using This Reference

**When generating scenarios:**

1. Start with business language (what user sees/does)
2. Focus on behavior (what happens), not implementation (how it works)
3. Keep scenarios independent and focused
4. Use data tables for multiple similar cases
5. Tag appropriately for organization
6. Follow the structure: Given/When/Then
7. Review against antipatterns
8. Validate with readability checklist

**Quality indicators:**

- ✅ Scenarios read like user stories
- ✅ Non-developers can understand them
- ✅ Implementation can change without changing scenarios
- ✅ Each scenario tests one specific behavior
- ✅ Failures are easy to diagnose
