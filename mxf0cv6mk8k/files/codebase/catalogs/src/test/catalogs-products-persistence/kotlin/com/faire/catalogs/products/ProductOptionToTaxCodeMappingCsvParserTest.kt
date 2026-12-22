package com.faire.catalogs.products

import com.faire.catalogs.persistence.tax.service.ProductOptionToTaxCodeMappingCsvParser
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
internal class ProductOptionToTaxCodeMappingCsvParserTest {

    @Test
    fun `parseLine returns row for valid line with product_option_token in col 3 and avatax code in col 9`() {
        val token = Token.generate<PRODUCT_OPTION>()
        val line = "col0,col1,col2,${token.id},col4,col5,col6,col7,col8,P0000000"
        val row = ProductOptionToTaxCodeMappingCsvParser.parseLine(line)
        assertThat(row).isNotNull()
        assertThat(row!!.productOptionToken).isEqualTo(token)
        assertThat(row.recommendedAvataxCode).isEqualTo("P0000000")
    }

    @Test
    fun `parseLine correctly parses when earlier column contains quoted comma`() {
        val token = Token.generate<PRODUCT_OPTION>()
        val line = "a,b,\"Apparel, Men's\",${token.id},e,f,g,h,i,P1234567"
        val row = ProductOptionToTaxCodeMappingCsvParser.parseLine(line)
        assertThat(row).isNotNull()
        assertThat(row!!.productOptionToken).isEqualTo(token)
        assertThat(row.recommendedAvataxCode).isEqualTo("P1234567")
    }

    @Test
    fun `parseLine returns null when too few columns`() {
        val line = "a,b,c,po_abc,d,e,f,g,h"
        assertThat(ProductOptionToTaxCodeMappingCsvParser.parseLine(line)).isNull()
    }

    @Test
    fun `parseLine returns null for blank line`() {
        assertThat(ProductOptionToTaxCodeMappingCsvParser.parseLine("   ")).isNull()
    }

    @Test
    fun `parseLine returns null when product_option_token is invalid`() {
        val line = "a,b,c,invalid_identifier,e,f,g,h,i,P0000000"
        assertThat(ProductOptionToTaxCodeMappingCsvParser.parseLine(line)).isNull()
    }

    @Test
    fun `parseLine returns null when recommended_avatax_code is missing`() {
        val token = Token.generate<PRODUCT_OPTION>()
        val line = "a,b,c,${token.id},e,f,g,h,i,"
        assertThat(ProductOptionToTaxCodeMappingCsvParser.parseLine(line)).isNull()
    }

    @Test
    fun `parseLine returns null for unterminated quoted field instead of throwing`() {
        val line = "a,b,c,\"unterminated quoted field,po_xxx,e,f,g,h,i,P0000000"
        assertThat(ProductOptionToTaxCodeMappingCsvParser.parseLine(line)).isNull()
    }
}
