package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_detail_page.producers.TaxonomyTypeTokenResolver.resolveTaxonomyTypeToken
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.TaxonomyType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class TaxonomyTypeTokenResolverTest {
    private val flatToken = Token.generate<TAXONOMY_TYPE>()
    private val joinedToken = Token.generate<TAXONOMY_TYPE>()

    private fun layoutProduct(flat: Token<TAXONOMY_TYPE>?, joined: Token<TAXONOMY_TYPE>?): LayoutProduct = LayoutProduct(
        taxonomyTypeToken = flat?.id,
        taxonomyType = joined?.let { TaxonomyType(token = it.id) },
    )

    @Test
    fun `resolves the flat token when only it is set`() {
        assertThat(layoutProduct(flat = flatToken, joined = null).resolveTaxonomyTypeToken())
            .isEqualTo(flatToken)
    }

    @Test
    fun `falls back to the joined taxonomy type when the flat token is absent`() {
        assertThat(layoutProduct(flat = null, joined = joinedToken).resolveTaxonomyTypeToken())
            .isEqualTo(joinedToken)
    }

    @Test
    fun `prefers the flat token over the joined taxonomy type when they disagree`() {
        assertThat(layoutProduct(flat = flatToken, joined = joinedToken).resolveTaxonomyTypeToken())
            .isEqualTo(flatToken)
    }

    @Test
    fun `resolves null when neither source carries a token`() {
        assertThat(layoutProduct(flat = null, joined = null).resolveTaxonomyTypeToken()).isNull()
    }

    @Test
    fun `resolves null when the joined taxonomy type carries no token`() {
        val product = LayoutProduct(taxonomyTypeToken = null, taxonomyType = TaxonomyType(token = null))

        assertThat(product.resolveTaxonomyTypeToken()).isNull()
    }
}
