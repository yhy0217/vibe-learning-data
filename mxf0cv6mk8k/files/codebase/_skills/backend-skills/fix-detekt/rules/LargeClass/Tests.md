# Test Classes

Test classes are the **most common** source of LargeClass violations. This guide provides a complete
10-step workflow for splitting large test classes using the automated `extract_tests.py` script.

## 10-Step Workflow for Test Classes

## Step 1: Analyze the Test Class

Use the `analyze_test_groups.py` script to quickly understand the test file structure.

DO NOT READ THE WHOLE FILE, THEY ARE LARGE!

```bash
# Analyze test file (shows lines, test count, and sorted test names)
python3 .claude/skills/fix-detekt/rules/LargeClass/scripts/analyze_test_groups.py path/to/LargeTestClass.kt
```

Use the output to understand:

- Avoids reading massive files into Claude's context
- Test names to group by functionality
- Total lines and test count
- Line numbers for reference

**Example output:**

```bash
$ python3 .claude/skills/fix-detekt/rules/LargeClass/scripts/analyze_test_groups.py \
    messenger/src/integrationTest/kotlin/com/faire/messenger/MessengerActionsV3Test.kt

=== Test Method Analysis ===
File: messenger/src/integrationTest/kotlin/com/faire/messenger/MessengerActionsV3Test.kt
Total lines: 1922
Total test methods: 54

=== Test Names by Theme ===

212: admin can access all conversations
245: admin can send messages as any user
...
1850: should send notification on new message
```

## Step 2: Create Backup (CRITICAL)

**Before making any changes:**

```bash
cp path/to/LargeTestClass.kt path/to/LargeTestClass.kt.backup
```

⚠️ **This backup is mandatory for validation in Step 7.**

## Step 3: Group Tests by Functionality

Analyze test names and group by:

### Option A: By Feature

```text
- Order creation tests
- Order validation tests
- Payment processing tests
- Notification tests
```

### Option B: By User Type

```text
- Retailer tests
- Brand tests
- Admin tests
```

### Option C: By API Endpoint

```text
- POST /orders tests
- GET /orders tests
- PUT /orders tests
- DELETE /orders tests
```

### Example: MessengerActionsV3Test grouping

```text
54 total tests grouped into:
- Authorization/Admin (6 tests) → MessengerAuthorizationTest.kt
- Conversation Access (8 tests) → MessengerConversationAccessTest.kt
- Message Sending (12 tests) → MessengerMessageSendingTest.kt
- Product Attachment (4 tests) → MessengerProductAttachmentTest.kt
- Notifications (10 tests) → MessengerNotificationTest.kt
- AI/Moderation (8 tests) → MessengerModerationTest.kt
- Error Handling (6 tests) → MessengerErrorHandlingTest.kt
```

## Step 4: Extract Tests Using the Script

Use the `extract_tests.py` script to automatically extract tests into new files:

```bash
python3 .claude/skills/fix-detekt/rules/LargeClass/scripts/extract_tests.py \
    OriginalTest.kt \
    NewTestFile.kt \
    "test one" "test two" "test three"
```

**What the script does:**

