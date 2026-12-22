package com.faire.carts.producers

import com.faire.carts.CartBrandFixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.brands.EnrichmentBrand
import com.faire.test.asserts.containsExactly
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class EnrichmentBrandProducerTest {
    private val producer = EnrichmentBrandProducer()

    @Test
    fun `produces returns empty map when no cart brands exist`() {
        assertThat(producer.produces(mapOf())).isEmpty()
    }

    @Test
    fun `produces returns multiple enrichment brands when multiple cart brands exist`() {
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
            brandToken1 to EnrichmentBrand(
                token = cartBrand1.token,
                firstOrderMinimumAmountCents = cartBrand1.firstOrderMinimumAmountCents,
                reorderMinimumAmountCents = cartBrand1.reorderMinimumAmountCents,
                minimums = cartBrand1.minimums,
                shopCurrency = cartBrand1.shopCurrency,
                name = cartBrand1.name,
                shipsFromCountry = cartBrand1.inferredShipsFrom,
                basedInCountry = cartBrand1.basedIn,
                profileImage = cartBrand1.profileImage,
                forbidsOnlineOnlyRetailers = cartBrand1.forbidsOnlineOnlyRetailers,
                forbidsBusinessUseBuyers = cartBrand1.forbidsBusinessUseBuyers,
                madeInCountry = null,
                activeProductsCount = null,
                squaredImage = null,
                fulfilledByFaireStatus = cartBrand1.fulfilledByFaireStatus,
            ),
            brandToken2 to EnrichmentBrand(
                token = cartBrand2.token,
                firstOrderMinimumAmountCents = cartBrand2.firstOrderMinimumAmountCents,
                reorderMinimumAmountCents = cartBrand2.reorderMinimumAmountCents,
                minimums = cartBrand2.minimums,
                shopCurrency = cartBrand2.shopCurrency,
                name = cartBrand2.name,
                shipsFromCountry = cartBrand2.inferredShipsFrom,
                basedInCountry = cartBrand2.basedIn,
                profileImage = cartBrand2.profileImage,
                forbidsOnlineOnlyRetailers = cartBrand2.forbidsOnlineOnlyRetailers,
                forbidsBusinessUseBuyers = cartBrand2.forbidsBusinessUseBuyers,
                madeInCountry = null,
                activeProductsCount = null,
                squaredImage = null,
                fulfilledByFaireStatus = cartBrand2.fulfilledByFaireStatus,
            ),
        )
    }
}
