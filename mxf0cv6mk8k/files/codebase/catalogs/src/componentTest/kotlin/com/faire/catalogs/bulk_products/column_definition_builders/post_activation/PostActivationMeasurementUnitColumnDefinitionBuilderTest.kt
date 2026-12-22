package com.faire.catalogs.bulk_products.column_definition_builders.post_activation

import com.faire.address.Country
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationMeasurementUnitColumnDefinitionBuilder
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.xlsx.columns.filters.ExportColumnFilters
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private object PostActivationMeasurementUnitColumnDefinitionBuilderTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PostActivationMeasurementUnitColumnDefinitionBuilderTest {
    @MiskTestModule
    private val module = PostActivationMeasurementUnitColumnDefinitionBuilderTestModule

    @Inject
    private lateinit var measurementUnitColumnDefinitionBuilder: PostActivationMeasurementUnitColumnDefinitionBuilder

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var actionScoper: ActionScoper

    @Test
    fun `when building columns, values should be correctly ordered based on brand's country`() {
        assertMetricOrientedUnitsForBrand(brandBuilderProvider.get().setBasedIn(Country.FRA).build().token)
        assertMetricOrientedUnitsForBrand(brandBuilderProvider.get().setBasedIn(Country.DEU).build().token)
        assertMetricOrientedUnitsForBrand(brandBuilderProvider.get().setBasedIn(Country.ITA).build().token)

        assertImperialOrientedUnitsForBrand(brandBuilderProvider.get().setBasedIn(Country.USA).build().token)
        assertImperialOrientedUnitsForBrand(brandBuilderProvider.get().setBasedIn(Country.CAN).build().token)
    }

    @Test
    fun `when building columns and no brand token provided, will default to metric-based`() {
        assertMetricOrientedUnitsForBrand(brandToken = null)
    }

    private fun assertMetricOrientedUnitsForBrand(brandToken: Token<BRAND>?) {
        val dimensionsUnitPermissibleValues = getColumnDefinitionPermissibleValues(ITEM_DIMENSIONS_UNIT, brandToken)
        val weightUnitPermissibleValues = getColumnDefinitionPermissibleValues(ITEM_WEIGHT_UNIT, brandToken)

        assertThat(dimensionsUnitPermissibleValues).containsExactly("cm", "in")
        assertThat(weightUnitPermissibleValues).containsExactly("kg", "g", "lb", "oz")
    }

    private fun assertImperialOrientedUnitsForBrand(brandToken: Token<BRAND>?) {
        val dimensionsUnitPermissibleValues = getColumnDefinitionPermissibleValues(ITEM_DIMENSIONS_UNIT, brandToken)
        val weightUnitPermissibleValues = getColumnDefinitionPermissibleValues(ITEM_WEIGHT_UNIT, brandToken)

        assertThat(dimensionsUnitPermissibleValues).containsExactly("in", "cm")
        assertThat(weightUnitPermissibleValues).containsExactly("lb", "oz", "kg", "g")
    }

    private fun getColumnDefinitionPermissibleValues(
        columnIdentifier: ProductColumnIdentifier,
        brandToken: Token<BRAND>?,
    ): List<String> {
        return actionScoper.with(mapOf()) {
            measurementUnitColumnDefinitionBuilder.buildColumnDefinition(
                columnIdentifier,
                0,
                ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
            ).getPermissibleValues()!!.values
        }
    }
}
