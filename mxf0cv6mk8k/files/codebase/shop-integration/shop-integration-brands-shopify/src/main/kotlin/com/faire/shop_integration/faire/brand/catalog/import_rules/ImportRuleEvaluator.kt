package com.faire.shop_integration.faire.brand.catalog.import_rules

import com.faire.common.mapNotNullToSet

internal data class ActiveImportRule(
    val conditionKey: ImportRuleConditionKey,
    val fieldValue: String,
)

internal data class ResolvedImportRules(
    val minOrderQuantity: Long?,
    val casePackSize: Long?,
) {
    companion object {
        val NONE = ResolvedImportRules(minOrderQuantity = null, casePackSize = null)
    }
}

internal object ImportRuleEvaluator {
    fun resolve(
        rulesByField: Map<ImportRuleField, List<ActiveImportRule>>,
        productTags: Collection<String>,
    ): ResolvedImportRules {
        val normalizedProductTags = productTags.mapNotNullToSet { tag ->
            ImportRuleConditionKey.normalize(tag).ifEmpty { null }
        }
        fun resolveField(field: ImportRuleField): Long? {
            return rulesByField[field]?.let { resolveQuantity(it, normalizedProductTags) }
        }
        return ResolvedImportRules(
            minOrderQuantity = resolveField(ImportRuleField.MIN_ORDER_QUANTITY),
            casePackSize = resolveField(ImportRuleField.CASE_PACK_SIZE),
        )
    }

    private fun resolveQuantity(rules: List<ActiveImportRule>, normalizedProductTags: Set<String>): Long? {
        return rules.asReversed().firstNotNullOfOrNull { rule ->
            when (rule.conditionKey.conditionType) {
                ImportRuleConditionType.TAG ->
                    rule.conditionKey.normalizedConditionValue
                        ?.takeIf { it in normalizedProductTags }
                        ?.let { parseQuantity(rule.fieldValue) }
                ImportRuleConditionType.DEFAULT -> null
            }
        } ?: rules
            .firstOrNull { it.conditionKey.conditionType == ImportRuleConditionType.DEFAULT }
            ?.let { parseQuantity(it.fieldValue) }
    }

    private fun parseQuantity(fieldValue: String): Long? {
        return fieldValue.trim().toLongOrNull()?.takeIf { it > 0 }
    }
}
