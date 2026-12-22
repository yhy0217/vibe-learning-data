package com.faire.catalogs.products

import com.faire.catalogs.products.service.ProductUpdateRecomputationClassifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.google.protobuf.faire.FieldMask
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductUpdateRecomputationClassifierTest {
    @Test
    fun `safe product fields skip product state recomputation`() {
        val productUpdate = productUpdate(
            BrandProductUpdate::description.name,
            BrandProductUpdate::images.name,
            BrandProductUpdate::attributeValues.name,
        )

        assertThat(ProductUpdateRecomputationClassifier.requiresProductStateRecomputation(productUpdate))
            .isFalse()
    }

    @Test
    fun `safe option fields skip product state recomputation`() {
        val productUpdate = productUpdate(
            BrandProductUpdate::options.name,
            options = listOf(optionUpdate(BrandProductOptionUpdate::gtin.name)),
        )

        assertThat(ProductUpdateRecomputationClassifier.requiresProductStateRecomputation(productUpdate))
            .isFalse()
    }

    @Test
    fun `availability and orderability product fields require product state recomputation`() {
        val relevantProductFields = listOf(
            BrandProductUpdate::allowSalesWhenOutOfStock.name,
            BrandProductUpdate::expectedShipDate.name,
            BrandProductUpdate::expectedShipWindowDays.name,
            BrandProductUpdate::keepActivePastOrderByDate.name,
            BrandProductUpdate::lifecycleState.name,
            BrandProductUpdate::minOrderQuantity.name,
            BrandProductUpdate::orderByDate.name,
            BrandProductUpdate::perStyleMinOrderQuantity.name,
            BrandProductUpdate::preorderable.name,
            BrandProductUpdate::state.name,
            BrandProductUpdate::unitMultiplier.name,
        )

        for (field in relevantProductFields) {
            assertThat(ProductUpdateRecomputationClassifier.requiresProductStateRecomputation(productUpdate(field)))
                .describedAs(field)
                .isTrue()
        }
    }

    @Test
    fun `inventory and orderability option fields require product state recomputation`() {
        val relevantOptionFields = listOf(
            BrandProductOptionUpdate::availableUnits.name,
            BrandProductOptionUpdate::backorderedUntilDate.name,
            BrandProductOptionUpdate::expectedShipDate.name,
            BrandProductOptionUpdate::expectedShipWindowDays.name,
            BrandProductOptionUpdate::lifecycleState.name,
            BrandProductOptionUpdate::orderabilityType.name,
            BrandProductOptionUpdate::state.name,
            BrandProductOptionUpdate::stopSellingAt.name,
            BrandProductOptionUpdate::variations.name,
        )

        for (field in relevantOptionFields) {
            val productUpdate = productUpdate(
                BrandProductUpdate::options.name,
                options = listOf(optionUpdate(field)),
            )

            assertThat(ProductUpdateRecomputationClassifier.requiresProductStateRecomputation(productUpdate))
                .describedAs(field)
                .isTrue()
        }
    }

    @Test
    fun `broad and unknown product updates require product state recomputation`() {
        assertThat(ProductUpdateRecomputationClassifier.requiresProductStateRecomputation(productUpdate()))
            .isTrue()
        assertThat(ProductUpdateRecomputationClassifier.requiresProductStateRecomputation(productUpdate("unknownField")))
            .isTrue()
    }

    @Test
    fun `broad option updates option creates and unknown option fields require product state recomputation`() {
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

        assertThat(ProductUpdateRecomputationClassifier.requiresProductStateRecomputation(broadOptionUpdate))
            .isTrue()
        assertThat(ProductUpdateRecomputationClassifier.requiresProductStateRecomputation(optionCreate))
            .isTrue()
        assertThat(ProductUpdateRecomputationClassifier.requiresProductStateRecomputation(unknownOptionField))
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
