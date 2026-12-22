package com.faire.catalogs.bulk_products

import com.faire.address.Country
import com.faire.catalogs.bulk_products.service.BrandMeasurementUnitSystem
import com.faire.catalogs.bulk_products.service.BrandMeasurementUnitSystem.IMPERIAL
import com.faire.catalogs.bulk_products.service.BrandMeasurementUnitSystem.METRIC
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandMeasurementUnitSystemTest {
    @Test
    fun `ofCountry returns IMPERIAL for USA and Canada`() {
        assertThat(BrandMeasurementUnitSystem.ofCountry(Country.USA)).isEqualTo(IMPERIAL)
        assertThat(BrandMeasurementUnitSystem.ofCountry(Country.CAN)).isEqualTo(IMPERIAL)
    }

    @Test
    fun `ofCountry returns METRIC for every other country and for a null country`() {
        assertThat(BrandMeasurementUnitSystem.ofCountry(Country.GBR)).isEqualTo(METRIC)
        assertThat(BrandMeasurementUnitSystem.ofCountry(Country.FRA)).isEqualTo(METRIC)
        assertThat(BrandMeasurementUnitSystem.ofCountry(null)).isEqualTo(METRIC)
    }
}
