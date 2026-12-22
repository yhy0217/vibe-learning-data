package com.faire.brand.header

import com.faire.address.Country
import com.faire.brand.ShippingDetailsDutiesStatus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val NO_DUTIES = ShippingDetailsDutiesStatus.NO_DUTIES

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandPageDdpWhitelistedInfoResolverTest {
    @Test
    fun `returns true for every status other than NO_DUTIES regardless of countries`() {
        val statusesWithDuties = ShippingDetailsDutiesStatus.entries - ShippingDetailsDutiesStatus.NO_DUTIES

        assertThat(statusesWithDuties).isNotEmpty().allSatisfy { status ->
            assertThat(resolve(status, basedIn = Country.USA.name, retailerCountry = Country.USA.name))
                .`as`(status.name)
                .isTrue()
            assertThat(resolve(status, basedIn = null, retailerCountry = null)).`as`(status.name).isTrue()
        }
    }

    @Test
    fun `returns true when there are no duties but the brand is based in a different country than the retailer`() {
        assertThat(resolve(NO_DUTIES, basedIn = Country.CAN.name, retailerCountry = Country.USA.name)).isTrue()
    }

    @Test
    fun `returns false when there are no duties and the brand is based in the retailer's country`() {
        assertThat(resolve(NO_DUTIES, basedIn = Country.USA.name, retailerCountry = Country.USA.name)).isFalse()
    }

    @Test
    fun `returns false when there are no duties and the brand's basedIn is not set`() {
        assertThat(resolve(NO_DUTIES, basedIn = null, retailerCountry = Country.USA.name)).isFalse()
    }

    @Test
    fun `returns false when there are no duties and the brand's basedIn is not a country code`() {
        assertThat(resolve(NO_DUTIES, basedIn = "", retailerCountry = Country.USA.name)).isFalse()
        assertThat(resolve(NO_DUTIES, basedIn = "Atlantis", retailerCountry = Country.USA.name)).isFalse()
    }

    @Test
    fun `returns false when there are no duties and the retailer is missing`() {
        assertThat(
            BrandPageDdpWhitelistedInfoResolver.shouldShowDdpWhitelistedInfo(
                shipmentDutiesStatus = NO_DUTIES,
                brand = Brand(basedIn = Country.CAN.name),
                retailer = null,
            ),
        ).isFalse()
    }

    @Test
    fun `returns false when there are no duties and the retailer's country is not set`() {
        assertThat(resolve(NO_DUTIES, basedIn = Country.CAN.name, retailerCountry = null)).isFalse()
    }

    @Test
    fun `returns false when there are no duties and the retailer's country is not a country code`() {
        assertThat(resolve(NO_DUTIES, basedIn = Country.CAN.name, retailerCountry = "")).isFalse()
        assertThat(resolve(NO_DUTIES, basedIn = Country.CAN.name, retailerCountry = "Atlantis")).isFalse()
    }

    @Test
    fun `compares countries rather than their encodings`() {
        val iso2 = "US"
        val iso3 = "USA"

        assertThat(resolve(NO_DUTIES, basedIn = iso2, retailerCountry = iso3)).isFalse()
        assertThat(resolve(NO_DUTIES, basedIn = iso3, retailerCountry = iso2)).isFalse()
        assertThat(resolve(NO_DUTIES, basedIn = iso3.lowercase(), retailerCountry = iso3)).isFalse()
        assertThat(resolve(NO_DUTIES, basedIn = "CAN", retailerCountry = iso2)).isTrue()
    }

    private fun resolve(
        shipmentDutiesStatus: ShippingDetailsDutiesStatus,
        basedIn: String?,
        retailerCountry: String?,
    ): Boolean {
        return BrandPageDdpWhitelistedInfoResolver.shouldShowDdpWhitelistedInfo(
            shipmentDutiesStatus = shipmentDutiesStatus,
            brand = Brand(basedIn = basedIn),
            retailer = Retailer(country = retailerCountry),
        )
    }
}
