package com.faire.catalogs.persistence.geo_restrictions

import com.faire.address.Country
import com.faire.api.isIllegalArgumentException
import com.faire.catalogs.persistence.geo_restrictions.service.ProductGeoRestrictionKeyParser
import com.faire.catalogs.persistence.geo_restrictions.service.RestrictionKey
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.StateOrProvince
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class ProductGeoRestrictionKeyParserTest {
    @Test
    fun `parses country-only constraints`() {
        val keys = ProductGeoRestrictionKeyParser.parse(
            listOf(GeoConstraint(country = Country.CAN.iso3166alpha3)),
        )

        assertThat(keys).containsExactly(RestrictionKey(Country.CAN, null))
    }

    @Test
    fun `parses state-level constraints`() {
        val keys = ProductGeoRestrictionKeyParser.parse(
            listOf(GeoConstraint(country = Country.CAN.iso3166alpha3, stateOrProvince = StateOrProvince.CAN_BC)),
        )

        assertThat(keys).containsExactly(RestrictionKey(Country.CAN, StateOrProvince.CAN_BC))
    }

    @Test
    fun `parses an empty list into an empty set`() {
        assertThat(ProductGeoRestrictionKeyParser.parse(listOf())).isEmpty()
    }

    @Test
    fun `throws when country is missing`() {
        assertThatThrownBy {
            ProductGeoRestrictionKeyParser.parse(
                listOf(GeoConstraint(country = null, stateOrProvince = StateOrProvince.CAN_BC)),
            )
        }.isIllegalArgumentException("Country code must be provided in geo restriction")
    }

    @Test
    fun `throws when country code is not recognized`() {
        assertThatThrownBy {
            ProductGeoRestrictionKeyParser.parse(
                listOf(GeoConstraint(country = ISO3166Alpha3.ISO3166ALPHA3_UNKNOWN)),
            )
        }.isIllegalArgumentException("Invalid country code: ISO3166ALPHA3_UNKNOWN")
    }

    @Test
    fun `throws when the same restriction is duplicated`() {
        val duplicateConstraints = listOf(
            GeoConstraint(country = Country.CAN.iso3166alpha3, stateOrProvince = StateOrProvince.CAN_BC),
            GeoConstraint(country = Country.CAN.iso3166alpha3, stateOrProvince = StateOrProvince.CAN_BC),
        )

        assertThatThrownBy {
            ProductGeoRestrictionKeyParser.parse(duplicateConstraints)
        }.isIllegalArgumentException(
            "Duplicate geo restrictions are not allowed. Found 2 restrictions but only 1 unique.",
        )
    }

    @Test
    fun `does not treat country and state-level restrictions for the same country as duplicates`() {
        val keys = ProductGeoRestrictionKeyParser.parse(
            listOf(
                GeoConstraint(country = Country.CAN.iso3166alpha3),
                GeoConstraint(country = Country.CAN.iso3166alpha3, stateOrProvince = StateOrProvince.CAN_BC),
            ),
        )

        assertThat(keys).containsExactlyInAnyOrder(
            RestrictionKey(Country.CAN, null),
            RestrictionKey(Country.CAN, StateOrProvince.CAN_BC),
        )
    }
}
