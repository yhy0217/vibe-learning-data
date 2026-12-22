package com.faire.shop_integration.faire.brand.catalog.import_rules

import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_IMPORT_RULE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.FieldImportRules
import com.faire.shop_integration.ImportRules
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import com.faire.shop_integration.ImportRule as ImportRuleProto
import com.faire.shop_integration.ImportRuleConditionType as ImportRuleConditionTypeProto
import com.faire.shop_integration.ImportRuleField as ImportRuleFieldProto

private const val TAG_VALUE = "wholesale"
private const val OTHER_TAG_VALUE = "retail"
private const val FIELD_VALUE = "6"
private const val UNKNOWN_TOKEN = "bposir_unknown"

@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
internal class ImportRulesSaveValidatorTest {
    private val defaultRuleToken = Token.generate<RETAILER_POS_BRAND_IMPORT_RULE>()
    private val tagRuleToken = Token.generate<RETAILER_POS_BRAND_IMPORT_RULE>()
    private val liveRules = listOf(
        StoredImportRule(defaultRuleToken, ImportRuleField.MIN_ORDER_QUANTITY, ImportRuleConditionType.DEFAULT),
        StoredImportRule(tagRuleToken, ImportRuleField.MIN_ORDER_QUANTITY, ImportRuleConditionType.TAG),
    )

    @Test
    fun `accepts a valid collection and normalizes its values`() {
        val validated = validate(
            moqRules(
                defaultRule(token = defaultRuleToken.id),
                tagRule(token = tagRuleToken.id, conditionValue = "  Wholesale ", fieldValue = " 06 "),
                tagRule(conditionValue = OTHER_TAG_VALUE),
            ),
        )

        assertThat(validated).containsExactly(
            ValidatedImportRules(
                field = ImportRuleField.MIN_ORDER_QUANTITY,
                rules = listOf(
                    ValidatedImportRule(defaultRuleToken, ImportRuleConditionType.DEFAULT, null, ""),
                    ValidatedImportRule(tagRuleToken, ImportRuleConditionType.TAG, "Wholesale", "6"),
                    ValidatedImportRule(null, ImportRuleConditionType.TAG, OTHER_TAG_VALUE, FIELD_VALUE),
                ),
            ),
        )
    }

