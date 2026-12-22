package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ZONE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BrandShippingZone.GeographyShippingZone.ShippingRegion
import com.faire.proto.data.StateOrProvince
import com.faire.proto.iso3166.ISO3166Alpha3
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class CartsBrandShippingZoneSelectorTest {
    private val brandToken = Token.generate<BRAND>()
    private val secondBrandToken = Token.generate<BRAND>()

    @Test
    fun `prefers a state match over a country-level zone`() {
        val countryLevelZone = zone(CartsBrandShippingRegion(ISO3166Alpha3.GBR, null))
        val stateZone = zone(CartsBrandShippingRegion(ISO3166Alpha3.GBR, StateOrProvince.GBR_WL))

        val result = select(
            zonesByBrand = mapOf(brandToken to listOf(countryLevelZone, stateZone)),
            stateOrProvince = StateOrProvince.GBR_WL,
        )

        assertThat(result.getValue(brandToken)).isEqualTo(stateZone.token)
    }

    @Test
    fun `picks the higher token among same-state zones regardless of list order`() {
        val firstStateZone = zone(CartsBrandShippingRegion(ISO3166Alpha3.GBR, StateOrProvince.GBR_WL))
        val secondStateZone = zone(CartsBrandShippingRegion(ISO3166Alpha3.GBR, StateOrProvince.GBR_WL))
        val winner = listOf(firstStateZone, secondStateZone).maxBy { it.token.id }

        for (zones in listOf(listOf(firstStateZone, secondStateZone), listOf(secondStateZone, firstStateZone))) {
            val result = select(mapOf(brandToken to zones), stateOrProvince = StateOrProvince.GBR_WL)
            assertThat(result.getValue(brandToken)).isEqualTo(winner.token)
        }
    }

    @Test
    fun `falls back to a same-country country-level zone after a state miss`() {
        val countryLevelUkZone = zone(CartsBrandShippingRegion(ISO3166Alpha3.GBR, null))

        val result = select(
            zonesByBrand = mapOf(brandToken to listOf(countryLevelUkZone)),
            stateOrProvince = StateOrProvince.GBR_WL,
        )

        assertThat(result.getValue(brandToken)).isEqualTo(countryLevelUkZone.token)
    }

    @Test
    fun `picks the higher token among country-level zones regardless of list order`() {
        val firstCountryZone = zone(CartsBrandShippingRegion(ISO3166Alpha3.GBR, null))
        val secondCountryZone = zone(CartsBrandShippingRegion(ISO3166Alpha3.GBR, null))
        val winner = listOf(firstCountryZone, secondCountryZone).maxBy { it.token.id }

        for (zones in listOf(listOf(firstCountryZone, secondCountryZone), listOf(secondCountryZone, firstCountryZone))) {
            val result = select(mapOf(brandToken to zones), stateOrProvince = StateOrProvince.GBR_WL)
            assertThat(result.getValue(brandToken)).isEqualTo(winner.token)
        }
    }

    @Test
    fun `falls back to a zone covering every supported region when the address has no state`() {
        val everyStateZone = zone(
            CartsBrandShippingRegion(ISO3166Alpha3.GBR, StateOrProvince.GBR_WL),
            CartsBrandShippingRegion(ISO3166Alpha3.GBR, StateOrProvince.GBR_NI),
        )

        val result = select(
            zonesByBrand = mapOf(brandToken to listOf(everyStateZone)),
            stateOrProvince = null,
            supportedRegions = setOf(
                ShippingRegion(country = ISO3166Alpha3.GBR, stateOrProvince = StateOrProvince.GBR_WL),
                ShippingRegion(country = ISO3166Alpha3.GBR, stateOrProvince = StateOrProvince.GBR_NI),
            ),
        )

        assertThat(result.getValue(brandToken)).isEqualTo(everyStateZone.token)
    }

    @Test
    fun `picks the higher token among full-coverage zones regardless of list order`() {
        val firstCoverageZone = zone(
            CartsBrandShippingRegion(ISO3166Alpha3.GBR, StateOrProvince.GBR_WL),
            CartsBrandShippingRegion(ISO3166Alpha3.GBR, StateOrProvince.GBR_NI),
        )
        val secondCoverageZone = zone(
            CartsBrandShippingRegion(ISO3166Alpha3.GBR, StateOrProvince.GBR_WL),
            CartsBrandShippingRegion(ISO3166Alpha3.GBR, StateOrProvince.GBR_NI),
        )
        val winner = listOf(firstCoverageZone, secondCoverageZone).maxBy { it.token.id }
        val supportedRegions = setOf(
            ShippingRegion(country = ISO3166Alpha3.GBR, stateOrProvince = StateOrProvince.GBR_WL),
            ShippingRegion(country = ISO3166Alpha3.GBR, stateOrProvince = StateOrProvince.GBR_NI),
        )

        for (zones in listOf(
            listOf(firstCoverageZone, secondCoverageZone),
            listOf(secondCoverageZone, firstCoverageZone),
        )) {
            val result = select(
                zonesByBrand = mapOf(brandToken to zones),
                stateOrProvince = null,
                supportedRegions = supportedRegions,
            )
            assertThat(result.getValue(brandToken)).isEqualTo(winner.token)
        }
    }

    @Test
    fun `does not match null-state regions from another country`() {
        val otherCountryZone = zone(CartsBrandShippingRegion(ISO3166Alpha3.CAN, null))

        val result = select(
            zonesByBrand = mapOf(brandToken to listOf(otherCountryZone)),
            stateOrProvince = StateOrProvince.GBR_WL,
            supportedRegions = setOf(
                ShippingRegion(country = ISO3166Alpha3.GBR, stateOrProvince = StateOrProvince.GBR_WL),
            ),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `does not fall back to a zone that misses a supported region`() {
        val partialCoverageZone = zone(CartsBrandShippingRegion(ISO3166Alpha3.GBR, StateOrProvince.GBR_WL))
        val supportedRegions = setOf(
            ShippingRegion(country = ISO3166Alpha3.GBR, stateOrProvince = StateOrProvince.GBR_WL),
            ShippingRegion(country = ISO3166Alpha3.GBR, stateOrProvince = StateOrProvince.GBR_NI),
        )

        for (stateOrProvince in listOf(StateOrProvince.GBR_NI, null)) {
            val result = select(
                zonesByBrand = mapOf(brandToken to listOf(partialCoverageZone)),
                stateOrProvince = stateOrProvince,
                supportedRegions = supportedRegions,
            )
            assertThat(result).isEmpty()
        }
    }

    @Test
    fun `selects independently for each brand`() {
        val firstBrandStateZone = zone(CartsBrandShippingRegion(ISO3166Alpha3.GBR, StateOrProvince.GBR_WL))
        val secondBrandCountryZone = zone(CartsBrandShippingRegion(ISO3166Alpha3.GBR, null))

        val result = select(
            zonesByBrand = mapOf(
                brandToken to listOf(firstBrandStateZone),
                secondBrandToken to listOf(secondBrandCountryZone),
            ),
            stateOrProvince = StateOrProvince.GBR_WL,
        )

        assertThat(result.getValue(brandToken)).isEqualTo(firstBrandStateZone.token)
        assertThat(result.getValue(secondBrandToken)).isEqualTo(secondBrandCountryZone.token)
    }

    private fun select(
        zonesByBrand: Map<Token<BRAND>, List<CartsBrandShippingZoneCandidate>>,
        stateOrProvince: StateOrProvince?,
        supportedRegions: Set<ShippingRegion> = setOf(),
    ): Map<Token<BRAND>, Token<BRAND_SHIPPING_ZONE>> {
        return CartsBrandShippingZoneSelector.selectShippingZones(
            zonesByBrand = zonesByBrand,
            country = ISO3166Alpha3.GBR,
            stateOrProvince = stateOrProvince,
            supportedRegionCount = supportedRegions.count { it.country == ISO3166Alpha3.GBR },
        )
    }

    private fun zone(vararg shippingRegions: CartsBrandShippingRegion): CartsBrandShippingZoneCandidate {
        return CartsBrandShippingZoneCandidate(
            token = Token.generate<BRAND_SHIPPING_ZONE>(),
            shippingRegions = shippingRegions.toList(),
        )
    }
}
