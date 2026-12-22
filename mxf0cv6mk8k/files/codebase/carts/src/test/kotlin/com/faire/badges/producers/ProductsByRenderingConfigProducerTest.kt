package com.faire.badges.producers

import com.faire.badges.BadgesService
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.scope.LegacyRenderingConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class ProductsByRenderingConfigProducerTest {
    private val producer = ProductsByRenderingConfigProducer()

    @Test
    fun `produces maps CartProductForCartRetrieval to BadgesService Product under EVALUATE scope`() {
        val product1Token = "p_ab12cd34".toToken<PRODUCT>()
        val product2Token = "p_ef56gh78".toToken<PRODUCT>()
        val brandToken1 = "b_brand001".toToken<BRAND>()
        val brandToken2 = "b_brand002".toToken<BRAND>()
        val taxonomyTypeToken = "t_type001".toToken<TAXONOMY_TYPE>()

        val cartProduct1 = CartProductForCartRetrievalFixture.create(
            token = product1Token,
            brandToken = brandToken1,
            taxonomyTypeToken = taxonomyTypeToken,
        )

        val cartProduct2 = CartProductForCartRetrievalFixture.create(
            token = product2Token,
            brandToken = brandToken2,
            taxonomyTypeToken = null,
            firstPurchasableAt = null,
        )

        val productsMap = mapOf(
            product1Token to cartProduct1,
            product2Token to cartProduct2,
        )

        val result = producer.produces(productsMap)

        val expectedProduct1 = BadgesService.Product(
            token = product1Token,
            brandToken = brandToken1,
            firstPurchasableAt = cartProduct1.firstPurchasableAt,
            isShowroomBrandApparelProduct = null,
            isNewBrand = BadgesService.Product.BrandAge.UNKNOWN,
            taxonomyTypeToken = taxonomyTypeToken,
        )

        val expectedProduct2 = BadgesService.Product(
            token = product2Token,
            brandToken = brandToken2,
            firstPurchasableAt = null,
            isShowroomBrandApparelProduct = null,
            isNewBrand = BadgesService.Product.BrandAge.UNKNOWN,
            taxonomyTypeToken = null,
        )

        assertThat(result).hasSize(1)
        assertThat(result.getValue(LegacyRenderingConfig.EVALUATE)).containsExactlyInAnyOrder(expectedProduct1, expectedProduct2)
    }
}
