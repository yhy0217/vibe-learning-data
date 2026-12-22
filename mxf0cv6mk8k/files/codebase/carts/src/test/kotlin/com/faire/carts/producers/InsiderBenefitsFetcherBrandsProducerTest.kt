package com.faire.carts.producers

import com.faire.carts.CartBrandFixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.test.asserts.containsExactly
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class InsiderBenefitsFetcherBrandsProducerTest {
    private val producer = InsiderBenefitsFetcherBrandsProducer()

    @Test
    fun `produces returns empty map when no cart brands exist`() {
        assertThat(producer.produces(mapOf())).isEmpty()
    }

    @Test
    fun `produces returns multiple insider benefits fetcher brands when multiple cart brands exist`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()

        val cartBrand1 = CartBrandFixture.create(
            token = brandToken1,
            name = "Brand One",
        )
        val cartBrand2 = CartBrandFixture.create(
            token = brandToken2,
            name = "Brand Two",
        )

        val cartBrands = mapOf(
            brandToken1 to cartBrand1,
            brandToken2 to cartBrand2,
        )

        val result = producer.produces(cartBrands)

        assertThat(result).containsExactly(
            brandToken1 to InsiderBenefitsFetcherBrand(
                token = cartBrand1.token,
                shipsFromCountry = cartBrand1.inferredShipsFrom,
                basedIn = cartBrand1.basedIn,
            ),
            brandToken2 to InsiderBenefitsFetcherBrand(
                token = cartBrand2.token,
                shipsFromCountry = cartBrand2.inferredShipsFrom,
                basedIn = cartBrand2.basedIn,
            ),
        )
    }
}
