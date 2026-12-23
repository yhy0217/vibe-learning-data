---
name: faire-skill-creator
description: "Use when creating or editing a skill in a Faire repo, including bumping metadata.version: sets the required frontmatter metadata.product_area, metadata.id and metadata.version."
metadata:
  product_area: AI_TOOLS
  default_install: true
  id: 8aebfd5a-0f43-444e-9f82-abde1adc5f19
  version: 6
---

# Faire skill metadata

Write the skill with the harness's own skill-authoring knowledge. This file only records Faire-required frontmatter. CI fails if any of these `metadata` fields are missing:

```yaml
---
name: my-skill
description: What this skill does.
metadata:
  product_area: AI_TOOLS
  id: 550e8400-e29b-41d4-a716-446655440000
  version: 1
---
```

- **`product_area`**: owning team's `ProductArea` enum value from `backend` `protos/protos-backend-logging/src/main/proto/faire/logging/product_area.proto`.
- **`id`**: UUID v4 generated once at creation. Never change it.
- **`version`**: integer starting at `1`. Bump when the skill's behavior changes.
