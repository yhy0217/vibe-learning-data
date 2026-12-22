package com.faire.catalogs.pricing_parity.enforcement
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEventSourceResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementEventSourceResolverTest {

    @Test
    fun `resolveForBrazeJob falls back to BRAND_WEBSITE when source is null`() {
        assertThat(MsrpEnforcementEventSourceResolver.resolveForBrazeJob(null))
            .isEqualTo(ProductUniverseProductOptionPriceSource.BRAND_WEBSITE)
    }

    @Test
    fun `resolveForBrazeJob preserves an explicit source`() {
        assertThat(
            MsrpEnforcementEventSourceResolver.resolveForBrazeJob(
                ProductUniverseProductOptionPriceSource.AMAZON,
            ),
        ).isEqualTo(ProductUniverseProductOptionPriceSource.AMAZON)
    }
}
