package com.faire.carts.producers

import com.faire.carts.CartProductOptionForCartUpdateFixture
import com.faire.carts.UpdateRequestBrandCart
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartUpdateBrandTokensProducerTest {
    private val producer = CartUpdateBrandTokensProducer()

    @Test
    fun `combines brands of updated products, requested ship dates and updated brand carts`() {
        val productBrandToken = Token.generate<BRAND>()
        val shipDateBrandToken = Token.generate<BRAND>()
        val brandCartBrandToken = Token.generate<BRAND>()
        val productOption = CartProductOptionForCartUpdateFixture.create(brandToken = productBrandToken)
        val productData = CartUpdateProductData(
            productOptionTokenToProductOption = mapOf(productOption.token to productOption),
            productTokenToProduct = mapOf(),
        )

        val result = producer.produces(
            productData = productData,
            requestedShipDates = mapOf(shipDateBrandToken to 1L, productBrandToken to 2L),
            brandCartsToModify = listOf(
                UpdateRequestBrandCart(brandToken = brandCartBrandToken, savedForLater = true, requestedShipDate = null),
                UpdateRequestBrandCart(brandToken = null, savedForLater = false, requestedShipDate = null),
            ),
        )

        assertThat(result).isEqualTo(
            CartUpdateBrandTokens(brandTokens = setOf(productBrandToken, shipDateBrandToken, brandCartBrandToken)),
        )
    }
}
