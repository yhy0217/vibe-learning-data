# Adding a field to import rules

A field is a Faire product attribute that brands can set per tag, like `MIN_ORDER_QUANTITY`. Adding one touches
the contract, validation, resolution and the create request. Storage needs no change.

## Checklist

1. **Proto.** Add a value to `ImportRuleField` in `brand_import_rules.proto` with the next free number. Never
   reuse or renumber an existing value. Document how its `fieldValue` string is parsed.
2. **Domain enum.** Add the same name to the Kotlin `ImportRuleField`. The name is stored as-is in
   `faire_field_name` (varchar 64), so it must stay stable once released.
3. **Mapper.** Map both directions in `ImportRuleProtoMapper`. Both `when`s are exhaustive, so the compiler
   points at them.
4. **Validation.** Add a branch to `ImportRulesSaveValidator.validateFieldValue`. It must reject anything the
   evaluator could not use, and return the canonical form that gets stored (MOQ stores `"6"`, not `" 06 "`).
   Values are capped at 64 characters. Decide whether an empty default is allowed. MOQ allows it to mean "use
   the case size".
5. **Read path.** Nothing to do. `ImportRulesService.loadCollection` iterates `ImportRuleField.entries`, so GET
   returns the new field with an empty default for brands that have no rules for it.
6. **Resolution.**
   - Add a nullable property to `ResolvedImportRules`.
   - Fill it in `ImportRuleEvaluator.resolve` from `rulesByField[NEW_FIELD]`, as the value Faire receives.
     Keep it null when no rule yields a value. The evaluator takes no product or brand context beyond what
     rules match on. Fallbacks belong to the converter.
   - Reuse the existing highest-position-first matching. Only the value parsing is per field.
   - Parse defensively. A value that fails to parse skips that rule and never throws, because stored rows may
     predate a validation change.
7. **Apply it.**
   - In `ShopifyToFaireProductConverter`, set the matching `CreateInternalProduct` property from the new
     property, and fall back to today's value when it is null.
   - `ImportRulesService.resolveActive` already returns every field. Call it once per product, and never call it
     once per field.
   - Set only the property the field owns. `CASE_PACK_SIZE` owns `unitMultiplier`; it already feeds starting
     inventory, MOQ rounding and the price divisor. A new field must never change case size, `unitMultiplier` or
     starting inventory as a side effect.
8. **Gate.** Add a brand-token feature toggle for the new field, and check it next to the MOQ toggle. Fields that
   ship together can share one toggle, as MOQ and case pack size share `ENABLE_BRAND_SHOPIFY_MOQ_IMPORT_261109`.
   Keep the create request byte-for-byte unchanged when it is off.
9. **Frontend.** The Shopify app editor must render the new field. Until it does, keep the toggle off in
   production.

## Tests

- `ImportRuleEvaluatorTest`: matching, default fallback, and malformed values for the new field. Also cover that
  the new field's property stays null when only MOQ rules exist, and the reverse.
- `ImportRulesSaveValidatorTest`: accepted and rejected values, and the stored canonical form.
- `ShopifyToFaireProductConverterTest`: toggle on with rules, toggle off, and no rules for the field.
- Extend the creation-path test in `CreateFaireBrandProductJobHandlerComponentTest` only if the field changes
  what Catalogs receives in a way the converter test cannot show.

## Pitfalls

- At most 10 rules per field. The limit is per field, not per brand.
- `findActiveByBrandLinkId` returns rules for every field, ordered by field name as a string and then position, so
  `CASE_PACK_SIZE` rows come before `MIN_ORDER_QUANTITY` rows. Nothing may depend on that order.
  `ImportRulesService.resolveActive` groups them by field. Never assume the list holds one field.
- Do not resolve a field in the callers (`BrandCatalogImportService`, `CreateFaireBrandProductJobHandler`,
  `ProductConversionSection`). The converter is the single hook, so the dry run matches real imports.