- ✅ Copies package declaration and imports
- ✅ Copies class annotations (@MiskTest, @TagProductArea, etc.)
- ✅ Copies ALL class-level properties (@get:Rule, @Inject, lateinit var, val, etc.)
- ✅ Copies @Before/@BeforeEach/@BeforeAll/@After/@AfterEach setup methods
- ✅ Copies specified test methods with ALL annotations
- ✅ Automatically finds and copies helper methods used by tests
- ✅ Recursively finds helper methods used by other helpers
- ✅ Finds helpers called from setup methods
- ✅ Handles multi-line builder patterns (like FaireBackendTestRule.Builder())
- ✅ Places helper methods AFTER @Test methods (following Faire's code organization standards)

**Example:**

```bash
# Extract sales tests into a new file
python3 .claude/skills/fix-detekt/rules/LargeClass/scripts/extract_tests.py \
    BrandDashboardApiTest.kt \
    BrandDashboardSalesTest.kt \
    "total sales" "average order value" "total sales time zone edge cases"

# Output:
# ✓ Created BrandDashboardSalesTest.kt with 3 tests
#   Copied 2 helper methods: calculateSales, formatCurrency
```

**Tips:**

-
- Run the script multiple times to create multiple new test files
- The script will error if the output file already exists (safety check)
- The script preserves tests exactly as they appear in the original

**Naming convention:**

- Use descriptive names that indicate what's being tested
- Keep "Test" suffix: `{Feature}Test.kt`
- Each file should represent a cohesive group of tests

## Step 5: Validate the Split (MANDATORY)

**This is the most critical step. Do not skip.**

```bash
python3 .claude/skills/fix-detekt/rules/LargeClass/scripts/validate_test_split.py \
    path/to/LargeTestClass.kt.backup \
    path/to/NewTestClass1.kt \
    path/to/NewTestClass2.kt \
    path/to/NewTestClass3.kt
```

**Example:**

```bash
python3 .claude/skills/fix-detekt/rules/LargeClass/scripts/validate_test_split.py \
    MessengerActionsV3Test.kt.backup \
    MessengerAuthorizationTest.kt \
    MessengerConversationAccessTest.kt \
    MessengerMessageSendingTest.kt \
    MessengerProductAttachmentTest.kt \
    MessengerNotificationTest.kt \
    MessengerModerationTest.kt \
    MessengerErrorHandlingTest.kt
```

**Expected output:**

```text
Analyzing test methods...

Extracting tests from original file: MessengerActionsV3Test.kt.backup
Found 54 test methods in original file

Extracting tests from new files:
  - MessengerAuthorizationTest.kt
  - MessengerConversationAccessTest.kt
  - MessengerMessageSendingTest.kt
  - MessengerProductAttachmentTest.kt
  - MessengerNotificationTest.kt
  - MessengerModerationTest.kt
  - MessengerErrorHandlingTest.kt
Found 54 test methods in new files

Test counts match! Comparing test content...

================================================
VALIDATION RESULTS
================================================

✓ Successfully matched: 54 tests

================================================
✓ VALIDATION PASSED

All test methods from the original file are present
in the new files with identical content.
```

**If validation fails:**

❌ **Missing tests:**

```text
✗ Missing tests: 2
  - 001_should_validate_payment_amount.txt
  - 008_should_handle_concurrent_orders.txt
```

→ **Action:** Find these tests in the backup, copy to appropriate new file, re-run validation

⚠️ **Modified tests:**

```text
⚠ Modified tests: 1
  - 005_should_calculate_total_with_tax.txt
```

→ **Action:** Compare original and new, restore exact content, re-run validation

**Do not proceed to Step 6 until validation passes.**

## Step 6: Compile the New Files

**Before running detekt or tests, ensure the code compiles:**

```bash
# Compile the new test files to catch any syntax/import errors
bazel build //project:integration_test_target   # confirms Kotlin compilation; find the exact target via `bazel query //project/...`

# Or for unit tests:
bazel build //project:test_target   # find the exact target via `bazel query //project/...`
```

**If compilation fails:**

- Common issues: missing imports, missing properties (@get:Rule, @Inject), syntax errors
- Fix the issues in the new test files
- Re-run compilation until it succeeds
- Then proceed to Step 6.5

**Why this step matters:**

- Catches compilation errors immediately after extraction
- Faster feedback than running detekt or tests
- Ensures all properties (@get:Rule, @Inject, etc.) were copied correctly
- Verifies all imports are present

## Step 6.5: Verify @MiskTestModule Annotation

**After compilation succeeds, verify all new test files have the @MiskTestModule annotation:**

Integration tests that use Misk modules require the `@MiskTestModule` annotation on the module property.
Without this annotation, tests may fail with module binding errors.

**Check each new test file for the pattern:**

```kotlin
@MiskTestModule
val module = TestYourProjectModule()
// or
@MiskTestModule
val module = object : InstallOnceModule() {
    override fun configure() {
        // module configuration
    }
}
```

**Common symptoms when @MiskTestModule is missing:**

- Tests fail with "No implementation was bound" errors
- Module dependencies are not properly injected
- @Inject properties are null at runtime

**How to add if missing:**

1. Import the annotation: `import misk.testing.MiskTestModule`
2. Add `@MiskTestModule` annotation above the module property declaration
3. Recompile to verify: `bazel build //project:integration_test_target` (find the exact target via `bazel query //project/...`)

**Example from existing codebase:**

```kotlin
@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class SearchBrandsClientTest {
    @MiskTestModule
    val module = object : InstallOnceModule() {
        override fun configure() {
            install(TestSearchModule())
        }
    }

    @Inject private lateinit var searchClient: SearchBrandsClient

    @Test
    fun `test search functionality`() {
        // test code
    }
}
```

## Step 7: Run Detekt and Remove Unused Properties

**After compilation succeeds, run detekt to catch any style violations:**

```bash
# Run detekt on the project to check new test files
bazel build //project/...   # builds everything under the tree, including Detekt lint targets (there is no separate ":detekt" target)
```

**If detekt fails with unused properties/functions:**

The extraction script copies ALL properties from the original class, but not all are used in each new file.
Use the automated cleanup script to remove unused members:

```bash
# From the backend/ directory, run:
python3 .claude/skills/fix-detekt/rules/LargeClass/scripts/remove_unused_properties.py \
    path/to/NewTest1.kt \
    path/to/NewTest2.kt \
    path/to/NewTest3.kt

# The script will:
# 1. Run detekt to identify unused @Inject properties and private functions
# 2. Automatically remove them from the files
# 3. Report which members were removed

# Example:
python3 .claude/skills/fix-detekt/rules/LargeClass/scripts/remove_unused_properties.py \
    backend/backend-brand-dashboard/src/integrationTest/kotlin/com/faire/brand/dashboard/\
BrandDashboardSalesAnalyticsTest.kt \
    backend/backend-brand-dashboard/src/integrationTest/kotlin/com/faire/brand/dashboard/\
BrandDashboardInsiderTest.kt
```

**After running the cleanup script:**

- Run detekt again - it will auto-fix formatting issues (unused imports, blank lines, parameter formatting)
- Repeat until detekt passes
- Then proceed to Step 7.5

**Why this step matters:**

- Catches detekt violations before running expensive integration tests
- Prevents having to re-run long test suites due to simple detekt issues
- Ensures new files don't introduce new violations
- The cleanup script saves significant time vs. manual removal

## Step 7.5: Review and Minimize Test Setup

**After detekt passes, review @Before/@BeforeEach setup methods in each new test file:**

The extraction script copies ALL setup methods from the original class, but not all setup is needed in each new file.
Removing unnecessary setup improves test clarity and performance.

**Review each new test file:**

1. Open the new test file and locate @Before/@BeforeEach methods
2. Identify which setup is actually used by the tests in this specific file
3. Remove setup code that is not required by any test in the file
4. Re-run tests to verify they still pass after cleanup

**Strategy for identifying unused setup:**

- Look for setup that initializes data for tests not in this file
- Check if @Inject properties are actually used in the tests
- Consider running individual tests to see if they pass without certain setup

**Example:**

```kotlin
// Before: Copied from original file with 20 tests
@BeforeEach
fun setup() {
    setupOrderData()      // Used by these 3 tests ✓
    setupPaymentData()    // Not used by any tests here ✗
    setupShippingData()   // Not used by any tests here ✗
    setupNotifications()  // Not used by any tests here ✗
}

// After: Minimized for these 3 specific tests
@BeforeEach
fun setup() {
    setupOrderData()      // Only keep what's needed ✓
}
```

**Why this matters:**

- Reduces test execution time
- Makes tests easier to understand
- Prevents confusion about test dependencies
- Improves test maintainability

## Step 8: Run Tests

Run all new test classes together in a single command (much faster than running separately):

```bash
# For unit tests (src/test):
bazel test //project:test_target --test_filter='.*AuthorizationTest|.*ConversationAccessTest|.*MessageSendingTest'   # find the exact target via `bazel query //project/...`

# For integration tests (src/integrationTest):
bazel test //project:integration_test_target --test_filter='.*AuthorizationTest|.*ConversationAccessTest'   # find the exact target via `bazel query //project/...`
```

**Performance tip:** Running all test classes in a single `bazel test` invocation is much faster
than running them separately, as it avoids repeated Bazel analysis overhead.

**All tests must pass before proceeding.**

**Common issues:**

- Missing imports → The script should copy all imports automatically; if missing, report as a bug
- Missing helper methods → The script should find these automatically; if missing, report as a bug
- Missing setup → The script should copy `@BeforeEach` methods automatically; if missing, report as a bug
- Missing properties → The script should copy `@Inject` fields automatically; if missing, report as a bug

**If tests fail due to missing setup, this likely indicates an issue with the extraction script.**

## Step 9: Handle Original File

After all extracted tests pass, decide how to handle the original file based on whether it has shared helpers:

### Option A: Original file has ONLY internal file-level helpers (extension functions, helper classes)

If the original file contains `internal` file-level helpers that are shared across the new test files:

```bash
# Check if original file has internal helpers after the class definition
tail -20 path/to/LargeTestClass.kt

# If it only has helpers (no test methods left), rename it to reflect its new purpose
git mv path/to/LargeTestClass.kt path/to/LargeTestHelpers.kt

# Remove the test class, all of the tests have been extracted.
```

**Example:**

```bash
# Before: BrandDashboardApiTest.kt with tests + helpers
# After: BrandDashboardApiTestHelpers.kt with just the internal helpers

git mv BrandDashboardApiTest.kt BrandDashboardApiTestHelpers.kt
# Edit file to delete class: BrandDashboardApiTest. Only keep internal helpers.
```

### Option B: Original file has no shared helpers OR tests remaining

If all tests have been extracted AND there are no file-level helpers (or they were copied to new files):

```bash
# Delete the original large test class
git rm path/to/LargeTestClass.kt

# Keep the backup until PR is merged
# (in case you need to reference it)
```

## Step 10: Update Baseline

Remove the LargeClass violation from the baseline:

```bash
# Regenerate baseline (will remove fixed violations), then confirm Detekt is clean:
scripts/detekt/regenerate_baselines.py --scope //path/to/project/... --rule LargeClass --bazel-arg=--config=remote_cache
bazel build //project/... --config=remote_cache
```

## Step 11: Clean Up Backup File

After all changes are verified and committed, delete the backup file:

```bash
# Delete the backup file created in Step 2
rm path/to/LargeTestClass.kt.backup
```

**Why wait until now?**

- Backup is needed for validation in Step 5
- Keep backup until PR is reviewed in case you need to reference the original
- Only delete after you're confident everything works correctly

## Test Class Checklist

Before considering the test split complete:

- [ ] Analyzed test class (counted lines/tests)
- [ ] Created backup file (.backup)
- [ ] Grouped tests by logical functionality
- [ ] Extracted tests using extract_tests.py script
- [ ] **Ran validation script (MUST PASS)**
- [ ] **Compiled new test files (MUST PASS)**
- [ ] **Verified @MiskTestModule annotation on module property**
- [ ] Ran detekt on project (must pass)
- [ ] **Reviewed and minimized @Before/@BeforeEach setup**
- [ ] **Verified helper functions are placed after @Test methods**
- [ ] Ran each new test class (all must pass)
- [ ] Handled original file appropriately:
  - Renamed to \*Helpers.kt if it has internal file-level helpers, OR
  - Deleted if no helpers remain, OR
  - Kept if tests still remain
- [ ] Updated/removed baseline
- [ ] All new files are under 1000 lines
- [ ] Committed with clear message

## Common Test Patterns

### Pattern 1: By Feature

```text
OrderServiceTest.kt (1500 lines) →
├─ OrderCreationTest.kt (400 lines)
├─ OrderValidationTest.kt (300 lines)
├─ OrderPaymentTest.kt (400 lines)
└─ OrderFulfillmentTest.kt (400 lines)
```

### Pattern 2: By User Type

```text
MessengerActionsTest.kt (1800 lines) →
├─ BrandMessengerActionsTest.kt (600 lines)
├─ RetailerMessengerActionsTest.kt (600 lines)
└─ AdminMessengerActionsTest.kt (600 lines)
```

### Pattern 3: By API Endpoint

```text
OrderApiTest.kt (1200 lines) →
├─ OrderCreationApiTest.kt (300 lines) - POST /orders
├─ OrderRetrievalApiTest.kt (300 lines) - GET /orders
├─ OrderUpdateApiTest.kt (300 lines) - PUT /orders
└─ OrderDeletionApiTest.kt (300 lines) - DELETE /orders
```

## Handling Shared Test Fixtures

### Option 1: Test Fixtures Object (Preferred)

```kotlin
// OrderTestFixtures.kt
internal object OrderTestFixtures {
    fun createTestOrder(): Order = Order(...)
    fun createTestRetailer(): Retailer = Retailer(...)
}

// Use in multiple test classes
class OrderCreationTest {
    @Test
    fun `test order creation`() {
        val order = OrderTestFixtures.createTestOrder()
        // ...
    }
}
```

### Option 2: Base Test Class

```kotlin
// BaseOrderTest.kt
internal abstract class BaseOrderTest {
    @Inject protected lateinit var orderRepository: OrderRepository

    protected fun createTestOrder() = Order(...)
}

// Extend in test classes
class OrderCreationTest : BaseOrderTest() {
    @Test
    fun `test order creation`() {
        val order = createTestOrder()
        // ...
    }
}
```

### Option 3: Copy Setup to Each Class

- Simple and explicit
- Some duplication but clear
- Good for minimal shared setup

## Validation is Critical for Test Classes

**Why validation matters for tests:**

- Easy to accidentally skip a test when copying
- Easy to accidentally modify test content
- Tests are our safety net - losing tests is dangerous
- Test names with backticks are prone to copy/paste errors

**Always use the validation script:**

```bash
python3 .claude/skills/fix-detekt/rules/LargeClass/scripts/validate_test_split.py \
    OriginalTest.kt.backup \
    NewTest1.kt \
    NewTest2.kt \
    NewTest3.kt
```

If validation fails, **fix the issues** before proceeding:

- Missing tests: Copy them to appropriate new file
- Modified tests: Restore original content (unless intentional)

## Remember

- Utilize the `/kotlin-review` skill to review changes
- Tests are your safety net - keep them passing
- Small, focused test classes are easier to understand and maintain
- Each test class should test one cohesive feature or functionality
