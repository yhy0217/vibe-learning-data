package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.catalogs.products.service.ProductGeoRestrictionsRequestValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.StateOrProvince
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class ProductGeoRestrictionsRequestValidatorTest {
    @Test
    fun `accepts a country-wide restriction`() {
        assertThatCode {
            ProductGeoRestrictionsRequestValidator.validate(listOf(GeoConstraint(country = ISO3166Alpha3.USA)))
        }.doesNotThrowAnyException()
    }

    @Test
    fun `accepts a state that belongs to the country`() {
        assertThatCode {
            ProductGeoRestrictionsRequestValidator.validate(
                listOf(GeoConstraint(country = ISO3166Alpha3.USA, stateOrProvince = StateOrProvince.USA_CA)),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `accepts an empty list, which clears all restrictions`() {
        assertThatCode { ProductGeoRestrictionsRequestValidator.validate(listOf()) }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects a state that belongs to a different country`() {
        assertThatThrownBy {
            ProductGeoRestrictionsRequestValidator.validate(
                listOf(GeoConstraint(country = ISO3166Alpha3.USA, stateOrProvince = StateOrProvince.CAN_ON)),
            )
        }.isBadRequest("State CAN_ON does not belong to country USA")
    }

    @Test
    fun `rejects a missing country`() {
        assertThatThrownBy {
            ProductGeoRestrictionsRequestValidator.validate(
                listOf(GeoConstraint(stateOrProvince = StateOrProvince.USA_CA)),
            )
        }.isBadRequest("country is required on each geo restriction")
    }

    @Test
    fun `rejects countryGroup, which the write path would otherwise silently ignore`() {
        assertThatThrownBy {
            ProductGeoRestrictionsRequestValidator.validate(
                listOf(GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION)),
            )
        }.isBadRequest("countryGroup is not supported on geo restrictions; set country instead")
    }

    @Test
    fun `rejects duplicate restrictions`() {
        assertThatThrownBy {
            ProductGeoRestrictionsRequestValidator.validate(
                listOf(
                    GeoConstraint(country = ISO3166Alpha3.USA, stateOrProvince = StateOrProvince.USA_CA),
                    GeoConstraint(country = ISO3166Alpha3.USA, stateOrProvince = StateOrProvince.USA_CA),
                ),
            )
        }.isBadRequest("Cannot specify duplicate geo restrictions")
    }

    @Test
    fun `treats a country and one of its states as distinct restrictions`() {
        assertThatCode {
            ProductGeoRestrictionsRequestValidator.validate(
                listOf(
                    GeoConstraint(country = ISO3166Alpha3.USA),
                    GeoConstraint(country = ISO3166Alpha3.USA, stateOrProvince = StateOrProvince.USA_CA),
                ),
            )
        }.doesNotThrowAnyException()
    }
}
