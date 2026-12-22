package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.products.tax.classification.service.AmtccClassificationResultParser
import com.faire.catalogs.products.tax.classification.service.AmtccProductOptionResultRow
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
internal class AmtccClassificationResultParserTest {
    private val parser = AmtccClassificationResultParser()

    @Test
    fun `returns empty result for empty input`() {
        val result = parser.parseProductOptions("")

        assertThat(result.rows).isEmpty()
        assertThat(result.malformedRowCount).isEqualTo(0)
    }

    @Test
    fun `parses a well-formed CSV with header and data rows`() {
        val csv = """
            product_option_token,recommended_avatax_code,recommended_avatax_code_desc
            po_aaa,PC040100,Apparel
            po_bbb,PC040200,Footwear
        """.trimIndent()

        val result = parser.parseProductOptions(csv)

        assertThat(result.malformedRowCount).isEqualTo(0)
        assertThat(result.rows).containsExactly(
            AmtccProductOptionResultRow("po_aaa", "PC040100", "Apparel"),
            AmtccProductOptionResultRow("po_bbb", "PC040200", "Footwear"),
        )
    }

    @Test
    fun `tolerates extra columns and arbitrary column order`() {
        val csv = """
            taxonomy_type_name,recommended_avatax_code,product_option_token,sku,recommended_avatax_code_desc
            Apparel,PC040100,po_aaa,SKU-1,Apparel description
        """.trimIndent()

        val result = parser.parseProductOptions(csv)

        assertThat(result.rows).containsExactly(
            AmtccProductOptionResultRow("po_aaa", "PC040100", "Apparel description"),
        )
    }

    @Test
    fun `description column is optional`() {
        val csv = """
            product_option_token,recommended_avatax_code
            po_aaa,PC040100
        """.trimIndent()

        val result = parser.parseProductOptions(csv)

        assertThat(result.rows).containsExactly(
            AmtccProductOptionResultRow("po_aaa", "PC040100", ""),
        )
    }

    @Test
    fun `skips and counts rows missing required fields`() {
        val csv = """
            product_option_token,recommended_avatax_code,recommended_avatax_code_desc
            po_aaa,PC040100,ok
            ,PC040200,missing token
            po_ccc,,missing code
            po_ddd,PC040300,ok
        """.trimIndent()

        val result = parser.parseProductOptions(csv)

        assertThat(result.malformedRowCount).isEqualTo(2)
        assertThat(result.rows).containsExactly(
            AmtccProductOptionResultRow("po_aaa", "PC040100", "ok"),
            AmtccProductOptionResultRow("po_ddd", "PC040300", "ok"),
        )
    }

    @Test
    fun `returns empty rows when required header columns missing`() {
        val csv = """
            taxonomy_type_name,sku
            Apparel,SKU-1
            Footwear,SKU-2
        """.trimIndent()

        val result = parser.parseProductOptions(csv)

        assertThat(result.rows).isEmpty()
        assertThat(result.malformedRowCount).isEqualTo(2)
    }

    @Test
    fun `handles quoted values containing commas`() {
        val csv = """
            product_option_token,recommended_avatax_code,recommended_avatax_code_desc
            po_aaa,PC040100,"Apparel, footwear, and accessories"
        """.trimIndent()

        val result = parser.parseProductOptions(csv)

        assertThat(result.rows).containsExactly(
            AmtccProductOptionResultRow("po_aaa", "PC040100", "Apparel, footwear, and accessories"),
        )
    }

    @Test
    fun `ignores blank lines`() {
        val csv = "product_option_token,recommended_avatax_code\n\npo_aaa,PC040100\n\n"

        val result = parser.parseProductOptions(csv)

        assertThat(result.rows).containsExactly(
            AmtccProductOptionResultRow("po_aaa", "PC040100", ""),
        )
        assertThat(result.malformedRowCount).isEqualTo(0)
    }
}
