package com.faire.shop_integration.backfill

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_IMPORT_RULE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRuleUpsert
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
internal class ImportRulesCsvReaderTest {

    private val brandToken = Token.generate<BRAND>()
    private val ruleToken = Token.generate<RETAILER_POS_BRAND_IMPORT_RULE>()

    @ParameterizedTest
    @ValueSource(strings = ["brand_token", "BRAND_TOKEN,field,condition_type"])
    fun `isHeaderLine identifies the header row`(line: String) {
        assertThat(ImportRulesCsvReader.isHeaderLine(line)).isTrue()
    }

    @Test
    fun `parseBrandToken reads the first column`() {
        assertThat(ImportRulesCsvReader.parseBrandToken(" ${brandToken.id} ")).isEqualTo(brandToken)
    }

    @Test
    fun `parseBrandToken rejects an invalid token`() {
        assertThat(ImportRulesCsvReader.parseBrandToken("not-a-token")).isNull()
    }

    @Test
    fun `parseRuleRow reads a row with a rule token`() {
        assertThat(
            ImportRulesCsvReader.parseRuleRow("${brandToken.id}, MIN_ORDER_QUANTITY ,TAG, Wholesale ,6,1,${ruleToken.id}"),
        ).isEqualTo(
            ImportRuleUpsert(
                brandToken = brandToken,
                field = "MIN_ORDER_QUANTITY",
                conditionType = "TAG",
                conditionValue = "Wholesale",
                fieldValue = "6",
                position = 1,
                ruleToken = ruleToken,
            ),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["6,0", "6,0,"])
    fun `parseRuleRow treats an empty condition value and rule token as absent`(lastColumns: String) {
        val row = ImportRulesCsvReader.parseRuleRow("${brandToken.id},CASE_PACK_SIZE,DEFAULT,,$lastColumns")!!

        with(row) {
            assertThat(conditionValue).isNull()
            assertThat(ruleToken).isNull()
        }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "MIN_ORDER_QUANTITY,TAG,wholesale,6",
            "MIN_ORDER_QUANTITY,TAG,wholesale,6,-1,",
            "MIN_ORDER_QUANTITY,TAG,wholesale,6,one,",
            "MIN_ORDER_QUANTITY,TAG,wholesale,6,1,not-a-token",
            "MIN_ORDER_QUANTITY,TAG,wholesale,6,1,,extra",
        ],
    )
    fun `parseRuleRow rejects a malformed row`(columnsAfterBrandToken: String) {
        assertThat(ImportRulesCsvReader.parseRuleRow("${brandToken.id},$columnsAfterBrandToken")).isNull()
    }

    @Test
    fun `parseRuleRow rejects an invalid brand token`() {
        assertThat(ImportRulesCsvReader.parseRuleRow("not-a-token,MIN_ORDER_QUANTITY,TAG,wholesale,6,1,")).isNull()
    }
}
