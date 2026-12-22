package com.faire.catalogs.products

import com.faire.catalogs.persistence.tax.service.CategoryToTaxCodeMappingCsvParser
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
internal class CategoryToTaxCodeMappingCsvParserTest {

    @Test
    fun `parseLine returns row for valid line with tt_token in col 0 and tax code in col 2`() {
        val token = Token.generate<TAXONOMY_TYPE>()
        val line = "${token.id},Taxonomy Type Name,P0000000"
        val row = CategoryToTaxCodeMappingCsvParser.parseLine(line)
        assertThat(row).isNotNull()
        assertThat(row!!.taxonomyTypeToken).isEqualTo(token)
        assertThat(row.recommendedAvataxCode).isEqualTo("P0000000")
    }

    @Test
    fun `parseLine correctly parses when column B contains quoted comma`() {
        val token = Token.generate<TAXONOMY_TYPE>()
        val line = "${token.id},\"Apparel, Men's\",P1234567"
        val row = CategoryToTaxCodeMappingCsvParser.parseLine(line)
        assertThat(row).isNotNull()
        assertThat(row!!.taxonomyTypeToken).isEqualTo(token)
        assertThat(row.recommendedAvataxCode).isEqualTo("P1234567")
    }

    @Test
    fun `parseLine returns null when too few columns`() {
        val line = "tt_abc,OnlyTwoCols"
        assertThat(CategoryToTaxCodeMappingCsvParser.parseLine(line)).isNull()
    }

    @Test
    fun `parseLine returns null for blank line`() {
        assertThat(CategoryToTaxCodeMappingCsvParser.parseLine("   ")).isNull()
    }

    @Test
    fun `parseLine returns null when taxonomy_token is invalid`() {
        val line = "not_a_valid_tt_token,TaxonomyName,P0000000"
        assertThat(CategoryToTaxCodeMappingCsvParser.parseLine(line)).isNull()
    }

    @Test
    fun `parseLine returns null when recommended_avatax_code is missing`() {
        val token = Token.generate<TAXONOMY_TYPE>()
        val line = "${token.id},TaxonomyName,"
        assertThat(CategoryToTaxCodeMappingCsvParser.parseLine(line)).isNull()
    }
}
