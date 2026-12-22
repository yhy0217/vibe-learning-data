package com.faire.layout.logged_out_store_type_page

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.RetailerNuxGeo
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class RetailerNuxGeoFromCountryTest {
    @Test
    fun `resolve returns NA for US`() {
        assertThat(RetailerNuxGeoFromCountry.resolve(Country.USA)).isEqualTo(RetailerNuxGeo.NA)
    }

    @Test
    fun `resolve returns NA for Canada`() {
        assertThat(RetailerNuxGeoFromCountry.resolve(Country.CAN)).isEqualTo(RetailerNuxGeo.NA)
    }

    @Test
    fun `resolve returns EU for France`() {
        assertThat(RetailerNuxGeoFromCountry.resolve(Country.FRA)).isEqualTo(RetailerNuxGeo.EU)
    }

    @Test
    fun `resolve returns EU for Germany`() {
        assertThat(RetailerNuxGeoFromCountry.resolve(Country.DEU)).isEqualTo(RetailerNuxGeo.EU)
    }

    @Test
    fun `resolve returns OC for Australia`() {
        assertThat(RetailerNuxGeoFromCountry.resolve(Country.AUS)).isEqualTo(RetailerNuxGeo.OC)
    }

    @Test
    fun `resolve returns UNKNOWN for null country`() {
        assertThat(RetailerNuxGeoFromCountry.resolve(null)).isEqualTo(RetailerNuxGeo.RETAILER_NUX_GEO_UNKNOWN)
    }

    @Test
    fun `resolve returns UNKNOWN for country not in NA, EU, or OC`() {
        assertThat(RetailerNuxGeoFromCountry.resolve(Country.JPN)).isEqualTo(RetailerNuxGeo.RETAILER_NUX_GEO_UNKNOWN)
    }
}
