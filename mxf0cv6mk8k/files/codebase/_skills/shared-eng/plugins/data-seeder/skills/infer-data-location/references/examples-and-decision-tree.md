# Infer Data Location — Examples and Decision Tree

## Decision Tree

```text
Start with prompt
    ↓
Does the prompt ask for mutually exclusive single environments
("sandbox only" AND "prerelease only")?
    YES → needs_user_confirmation = true; do not pick a location
    NO → Continue
    ↓
Does the prompt name exactly one of prerelease or sandbox
(not also "common" / "shared" / "both environments")?
    prerelease → location = prerelease
    sandbox → location = sandbox
    NO → Continue
    ↓
Does prompt mention "common", "shared", "both environments", or "prerelease and sandbox"?
    YES → location = common
    NO → Continue
    ↓
Is use_case in ["customer-support", "fulfilled-by-faire"]?
    YES → location = prerelease
    NO → Continue
    ↓
Is use_case in ["admin", "faire-plus"]?
    YES → location = sandbox
    NO → Continue
    ↓
Is use_case in ["e2e", "android", "pos"]?
    YES → location = prerelease unless the user asks for both environments
    NO → Continue
    ↓
use_case unrecognised or absent → location = prerelease
```

## Examples

### E2E Testing → prerelease (default)

**Input:** `"Create 2 US retailers with NET60 for e2e testing"`

**Output:**

```json
{
  "location": "prerelease",
  "directory": "data/prerelease/e2e/",
  "reasoning": "No environment was specified, so use the default prerelease target.",
  "runs_on": ["prerelease"],
  "needs_user_confirmation": false
}
```

### Generic request with no use_case → prerelease/e2e (default)

**Input:** `"Create test retailer"`

**Output:**

```json
{
  "location": "prerelease",
  "directory": "data/prerelease/e2e/",
  "reasoning": "No environment or use_case was specified; defaulting to prerelease/e2e.",
  "runs_on": ["prerelease"],
  "needs_user_confirmation": false
}
```

### Explicit prerelease admin request → prerelease

**Input:** `"Create admin data in prerelease"`

**Output:**

```json
{
  "location": "prerelease",
  "directory": "data/prerelease/admin/",
  "reasoning": "The user explicitly requested prerelease, so environment wins over the admin sandbox default.",
  "runs_on": ["prerelease"],
  "needs_user_confirmation": false
}
```

### Customer Support → prerelease (auto-inferred)

**Input:** `"Create customer support test data for customer support tools"`

**Output:**

```json
{
  "location": "prerelease",
  "directory": "data/prerelease/customer-support/",
  "reasoning": "Customer support testing is prerelease-specific.",
  "runs_on": ["prerelease"],
  "needs_user_confirmation": false
}
```

### Admin User → sandbox

**Input:** `"Create admin user account for sandbox testing"`

**Output:**

```json
{
  "location": "sandbox",
  "directory": "data/sandbox/admin/",
  "reasoning": "Admin user creation is sandbox-specific.",
  "runs_on": ["sandbox"],
  "needs_user_confirmation": false
}
```

### Android Testing → prerelease by default

**Input:** `"Android test data - 2 brands with products"`

**Output:**

```json
{
  "location": "prerelease",
  "directory": "data/prerelease/android/",
  "reasoning": "No environment was specified, so use the default prerelease target.",
  "runs_on": ["prerelease"],
  "needs_user_confirmation": false
}
```

### Explicit prerelease override

**Input:** `"Create e2e data for prerelease only"`

**Output:**

```json
{
  "location": "prerelease",
  "directory": "data/prerelease/e2e/",
  "reasoning": "User explicitly requested prerelease-only.",
  "runs_on": ["prerelease"],
  "needs_user_confirmation": false
}
```

### Faire Plus → sandbox

**Input:** `"Create Faire Plus test retailer"`

**Output:**

```json
{
  "location": "sandbox",
  "directory": "data/sandbox/faire-plus/",
  "reasoning": "Faire Plus use case maps to sandbox by default.",
  "runs_on": ["sandbox"],
  "needs_user_confirmation": false
}
```

### Faire Plus with explicit prerelease override

**Input:** `"Create Faire Plus test retailer for prerelease"`

**Output:**

```json
{
  "location": "prerelease",
  "directory": "data/prerelease/faire-plus/",
  "reasoning": "The user explicitly requested prerelease, so environment wins over the Faire Plus sandbox default.",
  "runs_on": ["prerelease"],
  "needs_user_confirmation": false
}
```

### FBF Testing → prerelease

**Input:** `"Fulfilled by Faire brand for testing"`

**Output:**

```json
{
  "location": "prerelease",
  "directory": "data/prerelease/fulfilled-by-faire/",
  "reasoning": "FBF features roll out to prerelease first.",
  "runs_on": ["prerelease"],
  "needs_user_confirmation": false
}
```
