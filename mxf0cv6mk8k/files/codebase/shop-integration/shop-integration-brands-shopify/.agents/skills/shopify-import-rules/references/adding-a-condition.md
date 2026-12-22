# Adding a condition type to import rules

A condition type decides whether a rule matches a Shopify product. Today there are two: `DEFAULT`, which always
applies at position 0, and `TAG`, which matches a product tag. A new type (for example a Shopify product type or
vendor) sits alongside TAG rules at positions 1..n. Every matching rule competes in one order: the highest
position wins, whatever its type.

Several code paths are written for TAG only. A new type must be handled in each of them. Otherwise its rules
are silently dropped or duplicated.

## Checklist

1. **Proto.** Add a value to `ImportRuleConditionType` in `brand_import_rules.proto` with the next free number.
   Say what `conditionValue` holds for it.
2. **Domain enum.** Add the same name to the Kotlin `ImportRuleConditionType`. It is stored in `condition_type`
   (varchar 32), so it needs no migration.
3. **Mapper.** Map both directions in `ImportRuleProtoMapper`.
4. **Validation** (`ImportRulesSaveValidator`):
   - `validateConditionValue` is exhaustive. Add a branch with the type's required value, length limit (255 at
     most, the column size) and trimming.
   - The index rules stay: DEFAULT only at index 0, and the new type only at 1..n.
   - Duplicate detection only checks TAG rules (`duplicateTagRules`). Extend it to the new type, keyed by
     `ImportRuleConditionKey`. A duplicate would otherwise reach the database and fail on the
     `unq_pos_brand_import_rules_condition` unique key as a 500, not a 400.
5. **Normalization.**
   - `ImportRuleConditionKey.of` (`trim().lowercase(Locale.ROOT)`) decides which saved rules are the same. The
     `condition_value` column is case-insensitive too.
   - `ImportRulesService.resolveActive` builds each rule's key once when it loads rules. The evaluator compares
     those keys with product data normalized by `ImportRuleConditionKey.normalize`. If the new type needs a
     different notion of equality, change it in the key, so both sides stay consistent.
6. **Save and read paths** (`ImportRulesService`):
   - `loadCollection` only returns DEFAULT and TAG rules (`filter { it.conditionType == TAG }`). Include the new
     type, or GET will hide saved rules and the next save will delete them.
   - In `saveField`, `finalTagKeys` drives conflict handling. Base it on every non-DEFAULT type.
   - `PosBrandImportRuleQueries.findDeletedTagRulesByConditionValues` revives soft-deleted rules for TAG only.
     Generalize it, or add a sibling query, so a re-added rule reuses its row instead of hitting the unique key.
7. **Evaluation** (`ImportRuleEvaluator`):
   - Add a branch to the exhaustive `when (rule.conditionType)` in `resolveQuantity`. Never add an `else`, so the
     compiler flags every future type.
   - The evaluator receives only `productTags` today. `ImportRulesService.resolveActive` extracts them from
     `DbPosProduct`. Extract the data the new type matches on in the same place, and pass it as a plain value.
     Grouping it with the tags into one small product-facts parameter keeps the signature stable for the next
     type.
   - Load that data only when it is needed: `resolveActive` already skips the work when the brand has no rules.
   - A rule with a missing or unusable condition value is skipped, never thrown.
8. **Frontend.** The Shopify app editor must create and show the new type. Its condition-value suggestions
   should come from the same product data the evaluator matches on.

## Tests

- `ImportRuleEvaluatorTest`: the new type matches, misses, and is ordered against TAG rules by position, both
  higher and lower. Cover malformed values.
- `ImportRulesSaveValidatorTest`: required value, length limit, duplicates of the new type, and rejection at
  index 0.
- `ImportRulesServiceTest`: save then GET round-trips the new type, and removing then re-adding a rule revives
  its row.
- `ShopifyToFaireProductConverterTest`: a product that matches only through the new type gets that rule's value.

## Pitfalls

- Matching data must come from what the pos product stores, not a live Shopify call. Conversion runs inside a
  read-only database session, once per created product.
- Filter product data the same way everywhere it is offered or matched. For tags that filter is
  `DbPosTag.TagType.PRODUCT_TAG`, which keeps Clover printer and revenue tags out.
