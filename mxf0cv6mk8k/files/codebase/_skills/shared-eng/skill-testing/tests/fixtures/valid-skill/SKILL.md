---
name: valid-skill
description: Demonstrate a fully valid skill that passes all lint checks.
metadata:
  product_area: "PLATFORM_PRODUCTIVITY"
  id: "550e8400-e29b-41d4-a716-446655440000"
  version: 1
---

# Valid Test Skill

This skill is used for testing the lint verifier.

## Usage

Use this fixture when testing that valid skills pass lint checks.

## Examples

```typescript
const result = validateSkill(skill);
expect(result.passed).toBe(true);
```
