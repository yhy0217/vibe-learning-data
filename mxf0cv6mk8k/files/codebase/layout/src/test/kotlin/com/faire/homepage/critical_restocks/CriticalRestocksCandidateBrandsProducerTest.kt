package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.NOW
import com.faire.layout.LayoutEntitiesProvider
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksCandidateBrandsProducerTest {
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val producer = CriticalRestocksCandidateBrandsProducer(layoutEntitiesProvider)

    @Test
    fun `no candidates load no brands`() {
        assertThat(producer.produces(null)).isEqualTo(CriticalRestocksCandidateBrands(mapOf()))
        assertThat(producer.produces(CriticalRestocksCandidateProducts(listOf())))
            .isEqualTo(CriticalRestocksCandidateBrands(mapOf()))
    }

    @Test
    fun `the brands of the candidates are loaded once each`() {
        val first = Token.generate<BRAND>()
        val second = Token.generate<BRAND>()
        val brands = mapOf(first to LayoutBrand(token = first.id), second to LayoutBrand(token = second.id))
        every { layoutEntitiesProvider.getLayoutBrandsByToken(setOf(first, second)) } returns brands

        val candidates = CriticalRestocksCandidateProducts(listOf(product(first), product(second), product(first)))

        assertThat(producer.produces(candidates)).isEqualTo(CriticalRestocksCandidateBrands(brands))
    }

    private fun product(brandToken: Token<BRAND>): LayoutProduct = LayoutProduct(
        token = Token.generate<PRODUCT>().id,
        brandToken = brandToken.id,
        name = "name",
        createdAt = NOW.millis,
    )
}
