package com.faire.shop_integration.faire.brand.catalog.import_rules

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullAndEmptySource
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
internal class ImportRuleEvaluatorTest {
    @Test
    fun `the highest-position matching tag rule wins`() {
        val rules = listOf(
            defaultRule(fieldValue = "1"),
            tagRule(conditionValue = "gift", fieldValue = "2"),
            tagRule(conditionValue = "bulk", fieldValue = "3"),
            tagRule(conditionValue = "other", fieldValue = "4"),
        )

        val moq = resolve(rules, productTags = listOf("gift", "bulk"))

        assertThat(moq).isEqualTo(3L)
    }

    @Test
    fun `falls back to the default rule when no tag rule matches`() {
        val rules = listOf(
            defaultRule(fieldValue = "2"),
            tagRule(conditionValue = "bulk", fieldValue = "5"),
        )

        val moq = resolve(rules, productTags = listOf("gift"))

        assertThat(moq).isEqualTo(2L)
    }

    @Test
    fun `resolves no quantity when there is no default rule and no tag matches`() {
        val rules = listOf(tagRule(conditionValue = "bulk", fieldValue = "5"))

        val moq = resolve(rules, productTags = listOf("gift"))

        assertThat(moq).isNull()
    }

    @Test
    fun `matches tags case-insensitively and ignoring surrounding whitespace`() {
        val rules = listOf(
            defaultRule(fieldValue = "1"),
            tagRule(conditionValue = " Bulk Pack ", fieldValue = "4"),
        )

        val moq = resolve(rules, productTags = listOf("  bULK pACK"))

        assertThat(moq).isEqualTo(4L)
    }

    @Test
    fun `matches any one of the product's tags`() {
        val rules = listOf(
            defaultRule(fieldValue = "1"),
            tagRule(conditionValue = "bulk", fieldValue = "4"),
        )

        val moq = resolve(rules, productTags = listOf("summer", "gift", "bulk", "sale"))

        assertThat(moq).isEqualTo(4L)
    }

    @Test
    fun `a product with no tags uses the default rule`() {
        val rules = listOf(
            defaultRule(fieldValue = "2"),
            tagRule(conditionValue = "bulk", fieldValue = "4"),
        )

        val moq = resolve(rules, productTags = listOf())

        assertThat(moq).isEqualTo(2L)
    }

    @ParameterizedTest
    @ValueSource(strings = ["abc", "0", "-2", "1.5", ""])
    fun `skips a matching tag rule whose value is not a positive integer`(fieldValue: String) {
        val rules = listOf(
            defaultRule(fieldValue = "2"),
            tagRule(conditionValue = "gift", fieldValue = "3"),
            tagRule(conditionValue = "bulk", fieldValue = fieldValue),
        )

        val moq = resolve(rules, productTags = listOf("bulk", "gift"))

        assertThat(moq).isEqualTo(3L)
    }

    @Test
    fun `skips a tag rule with a null condition value`() {
        val rules = listOf(
            defaultRule(fieldValue = "2"),
            tagRule(conditionValue = null, fieldValue = "5"),
        )

        val moq = resolve(rules, productTags = listOf("bulk"))

        assertThat(moq).isEqualTo(2L)
    }

    @Test
    fun `a blank tag rule does not match a blank product tag`() {
        val rules = listOf(
            defaultRule(fieldValue = "2"),
            tagRule(conditionValue = "  ", fieldValue = "5"),
        )

        val moq = resolve(rules, productTags = listOf("", "   "))

        assertThat(moq).isEqualTo(2L)
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = ["abc", "0", "-1"])
    fun `an empty or malformed default resolves no quantity`(fieldValue: String?) {
        val rules = listOf(
            defaultRule(fieldValue = fieldValue),
            tagRule(conditionValue = "bulk", fieldValue = "5"),
        )

        val moq = resolve(rules, productTags = listOf("gift"))

        assertThat(moq).isNull()
    }

    @Test
    fun `leaves every field unresolved when the brand has no rules`() {
        val resolved = ImportRuleEvaluator.resolve(
            rulesByField = mapOf(),
            productTags = listOf("bulk"),
        )

        assertThat(resolved).isEqualTo(ResolvedImportRules.NONE)
    }

