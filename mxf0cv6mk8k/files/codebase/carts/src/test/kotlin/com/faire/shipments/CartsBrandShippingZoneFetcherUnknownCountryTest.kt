package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shipping.proto.ShippingCostEstimateAddress
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class CartsBrandShippingZoneFetcherUnknownCountryTest {
    @Test
    fun `returns empty when country is unknown`() {
        val fetcher = CartsBrandShippingZoneFetcher(
            transactor = mockk<Transactor>(),
            wireAdapter = mockk<WireAdapter>(),
            supportedShippingRegionFetcher = mockk<SupportedShippingRegionFetcher>(),
        )

        val result = fetcher.fetchBrandShippingZones(
            brandTokens = setOf(Token.generate<BRAND>()),
            shippingAddress = ShippingCostEstimateAddress(),
        )

        assertThat(result).isEmpty()
    }
}
