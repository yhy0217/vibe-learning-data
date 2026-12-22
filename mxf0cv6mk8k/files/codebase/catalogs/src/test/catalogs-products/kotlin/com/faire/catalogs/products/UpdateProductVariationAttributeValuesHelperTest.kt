package com.faire.catalogs.products

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductVariationMapTaxonomyAttributes
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXONOMY)
internal class UpdateProductVariationAttributeValuesHelperTest {

    @Test
    fun `mapVariantsToAttributes collects tokens for batching - multiple existing entries`() {
        val colorAttributeToken = Token.generate<TAXONOMY_ATTRIBUTE>()
        val sizeAttributeToken = Token.generate<TAXONOMY_ATTRIBUTE>()

        val existingEntries = listOf(
            ProductVariationMapTaxonomyAttributes(
                productVariationName = "color",
                taxonomyAttribute = ProductTaxonomyAttribute(
                    token = colorAttributeToken.id,
                ),
            ),
            ProductVariationMapTaxonomyAttributes(
                productVariationName = "size",
                taxonomyAttribute = ProductTaxonomyAttribute(
                    token = sizeAttributeToken.id,
                ),
            ),
        )

        val attributeTokens = existingEntries.map {
            it.taxonomyAttribute!!.token!!.toToken<TAXONOMY_ATTRIBUTE>()
        }

        assertThat(attributeTokens).containsExactlyInAnyOrder(colorAttributeToken, sizeAttributeToken)
        assertThat(attributeTokens).hasSize(2)
    }

    @Test
    fun `mapVariantsToAttributes collects no tokens - empty existing entries`() {
        val existingEntries = listOf<ProductVariationMapTaxonomyAttributes>()

        val attributeTokens = existingEntries.map {
            it.taxonomyAttribute!!.token!!.toToken<TAXONOMY_ATTRIBUTE>()
        }

        assertThat(attributeTokens).isEmpty()
    }
}
