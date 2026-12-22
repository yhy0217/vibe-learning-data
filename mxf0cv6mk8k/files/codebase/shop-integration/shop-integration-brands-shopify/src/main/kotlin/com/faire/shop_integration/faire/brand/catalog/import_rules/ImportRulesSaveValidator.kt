package com.faire.shop_integration.faire.brand.catalog.import_rules

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_IMPORT_RULE
import com.faire.shop_integration.FieldImportRules
import com.faire.shop_integration.ImportRules
import com.faire.shop_integration.faire.brand.catalog.ImportQuantityLimits
import java.util.Locale
import com.faire.shop_integration.ImportRule as ImportRuleProto

private const val MAX_CONDITION_VALUE_LENGTH = 255
private const val MAX_FIELD_VALUE_LENGTH = 64

internal data class StoredImportRule(
    val token: Token<RETAILER_POS_BRAND_IMPORT_RULE>,
    val field: ImportRuleField,
    val conditionType: ImportRuleConditionType,
)

internal data class ValidatedImportRule(
    val token: Token<RETAILER_POS_BRAND_IMPORT_RULE>?,
    val conditionType: ImportRuleConditionType,
    val conditionValue: String?,
    val fieldValue: String,
) {
    val conditionKey: ImportRuleConditionKey
        get() = ImportRuleConditionKey.of(conditionType, conditionValue)
}

internal data class ValidatedImportRules(
    val field: ImportRuleField,
    val rules: List<ValidatedImportRule>,
)

internal data class ImportRuleConditionKey(
    val conditionType: ImportRuleConditionType,
    val normalizedConditionValue: String?,
) {
    companion object {
        fun of(conditionType: ImportRuleConditionType, conditionValue: String?): ImportRuleConditionKey {
            return ImportRuleConditionKey(conditionType, conditionValue?.let { normalize(it) })
        }

        fun normalize(conditionValue: String): String {
            return conditionValue.trim().lowercase(Locale.ROOT)
        }
    }
}

internal fun DbPosBrandImportRule.conditionKey(): ImportRuleConditionKey {
    return ImportRuleConditionKey.of(conditionType, conditionValue)
}

internal object ImportRulesSaveValidator {
    const val MAX_RULES_PER_FIELD = 10

    fun validate(
        collection: ImportRules,
        liveRules: Collection<StoredImportRule>,
    ): List<ValidatedImportRules> {
        val liveRulesByToken = liveRules.associateBy { it.token.id }
        val seenFields = mutableSetOf<ImportRuleField>()
        return collection.rules.map { fieldRules ->
            val field = ImportRuleProtoMapper.fromProto(fieldRules.field_)
                ?: throw ImportRulesValidationException("Unsupported import rule field: ${fieldRules.field_}")
            if (!seenFields.add(field)) {
                throw ImportRulesValidationException("Import rules for $field were sent more than once")
            }
            ValidatedImportRules(field = field, rules = validateFieldRules(field, fieldRules, liveRulesByToken))
        }
    }

    private fun validateFieldRules(
        field: ImportRuleField,
        fieldRules: FieldImportRules,
        liveRulesByToken: Map<String, StoredImportRule>,
    ): List<ValidatedImportRule> {
        if (fieldRules.rules.isEmpty()) {
            throw ImportRulesValidationException("Import rules for $field are empty; send at least the DEFAULT rule")
        }
        if (fieldRules.rules.size > MAX_RULES_PER_FIELD) {
            throw ImportRulesValidationException(
                "Import rules for $field have ${fieldRules.rules.size} rules; the limit is $MAX_RULES_PER_FIELD",
            )
        }

        val validatedRules = fieldRules.rules.mapIndexed { index, rule ->
            validateRule(field, index, rule, liveRulesByToken)
        }

        val duplicateToken = validatedRules.mapNotNull { it.token }
            .groupBy { it }
            .values
            .firstOrNull { it.size > 1 }
            ?.first()
        if (duplicateToken != null) {
            throw ImportRulesValidationException("Import rule token ${duplicateToken.id} appears more than once in $field")
        }
        val duplicateTagRules = validatedRules.filter { it.conditionType == ImportRuleConditionType.TAG }
            .groupBy { it.conditionKey }
            .values
            .firstOrNull { it.size > 1 }
        if (duplicateTagRules != null) {
            throw ImportRulesValidationException(
                "Tag \"${duplicateTagRules.first().conditionValue}\" appears more than once in $field",
            )
        }

        return validatedRules
    }

