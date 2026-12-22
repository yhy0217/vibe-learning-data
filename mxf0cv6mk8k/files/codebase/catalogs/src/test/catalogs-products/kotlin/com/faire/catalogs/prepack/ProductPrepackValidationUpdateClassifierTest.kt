package com.faire.catalogs.prepack

import com.faire.catalogs.prepack.service.ProductPrepackValidationUpdateClassifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.google.protobuf.faire.FieldMask
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PREPACKS)
internal class ProductPrepackValidationUpdateClassifierTest {
    @Test
    fun `safe product fields skip published prepack validation`() {
        val productUpdate = productUpdate(
            BrandProductUpdate::description.name,
            BrandProductUpdate::images.name,
            BrandProductUpdate::attributeValues.name,
        )

        assertThat(ProductPrepackValidationUpdateClassifier.requiresPublishedPrepackValidation(productUpdate))
            .isFalse()
    }

    @Test
    fun `safe option fields skip published prepack validation`() {
        val productUpdate = productUpdate(
            BrandProductUpdate::options.name,
            options = listOf(optionUpdate(BrandProductOptionUpdate::availableUnits.name)),
        )

        assertThat(ProductPrepackValidationUpdateClassifier.requiresPublishedPrepackValidation(productUpdate))
            .isFalse()
    }

    @Test
    fun `prepack-relevant product fields require published prepack validation`() {
        val relevantProductFields = listOf(
            BrandProductUpdate::allowSalesWhenOutOfStock.name,
            BrandProductUpdate::customizations.name,
            BrandProductUpdate::expectedShipDate.name,
            BrandProductUpdate::expectedShipWindowDays.name,
            BrandProductUpdate::keepActivePastOrderByDate.name,
            BrandProductUpdate::lifecycleState.name,
            BrandProductUpdate::orderByDate.name,
            BrandProductUpdate::preorderable.name,
            BrandProductUpdate::state.name,
            BrandProductUpdate::testerPrices.name,
            BrandProductUpdate::variationMap.name,
        )

        for (field in relevantProductFields) {
            assertThat(ProductPrepackValidationUpdateClassifier.requiresPublishedPrepackValidation(productUpdate(field)))
                .describedAs(field)
                .isTrue()
        }
    }

    @Test
    fun `prepack-relevant option fields require published prepack validation`() {
        val relevantOptionFields = listOf(
            BrandProductOptionUpdate::backorderedUntilDate.name,
            BrandProductOptionUpdate::expectedShipDate.name,
            BrandProductOptionUpdate::expectedShipWindowDays.name,
            BrandProductOptionUpdate::hasTesters.name,
            BrandProductOptionUpdate::lifecycleState.name,
            BrandProductOptionUpdate::orderabilityType.name,
            BrandProductOptionUpdate::prices.name,
            BrandProductOptionUpdate::state.name,
            BrandProductOptionUpdate::stopSellingAt.name,
            BrandProductOptionUpdate::variations.name,
        )

        for (field in relevantOptionFields) {
            val productUpdate = productUpdate(
                BrandProductUpdate::options.name,
                options = listOf(optionUpdate(field)),
            )

            assertThat(ProductPrepackValidationUpdateClassifier.requiresPublishedPrepackValidation(productUpdate))
                .describedAs(field)
                .isTrue()
        }
    }

    @Test
    fun `broad and unknown product updates require published prepack validation`() {
        assertThat(ProductPrepackValidationUpdateClassifier.requiresPublishedPrepackValidation(productUpdate()))
            .isTrue()
        assertThat(ProductPrepackValidationUpdateClassifier.requiresPublishedPrepackValidation(productUpdate("unknownField")))
            .isTrue()
    }

    @Test
    fun `broad option updates option creates and unknown option fields require published prepack validation`() {
        val broadOptionUpdate = productUpdate(
            BrandProductUpdate::options.name,
            options = listOf(optionUpdate()),
        )
        val optionCreate = productUpdate(
            BrandProductUpdate::options.name,
            options = listOf(optionUpdate(BrandProductOptionUpdate::brandCode.name, token = null)),
        )
        val unknownOptionField = productUpdate(
            BrandProductUpdate::options.name,
            options = listOf(optionUpdate("unknownField")),
        )

        assertThat(ProductPrepackValidationUpdateClassifier.requiresPublishedPrepackValidation(broadOptionUpdate))
            .isTrue()
        assertThat(ProductPrepackValidationUpdateClassifier.requiresPublishedPrepackValidation(optionCreate))
            .isTrue()
        assertThat(ProductPrepackValidationUpdateClassifier.requiresPublishedPrepackValidation(unknownOptionField))
            .isTrue()
    }

    private fun productUpdate(
        vararg paths: String,
        options: List<BrandProductOptionUpdate> = listOf(),
    ): BrandProductUpdate {
        return BrandProductUpdate(
            updateMask = FieldMask(paths = paths.toList()),
            options = options,
        )
    }

    private fun optionUpdate(
        vararg paths: String,
        token: String? = "po_test",
    ): BrandProductOptionUpdate {
        return BrandProductOptionUpdate(
            token = token,
            updateMask = FieldMask(paths = paths.toList()),
        )
    }
}
