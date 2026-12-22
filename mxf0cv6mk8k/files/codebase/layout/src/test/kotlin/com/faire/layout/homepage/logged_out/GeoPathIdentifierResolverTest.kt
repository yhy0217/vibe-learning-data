package com.faire.layout.homepage.logged_out

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSessionLocation
import com.faire.proto.data.StateOrProvince
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEO)
internal class GeoPathIdentifierResolverTest {

    @Test
    fun `getUserGeoPathIdentifiers should return geo-specific identifiers in order of specificity`() {
        val categoryPathIdentifier = "home-garden"
        val userLocation = UserSessionLocation(
            country = Country.USA,
            stateOrProvince = StateOrProvince.USA_CA,
        )

        val result = GeoPathIdentifierResolver.getUserGeoPathIdentifiers(categoryPathIdentifier, userLocation)

        assertThat(result).isEqualTo(
            listOf(
                "NA|USA|CA+home-garden",
                "NA|USA+home-garden",
                "NA+home-garden",
                "GLOBAL+home-garden",
            ),
        )
    }

    @Test
    fun `getUserGeoPathIdentifiers should use USA as default country when country is null`() {
        val categoryPathIdentifier = "electronics"
        val userLocation = UserSessionLocation(
            country = null,
            stateOrProvince = StateOrProvince.USA_NY,
        )

        val result = GeoPathIdentifierResolver.getUserGeoPathIdentifiers(categoryPathIdentifier, userLocation)

        assertThat(result).isEqualTo(
            listOf(
                "NA|USA|NY+electronics",
                "NA|USA+electronics",
                "NA+electronics",
                "GLOBAL+electronics",
            ),
        )
    }

    @Test
    fun `getUserGeoPathIdentifiers should not default state when country is explicitly provided`() {
        val categoryPathIdentifier = "clothing"
        val userLocation = UserSessionLocation(
            country = Country.USA,
            stateOrProvince = null,
        )

        val result = GeoPathIdentifierResolver.getUserGeoPathIdentifiers(categoryPathIdentifier, userLocation)

        assertThat(result).isEqualTo(
            listOf(
                "NA|USA+clothing",
                "NA+clothing",
                "GLOBAL+clothing",
            ),
        )
    }

    @Test
    fun `getUserGeoPathIdentifiers should default both country and state when both are null`() {
        val categoryPathIdentifier = "electronics"
        val userLocation = UserSessionLocation(
            country = null,
            stateOrProvince = null,
        )

        val result = GeoPathIdentifierResolver.getUserGeoPathIdentifiers(categoryPathIdentifier, userLocation)

        assertThat(result).isEqualTo(
            listOf(
                "NA|USA|CA+electronics",
                "NA|USA+electronics",
                "NA+electronics",
                "GLOBAL+electronics",
            ),
        )
    }

    @Test
    fun `getUserGeoPathIdentifiers should work with non-US countries`() {
        val categoryPathIdentifier = "jewelry"
        val userLocation = UserSessionLocation(
            country = Country.CAN,
            stateOrProvince = StateOrProvince.CAN_ON,
        )

        val result = GeoPathIdentifierResolver.getUserGeoPathIdentifiers(categoryPathIdentifier, userLocation)

        assertThat(result).isEqualTo(
            listOf(
                "NA|CAN|ON+jewelry",
                "NA|CAN+jewelry",
                "NA+jewelry",
                "GLOBAL+jewelry",
            ),
        )
    }

    @Test
    fun `getUserGeoPathIdentifiers should work with European countries without state`() {
        val categoryPathIdentifier = "food-beverages"
        val userLocation = UserSessionLocation(
            country = Country.GBR,
            stateOrProvince = null,
        )

        val result = GeoPathIdentifierResolver.getUserGeoPathIdentifiers(categoryPathIdentifier, userLocation)

        assertThat(result).isEqualTo(
            listOf(
                "EU|GBR+food-beverages",
                "EU+food-beverages",
                "GLOBAL+food-beverages",
            ),
        )
    }
}