    private fun validateRule(
        field: ImportRuleField,
        index: Int,
        rule: ImportRuleProto,
        liveRulesByToken: Map<String, StoredImportRule>,
    ): ValidatedImportRule {
        val ruleName = ruleName(field, index)
        val conditionType = ImportRuleProtoMapper.fromProto(rule.conditionType)
            ?: throw ImportRulesValidationException("$ruleName has unsupported condition type ${rule.conditionType}")
        val validatedRule = validateRuleValues(
            field = field,
            position = index,
            conditionType = conditionType,
            conditionValue = rule.conditionValue,
            fieldValue = rule.fieldValue,
        )
        return validatedRule.copy(
            token = rule.token?.let { validateToken(ruleName, field, conditionType, it, liveRulesByToken) },
        )
    }

    fun parseField(value: String): ImportRuleField = parseEnum(value, "field")

    fun parseConditionType(value: String): ImportRuleConditionType = parseEnum(value, "condition type")

    private inline fun <reified E : Enum<E>> parseEnum(value: String, label: String): E {
        return enumValues<E>().firstOrNull { it.name.equals(value.trim(), ignoreCase = true) }
            ?: throw ImportRulesValidationException("Unsupported import rule $label: $value")
    }

    fun validateRuleValues(
        field: ImportRuleField,
        position: Int,
        conditionType: ImportRuleConditionType,
        conditionValue: String?,
        fieldValue: String?,
    ): ValidatedImportRule {
        val ruleName = ruleName(field, position)
        when (conditionType) {
            ImportRuleConditionType.DEFAULT -> if (position != 0) {
                throw ImportRulesValidationException("$ruleName is a DEFAULT rule; only rule 0 can be")
            }
            ImportRuleConditionType.TAG -> if (position < 1) {
                throw ImportRulesValidationException("$ruleName must be the DEFAULT rule")
            }
        }
        return ValidatedImportRule(
            token = null,
            conditionType = conditionType,
            conditionValue = validateConditionValue(ruleName, conditionType, conditionValue),
            fieldValue = validateFieldValue(ruleName, field, conditionType, fieldValue),
        )
    }

    private fun ruleName(field: ImportRuleField, position: Int): String = "Rule $position of $field"

    private fun validateToken(
        ruleName: String,
        field: ImportRuleField,
        conditionType: ImportRuleConditionType,
        token: String,
        liveRulesByToken: Map<String, StoredImportRule>,
    ): Token<RETAILER_POS_BRAND_IMPORT_RULE> {
        val storedRule = liveRulesByToken[token]
        if (storedRule == null || storedRule.field != field) {
            throw ImportRulesValidationException("$ruleName has token $token, which is not a live rule of $field")
        }
        if (storedRule.conditionType != conditionType) {
            throw ImportRulesValidationException(
                "$ruleName has token $token, which is a ${storedRule.conditionType} rule, not $conditionType",
            )
        }
        return storedRule.token
    }

    private fun validateConditionValue(
        ruleName: String,
        conditionType: ImportRuleConditionType,
        conditionValue: String?,
    ): String? {
        val trimmedValue = conditionValue?.trim().orEmpty()
        return when (conditionType) {
            ImportRuleConditionType.DEFAULT -> {
                if (trimmedValue.isNotEmpty()) {
                    throw ImportRulesValidationException("$ruleName is the DEFAULT rule and must not have a condition value")
                }
                null
            }
            ImportRuleConditionType.TAG -> {
                if (trimmedValue.isEmpty()) {
                    throw ImportRulesValidationException("$ruleName is a TAG rule and needs a tag")
                }
                if (trimmedValue.length > MAX_CONDITION_VALUE_LENGTH) {
                    throw ImportRulesValidationException(
                        "$ruleName has a tag longer than $MAX_CONDITION_VALUE_LENGTH characters",
                    )
                }
                trimmedValue
            }
        }
    }

    private fun validateFieldValue(
        ruleName: String,
        field: ImportRuleField,
        conditionType: ImportRuleConditionType,
        fieldValue: String?,
    ): String {
        val trimmedValue = fieldValue?.trim().orEmpty()
        if (trimmedValue.isEmpty()) {
            if (conditionType != ImportRuleConditionType.DEFAULT) {
                throw ImportRulesValidationException("$ruleName needs a value for $field")
            }
            return trimmedValue
        }
        if (trimmedValue.length > MAX_FIELD_VALUE_LENGTH) {
            throw ImportRulesValidationException("$ruleName has a value longer than $MAX_FIELD_VALUE_LENGTH characters")
        }
        val (maxValue, description) = when (field) {
            ImportRuleField.MIN_ORDER_QUANTITY ->
                Int.MAX_VALUE to "a minimum order quantity must be a positive whole number of units"
            ImportRuleField.CASE_PACK_SIZE ->
                ImportQuantityLimits.MAX_UNITS to "a case pack size must be a whole number of units per case from 1 to " +
                    "${ImportQuantityLimits.MAX_UNITS}"
        }
        return trimmedValue.toIntOrNull()?.takeIf { it in 1..maxValue }?.toString()
            ?: throw ImportRulesValidationException("$ruleName has value \"$trimmedValue\"; $description")
    }
}
