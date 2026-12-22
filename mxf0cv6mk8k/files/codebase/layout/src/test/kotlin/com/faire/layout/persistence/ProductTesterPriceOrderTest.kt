package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.geo.GeoConstraint
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val EUROPEAN_UNION_PRICE = testerPrice(GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION), "EUR")
private val AUSTRALIA_PRICE = testerPrice(GeoConstraint(country = Country.AUS.iso3166alpha3), "AUD")
private val CANADA_PRICE = testerPrice(GeoConstraint(country = Country.CAN.iso3166alpha3), "CAD")
private val UNITED_KINGDOM_PRICE = testerPrice(GeoConstraint(country = Country.GBR.iso3166alpha3), "GBP")
private val UNITED_STATES_PRICE = testerPrice(GeoConstraint(country = Country.USA.iso3166alpha3), "USD")

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductTesterPriceOrderTest {
    @Test
    fun `puts country group prices first, then country prices by country code`() {
        val sorted = ProductTesterPriceOrder.sortByGeoConstraint(
            listOf(UNITED_STATES_PRICE, CANADA_PRICE, EUROPEAN_UNION_PRICE, UNITED_KINGDOM_PRICE, AUSTRALIA_PRICE),
        )

        assertThat(sorted).containsExactly(
            EUROPEAN_UNION_PRICE,
            AUSTRALIA_PRICE,
            CANADA_PRICE,
            UNITED_KINGDOM_PRICE,
            UNITED_STATES_PRICE,
        )
    }

    @Test
    fun `keeps country prices in country code order without a country group price`() {
        val sorted = ProductTesterPriceOrder.sortByGeoConstraint(listOf(UNITED_STATES_PRICE, UNITED_KINGDOM_PRICE))

        assertThat(sorted).containsExactly(UNITED_KINGDOM_PRICE, UNITED_STATES_PRICE)
    }
}

private fun testerPrice(geoConstraint: GeoConstraint, currency: String): ProductTesterPrice {
    return ProductTesterPrice(
        geoConstraint = geoConstraint,
        testerPrice = FaireMoney(amountCents = 500L, currency = currency),
    )
}