    @Test
    fun `rejects a field sent twice`() {
        assertThatThrownBy {
            validate(moqRules(defaultRule()), moqRules(defaultRule()))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Import rules for MIN_ORDER_QUANTITY were sent more than once")
    }

    @Test
    fun `rejects an unknown field`() {
        assertThatThrownBy {
            validate(
                FieldImportRules(field_ = ImportRuleFieldProto.IMPORT_RULE_FIELD_UNKNOWN, rules = listOf(defaultRule())),
            )
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Unsupported import rule field: IMPORT_RULE_FIELD_UNKNOWN")
    }

    @Test
    fun `rejects a missing field`() {
        assertThatThrownBy {
            validate(FieldImportRules(rules = listOf(defaultRule())))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Unsupported import rule field: null")
    }

    @Test
    fun `rejects a field with no rules`() {
        assertThatThrownBy {
            validate(moqRules())
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Import rules for MIN_ORDER_QUANTITY are empty; send at least the DEFAULT rule")
    }

    @Test
    fun `rejects a first rule that is not the default`() {
        assertThatThrownBy {
            validate(moqRules(tagRule()))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Rule 0 of MIN_ORDER_QUANTITY must be the DEFAULT rule")
    }

    @Test
    fun `rejects a default after the first rule`() {
        assertThatThrownBy {
            validate(moqRules(defaultRule(), tagRule(), defaultRule()))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Rule 2 of MIN_ORDER_QUANTITY is a DEFAULT rule; only rule 0 can be")
    }

    @Test
    fun `rejects an unknown condition type`() {
        assertThatThrownBy {
            validate(
                moqRules(
                    defaultRule(),
                    tagRule().copy(conditionType = ImportRuleConditionTypeProto.IMPORT_RULE_CONDITION_TYPE_UNKNOWN),
                ),
            )
        }.isInstanceOf<ImportRulesValidationException>().hasMessage(
            "Rule 1 of MIN_ORDER_QUANTITY has unsupported condition type IMPORT_RULE_CONDITION_TYPE_UNKNOWN",
        )
    }

    @Test
    fun `rejects a missing condition type`() {
        assertThatThrownBy {
            validate(moqRules(defaultRule(), tagRule().copy(conditionType = null)))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Rule 1 of MIN_ORDER_QUANTITY has unsupported condition type null")
    }

    @Test
    fun `rejects a default with a condition value`() {
        assertThatThrownBy {
            validate(moqRules(defaultRule().copy(conditionValue = TAG_VALUE)))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage(
            "Rule 0 of MIN_ORDER_QUANTITY is the DEFAULT rule and must not have a condition value",
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "   "])
    fun `rejects a tag rule with a blank tag`(conditionValue: String) {
        assertThatThrownBy {
            validate(moqRules(defaultRule(), tagRule(conditionValue = conditionValue)))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Rule 1 of MIN_ORDER_QUANTITY is a TAG rule and needs a tag")
    }

    @Test
    fun `rejects a tag rule without a tag`() {
        assertThatThrownBy {
            validate(moqRules(defaultRule(), tagRule().copy(conditionValue = null)))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Rule 1 of MIN_ORDER_QUANTITY is a TAG rule and needs a tag")
    }

    @Test
    fun `rejects more than ten rules in a field`() {
        val tagRules = (1..10).map { tagRule(conditionValue = "tag $it") }

        assertThatThrownBy {
            validate(moqRules(defaultRule(), *tagRules.toTypedArray()))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Import rules for MIN_ORDER_QUANTITY have 11 rules; the limit is 10")
    }

    @Test
    fun `accepts ten rules in a field`() {
        val tagRules = (1..9).map { tagRule(conditionValue = "tag $it") }

        assertThat(validate(moqRules(defaultRule(), *tagRules.toTypedArray())).single().rules).hasSize(10)
    }

    @Test
    fun `rejects a tag repeated with different case and spacing`() {
        assertThatThrownBy {
            validate(moqRules(defaultRule(), tagRule(conditionValue = "Sale"), tagRule(conditionValue = " sALE ")))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Tag \"Sale\" appears more than once in MIN_ORDER_QUANTITY")
    }

    @Test
    fun `accepts tags that differ only by accent`() {
        val validated = validate(
            moqRules(defaultRule(), tagRule(conditionValue = "cafe"), tagRule(conditionValue = "café")),
        )

        assertThat(validated.single().rules.map { it.conditionValue }).containsExactly(null, "cafe", "café")
    }

    @ParameterizedTest
    @ValueSource(strings = ["0", "-1", "1.5", "abc", "99999999999"])
    fun `rejects a minimum order quantity that is not a positive whole number`(fieldValue: String) {
        assertThatThrownBy {
            validate(moqRules(defaultRule(), tagRule(fieldValue = fieldValue)))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage(
            "Rule 1 of MIN_ORDER_QUANTITY has value \"$fieldValue\"; a minimum order quantity must be a positive " +
                "whole number of units",
        )
    }

    @Test
    fun `rejects a tag rule without a value`() {
        assertThatThrownBy {
            validate(moqRules(defaultRule(), tagRule().copy(fieldValue = null)))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Rule 1 of MIN_ORDER_QUANTITY needs a value for MIN_ORDER_QUANTITY")
    }

    @Test
    fun `accepts a default with a value`() {
        val validated = validate(moqRules(defaultRule().copy(fieldValue = FIELD_VALUE)))

        assertThat(validated.single().rules.single().fieldValue).isEqualTo(FIELD_VALUE)
    }

    @Test
    fun `rejects an unknown token`() {
        assertThatThrownBy {
            validate(moqRules(defaultRule(token = UNKNOWN_TOKEN)))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage(
            "Rule 0 of MIN_ORDER_QUANTITY has token $UNKNOWN_TOKEN, which is not a live rule of MIN_ORDER_QUANTITY",
        )
    }

    @Test
    fun `rejects a token sent with a different condition type`() {
        assertThatThrownBy {
            validate(moqRules(defaultRule(token = tagRuleToken.id)))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage(
            "Rule 0 of MIN_ORDER_QUANTITY has token ${tagRuleToken.id}, which is a TAG rule, not DEFAULT",
        )
    }

    @Test
    fun `rejects a token sent twice`() {
        assertThatThrownBy {
            validate(
                moqRules(
                    defaultRule(),
                    tagRule(token = tagRuleToken.id),
                    tagRule(token = tagRuleToken.id, conditionValue = OTHER_TAG_VALUE),
                ),
            )
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Import rule token ${tagRuleToken.id} appears more than once in MIN_ORDER_QUANTITY")
    }

    @Test
    fun `rejects a tag longer than 255 characters after trimming`() {
        assertThatThrownBy {
            validate(moqRules(defaultRule(), tagRule(conditionValue = "a".repeat(256))))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Rule 1 of MIN_ORDER_QUANTITY has a tag longer than 255 characters")
    }

    @Test
    fun `accepts a 255 character tag with surrounding spaces`() {
        val tag = "a".repeat(255)

        val validated = validate(moqRules(defaultRule(), tagRule(conditionValue = " $tag ")))

        assertThat(validated.single().rules.last().conditionValue).isEqualTo(tag)
    }

    @Test
    fun `rejects a value longer than 64 characters`() {
        assertThatThrownBy {
            validate(moqRules(defaultRule(), tagRule(fieldValue = "1".repeat(65))))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Rule 1 of MIN_ORDER_QUANTITY has a value longer than 64 characters")
    }

    @Test
    fun `accepts a case pack size and stores its canonical form`() {
        val validated = validate(
            casePackRules(defaultRule().copy(fieldValue = " 04 "), tagRule(fieldValue = " 06 ")),
        )

        assertThat(validated).containsExactly(
            ValidatedImportRules(
                field = ImportRuleField.CASE_PACK_SIZE,
                rules = listOf(
                    ValidatedImportRule(null, ImportRuleConditionType.DEFAULT, null, "4"),
                    ValidatedImportRule(null, ImportRuleConditionType.TAG, TAG_VALUE, "6"),
                ),
            ),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["0", "-1", "1.5", "abc", "1000001", "99999999999"])
    fun `rejects a case pack size that is not a whole number from 1 to one million`(fieldValue: String) {
        assertThatThrownBy {
            validate(casePackRules(defaultRule(), tagRule(fieldValue = fieldValue)))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage(
            "Rule 1 of CASE_PACK_SIZE has value \"$fieldValue\"; a case pack size must be a whole number of units " +
                "per case from 1 to 1000000",
        )
    }

    @Test
    fun `accepts a leading plus sign and stores the value without it`() {
        val validated = validate(
            moqRules(defaultRule(), tagRule(fieldValue = "+6")),
            casePackRules(defaultRule(), tagRule(fieldValue = "+6")),
        )

        assertThat(validated.map { it.rules.last().fieldValue }).containsExactly("6", "6")
    }

    @Test
    fun `accepts a case pack size of one million`() {
        val validated = validate(casePackRules(defaultRule(), tagRule(fieldValue = "1000000")))

        assertThat(validated.single().rules.last().fieldValue).isEqualTo("1000000")
    }

    @Test
    fun `rejects a malformed default case pack size`() {
        assertThatThrownBy {
            validate(casePackRules(defaultRule().copy(fieldValue = "0")))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage(
            "Rule 0 of CASE_PACK_SIZE has value \"0\"; a case pack size must be a whole number of units per case " +
                "from 1 to 1000000",
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "   "])
    fun `accepts an empty default case pack size`(fieldValue: String) {
        val validated = validate(casePackRules(defaultRule().copy(fieldValue = fieldValue)))

        assertThat(validated.single().rules.single().fieldValue).isEmpty()
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "   "])
    fun `rejects a case pack tag rule without a value`(fieldValue: String) {
        assertThatThrownBy {
            validate(casePackRules(defaultRule(), tagRule(fieldValue = fieldValue)))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Rule 1 of CASE_PACK_SIZE needs a value for CASE_PACK_SIZE")
    }

    @Test
    fun `accepts both fields in one request`() {
        val validated = validate(
            moqRules(defaultRule(token = defaultRuleToken.id), tagRule(fieldValue = "12")),
            casePackRules(defaultRule(), tagRule(fieldValue = "6")),
        )

        assertThat(validated).containsExactly(
            ValidatedImportRules(
                field = ImportRuleField.MIN_ORDER_QUANTITY,
                rules = listOf(
                    ValidatedImportRule(defaultRuleToken, ImportRuleConditionType.DEFAULT, null, ""),
                    ValidatedImportRule(null, ImportRuleConditionType.TAG, TAG_VALUE, "12"),
                ),
            ),
            ValidatedImportRules(
                field = ImportRuleField.CASE_PACK_SIZE,
                rules = listOf(
                    ValidatedImportRule(null, ImportRuleConditionType.DEFAULT, null, ""),
                    ValidatedImportRule(null, ImportRuleConditionType.TAG, TAG_VALUE, "6"),
                ),
            ),
        )
    }

    @Test
    fun `rejects the case pack field sent twice`() {
        assertThatThrownBy {
            validate(casePackRules(defaultRule()), moqRules(defaultRule()), casePackRules(defaultRule()))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage("Import rules for CASE_PACK_SIZE were sent more than once")
    }

    @Test
    fun `rejects a minimum order quantity rule token sent as a case pack rule`() {
        assertThatThrownBy {
            validate(casePackRules(defaultRule(token = defaultRuleToken.id)))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage(
            "Rule 0 of CASE_PACK_SIZE has token ${defaultRuleToken.id}, which is not a live rule of CASE_PACK_SIZE",
        )
    }

    private fun validate(vararg rules: FieldImportRules): List<ValidatedImportRules> {
        return ImportRulesSaveValidator.validate(ImportRules(rules = rules.toList()), liveRules)
    }

    private fun moqRules(vararg rules: ImportRuleProto): FieldImportRules {
        return fieldRules(ImportRuleFieldProto.MIN_ORDER_QUANTITY, rules.toList())
    }

    private fun casePackRules(vararg rules: ImportRuleProto): FieldImportRules {
        return fieldRules(ImportRuleFieldProto.CASE_PACK_SIZE, rules.toList())
    }

    private fun fieldRules(field: ImportRuleFieldProto, rules: List<ImportRuleProto>): FieldImportRules {
        return FieldImportRules(field_ = field, rules = rules)
    }

    private fun defaultRule(token: String? = null): ImportRuleProto {
        return ImportRuleProto(token = token, conditionType = ImportRuleConditionTypeProto.DEFAULT)
    }

    private fun tagRule(
        token: String? = null,
        conditionValue: String = TAG_VALUE,
        fieldValue: String = FIELD_VALUE,
    ): ImportRuleProto {
        return ImportRuleProto(
            token = token,
            conditionType = ImportRuleConditionTypeProto.TAG,
            conditionValue = conditionValue,
            fieldValue = fieldValue,
        )
    }
}
