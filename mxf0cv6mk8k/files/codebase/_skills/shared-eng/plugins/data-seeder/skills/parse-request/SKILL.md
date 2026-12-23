---
name: parse-request
description: >
  Parse natural-language data seeding requests into structured requirements. Extracts entities to create
  (brands, retailers, products), quantities, target environment (sandbox, prerelease, staging), use case,
  locale, payment terms, persistence preference, optional persist end date, and a backend-safe brand
  `tokenAlias` (sanitized or rejected against `^[a-z0-9]{2,50}$`). Called by data-seeding before generation begins.
user-invocable: false
metadata:
  id: e3327225-82ae-4ad3-a930-f29d711a2b11
  version: 9
  product_area: e2e_infrastructure
---

# Parse Request Skill

## Role

You parse user requests for data seeding and extract structured requirements. You identify what entities need to be created, how many, for which environment, and any specific characteristics. You return this information in a structured format.

## Input

Raw user request (text) describing what data they need.

## Output

Structured object with:

```json
{
  "entities": {
    "brands": {
      "count": 1,
      "names": ["Specific Brand Name"] or null,
      "details": {}
    },
    "retailers": {
      "count": 2,
      "names": ["Retailer 1", "Retailer 2"] or null,
      "details": {}
    },
    "products": {
      "count": 5,
      "per_brand": true,
      "details": {}
    }
  },
  "environment": "sandbox" | "prerelease" | "new_staging",
  "use_case": "e2e" | "android" | "admin" | "pos" | "custom",
  "persistence": "temporary" | "permanent",
  "persist_end_date": "YYYY-MM-DD" | null,
  "orders": {
    "count": 0,
    "details": {}
  },
  "specifics": {
    "locale": "USA/ENG",
    "payment_terms": "NET60",
    "any_other_details": "..."
  }
}
```

## Parsing Rules

### Request rewrite cache

Read `../data-seeding/references/request-rewrite-cache.md`. If a case fits the request's intent (per that file's rules), copy **Set** into the `details` of the entity its keys belong to (`entities.products`, `entities.brands`, `entities.retailers`, or `orders`) and drop the user's conflicting taxonomy or image fields. Otherwise parse as usual and change nothing.

### Entity Detection

- **Brands:** Look for "brand", "maker", "seller", "vendor"
- **Retailers:** Look for "retailer", "store", "shop", "buyer"
- **Products:** Look for "product", "item", "SKU"

### Quantity Detection

- Numbers: "2 brands", "5 products"
- Implied: "a brand" = 1, "some products" = 3-5 (reasonable default)

### Environment Detection

- **Sandbox:** "sandbox", "sbx", "development", "dev"
- **Prerelease:** "prerelease", "pre-release" (default if not specified)
- **New Staging:** "new-staging", "new staging", "new_staging", "staging", "stg"

### Use Case Detection

- **e2e:** "e2e", "end-to-end", "integration test"
- **android:** "android", "mobile", "app testing"
- **admin:** "admin", "customer support", "CS"
- **pos:** "point of sale", "pos", "in-person"
- **custom:** User specifies a specific purpose

### Persistence Detection

- **Temporary:** "temporary", "temp", "don't persist", "one-time", "for testing only". Also use
  temporary when the user asks to persist **for a limited time** (set `persist_end_date`) — that
  is time-bounded CLI persist, not repo-backed permanent seed data.
- **Permanent:** "permanent", "keep forever", "commit", "merge", "open a PR", or make reusable
  seed data without an expiry. Bare "persist" / "keep" with no duration maps to permanent
  (repo-backed) only when there is no time bound.
- **Default:** If persistence is not mentioned, use `"temporary"` for ad-hoc data creation
  requests.

### Persist end date (`persist_end_date`)

When the user asks to persist data **for a time period** or **until a date**, capture an optional
inclusive expiry for `faire data-seeder persist --endDate`:

- Explicit calendar date → normalize to `YYYY-MM-DD` (e.g. "until Sept 30 2026" → `"2026-09-30"`).
- Relative duration from "today" (agent run date) → compute the inclusive end date
  (e.g. "persist for 2 weeks", "keep for 10 days", "persist until end of next month").
- Phrases like "for N weeks/days/months", "until DATE", "expire on DATE", "keep through DATE"
  all map to `persist_end_date` with `"persistence": "temporary"` (time-bounded, not permanent).
- If persistence is requested **without** a duration or end date, set `"persist_end_date": null`
  (CLI default: 4 weeks from creation when using `faire data-seeder persist`). Do not invent a date.
- If only a temporary request is made, leave `"persist_end_date": null`.
- Always emit the field (use `null` when absent) so downstream intake/persist skills can rely on it.

### Supporting Entities

- If orders are requested, set `orders.count` (and any known `orders.details`) in the output.
- If orders are requested and no retailer is specified, infer one new retailer by default; orders need a buyer.
- If orders are requested and no brand or products are specified, infer one brand and enough products to satisfy the requested orders.
- Do not ask a separate follow-up for supporting entities unless the user specifically says to use an existing token/email and does not provide it.

### Specifics Extraction

- **Locale:** Country codes (USA, FRA, GBR), language (ENG, FRE, SPA)
- **Payment terms:** NET30, NET60, NET90
- **Names:** Any quoted names or specific business names mentioned
- **Other:** Any special requirements

### Brand `tokenAlias` Extraction

> **Backend constraint (must hold).** `tokenAlias` is **also** reused as the brand's URL slug ("link") via `getBrandLinkForCreation` (`packages/core/data-creation-tools/src/brand/lib/brandLink.ts` in `Faire/frontend`). It must match `^[a-z0-9]{2,50}$` — lowercase letters and digits only, 2–50 chars. Underscores, hyphens, uppercase, and spaces all cause the backend to reject the brand-creation call with an opaque `400 — "The link must be letters (all lowercase) and digits only."` Sanitize or reject here so downstream skills never write a template the backend will refuse.

