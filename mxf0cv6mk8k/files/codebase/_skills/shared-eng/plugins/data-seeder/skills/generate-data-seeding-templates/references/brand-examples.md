# Generate Brand Template — Examples

## Example 1: User provides brand name

**Input:**

```json
{ "brand_name": "Jade's Jewelry", "locale": "USA/ENG" }
```

**Process:**

1. Extract the brand schema from `templateSchemas.brandTemplate` in `$CAPABILITIES_FILE`
2. Fill required fields from that schema
3. Update:
   - `tokenAlias`: "jadesjewelry" (after grep check)
   - `info.brand_name`: "Jade's Jewelry"
   - `info.contact_name`: "Samantha Lee"
   - `info.description`: "Handcrafted artisan jewelry"
   - `info.based_in_state`: "NY", `info.based_in_city`: "Brooklyn"
   - `info.primary_category`: "JEWELRY"
   - `user.first_name`: "Samantha", `user.last_name`: "Lee"
   - `user.email_address`: `"jades-jewelry@example.com"`
4. Keep required schema defaults that the request does not override.

**Output:** `data/common/e2e/generate-data/templates/brand/brand_1.json`

---

## Example 2: Generate everything from locale only

**Input:**

```json
{
  "locale": "CAN/ENG",
  "output_path": "data/sandbox/android/generate-data/templates/brand/brand_2.json"
}
```

**Process:**

1. Extract the brand schema from `templateSchemas.brandTemplate` in `$CAPABILITIES_FILE`
2. Generate brand name: "Mountain View Pottery"
3. Generate tokenAlias: "mountainviewpottery"
4. Generate contact name: "Jennifer Wu"
5. Update:
   - `tokenAlias`: "mountainviewpottery"
   - `info.brand_name`: "Mountain View Pottery"
   - `info.contact_name`: "Jennifer Wu"
   - `info.description`: "Handmade ceramic pottery and home decor"
   - `info.based_in_country`: "CAN", `info.based_in_state`: "BC", `info.based_in_city`: "Vancouver"
   - `info.first_order_minimum_amount.currency`: "CAD"
   - `info.reorder_minimum_amount.currency`: "CAD"
   - `user.first_name`: "Jennifer", `user.last_name`: "Wu"
   - `user.email_address`: `"mountain-view-pottery@example.com"`
   - `user.locale_key.country`: "CAN"
6. Keep required schema defaults that the request does not override

**Output:** `data/sandbox/android/generate-data/templates/brand/brand_2.json`

---

## Example 3: Caller passes an invalid `tokenAlias` (sanitize-or-reject)

**Input:**

```json
{ "brand_name": "Pre-Referral Test Brand", "tokenAlias": "PR_61711_BRAND_PRE" }
```

**Process:**

1. Detect that `tokenAlias` fails the backend constraint `^[a-z0-9]{2,50}$` (uppercase + underscores). The backend reuses `tokenAlias` as the brand's URL slug ("link") via `getBrandLinkForCreation`; writing this value would surface the opaque `400 — "The link must be letters (all lowercase) and digits only."`.
2. Run the sanitizer:

   ```bash
   $ "[data-seeding skill folder]/scripts/sanitize-token-alias.sh" "PR_61711_BRAND_PRE"
   INFO=sanitized_token_alias input="PR_61711_BRAND_PRE" output="pr61711brandpre"
   pr61711brandpre
   ```

3. Behavior depends on whether the caller required this exact alias:
   - **Inferred / auto-derived alias:** rewrite to `pr61711brandpre`, log the input/output pair so the user sees why, and proceed.
   - **Caller-required exact alias (e.g. parsed via `parse-request` with explicit quotes):** raise a pre-flight error instead of silently rewriting — `ERROR: tokenAlias "PR_61711_BRAND_PRE" cannot be used. tokenAlias is reused as the brand's URL slug ("link") and must match ^[a-z0-9]{2,50}$. Try "pr61711brandpre" (auto-sanitized) or pick another all-lowercase alphanumeric alias.`

4. After the value is valid, run the uniqueness grep (`grep -r '"tokenAlias"' data/`) and continue with Step 4.

**Output (sanitize path):** `tokenAlias = pr61711brandpre`, written to `data/common/e2e/generate-data/templates/brand/brand_3.json`.
