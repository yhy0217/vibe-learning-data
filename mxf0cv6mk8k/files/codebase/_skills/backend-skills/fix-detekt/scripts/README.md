# Detekt Baseline Helper Scripts

These scripts help analyze and work with detekt baseline files.

## Scripts

### analyze-baseline.sh

Analyzes a baseline file and shows violation counts by rule type.

**Usage:**

```bash
./scripts/analyze-baseline.sh backend/backend-orders/src/main/kotlin/detekt-baseline.xml
```

**Example output:**

```text
Analyzing baseline: backend/backend-orders/src/main/kotlin/detekt-baseline.xml

Violation counts by rule:
========================
15    LargeClass
12    LongMethod
8     ComplexMethod
5     DoNotUseDeprecatedProductArea
3     EntityClassMustHaveVersionOrBeImmutable

Total violations: 43
```

### find-violations.sh

Finds all files that have a specific violation type.

**Usage:**

```bash
./scripts/find-violations.sh backend/backend-orders/src/main/kotlin/detekt-baseline.xml LargeClass
```

**Example output:**

```text
Finding LargeClass violations in: backend/backend-orders/src/main/kotlin/detekt-baseline.xml

- OrderService.kt
- PaymentProcessor.kt
- NotificationService.kt

Total LargeClass violations: 15
```

### validate_test_split.py

Validates that a large test class was correctly split into smaller test classes.
Ensures all `@Test` methods from the original are present in new classes with identical content.

**Usage:**

```bash
python3 ./scripts/validate_test_split.py <original-test-file> <new-test-files...>
```

**Example:**

```bash
# 1. Before splitting, create a backup of the original
cp OrderServiceTest.kt OrderServiceTest.kt.backup

# 2. Split the test class into smaller files:
#    - OrderCreationServiceTest.kt
#    - OrderValidationServiceTest.kt
#    - OrderPaymentServiceTest.kt

# 3. Validate the split
python3 ./scripts/validate_test_split.py OrderServiceTest.kt.backup \
    OrderCreationServiceTest.kt \
    OrderValidationServiceTest.kt \
    OrderPaymentServiceTest.kt
```

**Example output (success):**

```text
Analyzing test methods...

Extracting tests from original file: OrderServiceTest.kt.backup
Found 15 test methods in original file

Extracting tests from new files:
  - OrderCreationServiceTest.kt
  - OrderValidationServiceTest.kt
  - OrderPaymentServiceTest.kt
Found 15 test methods in new files

Test counts match! Comparing test content...

================================================
VALIDATION RESULTS
================================================

✓ Successfully matched: 15 tests

================================================
✓ VALIDATION PASSED

All test methods from the original file are present
in the new files with identical content.
```

**Example output (with issues):**

```text
================================================
VALIDATION RESULTS
================================================

✓ Successfully matched: 12 tests

✗ Missing tests: 2
  - 001_should_validate_payment_amount.txt
  - 008_should_handle_concurrent_orders.txt

⚠ Modified tests: 1
  (test exists but content differs)
  - 005_should_calculate_total_with_tax.txt

================================================
✗ VALIDATION FAILED

Recommendations:
  1. Locate missing tests in original file
  2. Copy them to appropriate new test file
  3. Re-run validation
  1. Review modified tests carefully
  2. Ensure changes are intentional
  3. If unintentional, restore original content
```

**What it validates:**

- All `@Test` methods from original are present in new files
- **All annotations** on test methods are included (`@RunJobs`, `@Disabled`, etc.)
- Test method content is identical (verbatim copy)
- Test count matches between original and new files
- Detects missing tests
- Detects modified tests (content differs)

**Annotation handling:**
The validator automatically captures ALL annotations preceding a test method, including:

- `@RunJobs` - For tests that run background jobs
- `@Disabled` - For temporarily disabled tests
- `@Tag` - For test categorization
- Any other custom annotations

Example:

```kotlin
@RunJobs
@Tag("slow")
@Test
fun `should process order`() { ... }
```

All three annotations will be validated.

**Best practices:**

1. **Always create a backup** of the original test file before splitting
2. **Run validation** after splitting to catch missing or modified tests
3. **Keep the backup** until validation passes and tests run successfully
4. **Use descriptive file names** for new test classes (matches logical grouping)

## Integration with Main Skill

These scripts can be used during Phase 1 (Understand the Violations) to quickly assess:

- Which rules are violated most frequently
- Which files need attention
- Prioritizing which violations to fix first

## Example Workflow

```bash
# 1. Find the baseline file
find backend/backend-orders -name "detekt-baseline.xml"

# 2. Analyze what's in it
.claude/skills/fix-detekt/scripts/analyze-baseline.sh backend/backend-orders/src/main/kotlin/detekt-baseline.xml

# 3. Focus on most common violation (e.g., LargeClass)
.claude/skills/fix-detekt/scripts/find-violations.sh backend/backend-orders/src/main/kotlin/detekt-baseline.xml LargeClass

# 4. Fix violations in those files
# ... use LargeClass.md guide ...

# 5. Confirm Detekt is clean after baseline edits
bazel build //backend/backend-orders/... --config=remote_cache

# 6. Compare - should see fewer violations
.claude/skills/fix-detekt/scripts/analyze-baseline.sh backend/backend-orders/src/main/kotlin/detekt-baseline.xml
```