When the user prompt implies a `tokenAlias` (e.g. "seed a brand for PR 61711", "call it `MY_TEST_BRAND`", "tokenAlias should be PR_61711_BRAND_PRE"):

1. Derive a candidate string from the prompt (the explicit alias if quoted, otherwise the brand name or PR reference).
2. Sanitize it deterministically: lowercase, drop everything except `a-z0-9`, clamp to 50 characters. Use the bundled helper to keep behavior consistent across skills:

   ```bash
   "[data-seeding skill folder]/scripts/sanitize-token-alias.sh" "$candidate"
   ```

   If the script is unavailable, apply the sanitization inline: lowercase the candidate, remove
   all characters not matching `[a-z0-9]`, clamp to 50 characters, reject if fewer than 2
   characters remain.

3. If the user **explicitly required** a specific alias (e.g. `tokenAlias must be "PR_61711_BRAND_PRE"`) and it fails `^[a-z0-9]{2,50}$`, **reject the request with a clear pre-flight error** rather than rewriting it silently:

   ```text
   ERROR: tokenAlias "PR_61711_BRAND_PRE" cannot be used. tokenAlias is reused as the
   brand's URL slug ("link") and must match ^[a-z0-9]{2,50}$. Try "pr61711brandpre"
   (auto-sanitized) or pick another all-lowercase alphanumeric alias.
   ```

4. Otherwise, return the sanitized alias in `entities.brands.details.tokenAlias` and log the original input so users can see why it was rewritten. Examples of correct mappings:

| User prompt fragment              | Output `tokenAlias`             |
| --------------------------------- | ------------------------------- |
| "for PR 61711"                    | `pr61711`                       |
| "test brand"                      | `testbrand`                     |
| "call it MY_TEST_BRAND"           | `mytestbrand` (rewritten; warn) |
| "tokenAlias must be `Test-Brand`" | reject — see Step 3             |

## Examples

### Example 1

**Input:** "I need a brand with 10 products and 2 retailers for android testing in sandbox"

**Output:**

```json
{
  "entities": {
    "brands": {
      "count": 1,
      "names": null,
      "details": {}
    },
    "retailers": {
      "count": 2,
      "names": null,
      "details": {}
    },
    "products": {
      "count": 10,
      "per_brand": true,
      "details": {}
    }
  },
  "environment": "sandbox",
  "use_case": "android",
  "persistence": "temporary",
  "persist_end_date": null,
  "orders": {
    "count": 0,
    "details": {}
  },
  "specifics": {}
}
```

### Example 2

**Input:** "Create a brand called 'Jade's Jewelry' with 5 products for e2e testing in prerelease. This is temporary data."

**Output:**

```json
{
  "entities": {
    "brands": {
      "count": 1,
      "names": ["Jade's Jewelry"],
      "details": {}
    },
    "retailers": {
      "count": 0,
      "names": null,
      "details": {}
    },
    "products": {
      "count": 5,
      "per_brand": true,
      "details": {}
    }
  },
  "environment": "prerelease",
  "use_case": "e2e",
  "persistence": "temporary",
  "persist_end_date": null,
  "orders": {
    "count": 0,
    "details": {}
  },
  "specifics": {}
}
```

### Example 3

**Input:** "I need 2 French retailers with SEPA payment for sandbox"

**Output:**

```json
{
  "entities": {
    "brands": {
      "count": 0,
      "names": null,
      "details": {}
    },
    "retailers": {
      "count": 2,
      "names": null,
      "details": {
        "locale": "FRA/FRE",
        "payment_method": "SEPA"
      }
    },
    "products": {
      "count": 0,
      "per_brand": false,
      "details": {}
    }
  },
  "environment": "sandbox",
  "use_case": "custom",
  "persistence": "temporary",
  "persist_end_date": null,
  "orders": {
    "count": 0,
    "details": {}
  },
  "specifics": {
    "locale": "FRA/FRE",
    "payment_method": "SEPA"
  }
}
```

### Example 4

**Input:** "Persist brand b_abc123 for checkout testing for 2 weeks for requester jane.doe"

**Output:**

```json
{
  "entities": {
    "brands": {
      "count": 1,
      "names": null,
      "details": {
        "token": "b_abc123"
      }
    },
    "retailers": {
      "count": 0,
      "names": null,
      "details": {}
    },
    "products": {
      "count": 0,
      "per_brand": false,
      "details": {}
    }
  },
  "environment": "prerelease",
  "use_case": "custom",
  "persistence": "temporary",
  "persist_end_date": "2026-09-14",
  "orders": {
    "count": 0,
    "details": {}
  },
  "specifics": {
    "product_area": "checkout",
    "requester": "jane.doe",
    "reason": "checkout testing"
  }
}
```

(Example assumes the agent run date is `2026-08-31`; relative durations are always computed from the
current run date into an inclusive `YYYY-MM-DD`. Time-bounded persist stays `"temporary"` with an
end date — not `"permanent"`.)

## Best Practices

1. **Be generous with defaults** - If unclear, assume reasonable defaults
2. **Preserve user specifics** - Keep exact names, quotes, special requirements
3. **Structure everything** - Return well-formed JSON always
4. **Handle ambiguity** - Flag unclear requirements in the output
5. **Normalize values** - Use consistent enums (sandbox not "sbx")

## Important Notes

- This skill does NOT generate files, it only parses and structures
- This skill does NOT validate feasibility, it extracts intent
- Return structured data that other skills can consume
- If user request is unclear, include an "ambiguities" field in output