    @Test
    fun `resolves the case pack size from the highest-position matching tag rule`() {
        val resolved = ImportRuleEvaluator.resolve(
            rulesByField = mapOf(
                ImportRuleField.CASE_PACK_SIZE to listOf(
                    defaultRule(fieldValue = "2"),
                    tagRule(conditionValue = "gift", fieldValue = "6"),
                    tagRule(conditionValue = "bulk", fieldValue = "12"),
                ),
            ),
            productTags = listOf("gift", "bulk"),
        )

        assertThat(resolved.casePackSize).isEqualTo(12L)
    }

    @Test
    fun `falls back to the default case pack size when no tag rule matches`() {
        val resolved = ImportRuleEvaluator.resolve(
            rulesByField = mapOf(
                ImportRuleField.CASE_PACK_SIZE to listOf(
                    defaultRule(fieldValue = "4"),
                    tagRule(conditionValue = "bulk", fieldValue = "12"),
                ),
            ),
            productTags = listOf("gift"),
        )

        assertThat(resolved.casePackSize).isEqualTo(4L)
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = ["abc", "0", "-1", "1.5"])
    fun `an empty or malformed case pack size resolves no case pack`(fieldValue: String?) {
        val resolved = ImportRuleEvaluator.resolve(
            rulesByField = mapOf(
                ImportRuleField.CASE_PACK_SIZE to listOf(
                    defaultRule(fieldValue = fieldValue),
                    tagRule(conditionValue = "bulk", fieldValue = fieldValue.orEmpty()),
                ),
            ),
            productTags = listOf("bulk"),
        )

        assertThat(resolved.casePackSize).isNull()
    }

    @Test
    fun `minimum order quantity rules leave the case pack size unresolved`() {
        val resolved = ImportRuleEvaluator.resolve(
            rulesByField = mapOf(
                ImportRuleField.MIN_ORDER_QUANTITY to listOf(
                    defaultRule(fieldValue = "2"),
                    tagRule(conditionValue = "bulk", fieldValue = "12"),
                ),
            ),
            productTags = listOf("bulk"),
        )

        assertThat(resolved).isEqualTo(ResolvedImportRules(minOrderQuantity = 12L, casePackSize = null))
    }

    @Test
    fun `case pack size rules leave the minimum order quantity unresolved`() {
        val resolved = ImportRuleEvaluator.resolve(
            rulesByField = mapOf(
                ImportRuleField.CASE_PACK_SIZE to listOf(
                    defaultRule(fieldValue = "2"),
                    tagRule(conditionValue = "bulk", fieldValue = "6"),
                ),
            ),
            productTags = listOf("bulk"),
        )

        assertThat(resolved).isEqualTo(ResolvedImportRules(minOrderQuantity = null, casePackSize = 6L))
    }

    @Test
    fun `resolves each field from its own rules`() {
        val resolved = ImportRuleEvaluator.resolve(
            rulesByField = mapOf(
                ImportRuleField.MIN_ORDER_QUANTITY to listOf(
                    defaultRule(fieldValue = "3"),
                    tagRule(conditionValue = "bulk", fieldValue = "24"),
                ),
                ImportRuleField.CASE_PACK_SIZE to listOf(
                    defaultRule(fieldValue = "2"),
                    tagRule(conditionValue = "gift", fieldValue = "6"),
                ),
            ),
            productTags = listOf("gift"),
        )

        assertThat(resolved).isEqualTo(ResolvedImportRules(minOrderQuantity = 3L, casePackSize = 6L))
    }

    private fun resolve(
        rules: List<ActiveImportRule>,
        productTags: List<String>,
    ): Long? {
        return ImportRuleEvaluator.resolve(
            rulesByField = mapOf(ImportRuleField.MIN_ORDER_QUANTITY to rules),
            productTags = productTags,
        ).minOrderQuantity
    }

    private fun defaultRule(fieldValue: String?): ActiveImportRule {
        return ActiveImportRule(
            conditionKey = ImportRuleConditionKey.of(ImportRuleConditionType.DEFAULT, conditionValue = null),
            fieldValue = fieldValue.orEmpty(),
        )
    }

    private fun tagRule(conditionValue: String?, fieldValue: String): ActiveImportRule {
        return ActiveImportRule(
            conditionKey = ImportRuleConditionKey.of(ImportRuleConditionType.TAG, conditionValue),
            fieldValue = fieldValue,
        )
    }
}
