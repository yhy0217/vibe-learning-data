package com.faire.catalogs.products.validation

import com.faire.catalogs.products.validation.service.ProductOptionsCountValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.localization.NoopStringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.PRODUCT_NEEDS_AT_LEAST_ONE_OPTION
import com.faire.product.exceptions.ProductValidationException.Type.PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_OPTION
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS)
internal class ProductOptionsCountValidatorTest {

    private val validator = ProductOptionsCountValidator(NoopStringTranslator()).testProxy()

    /**
     * Ideally the tests in this class should only be validating the effect of updating option counts on products.
     * However, because the [ProductOptionsCountValidator] is currently checking the lifecycle state as well, we need to
     * pass the lifecycle state in the [BrandProductUpdate] to get the expected results.
     */
    @Test
    fun `empty result if the product has at least one option`() {
        // given
        val productUpdate = BrandProductUpdate(
            lifecycleState = PUBLISHED,
            options = listOf(BrandProductOptionUpdate()),
        )

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `empty result if the product is SOFT_DELETED`() {
        // given
        val productUpdate = BrandProductUpdate(
            lifecycleState = SOFT_DELETED,
            options = listOf(),
        )

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `non-empty result if the product is in a state that requires options`() {
        assertThat(Product.LifecycleState.entries - SOFT_DELETED).allSatisfy { lifecycleState ->
            // given
            val productUpdate = BrandProductUpdate(
                lifecycleState = lifecycleState,
                options = listOf(),
            )

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

            // then
            assertThat(errors).singleElement().satisfies { assertError(it, lifecycleState) }
        }
    }

    @Test
    fun `specific FieldMask - empty result if options are not being updated`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::name).withValue("new name")
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `specific FieldMask - empty result if the options count is valid`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::options).withValue(listOf(BrandProductOptionUpdate()))
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `specific FieldMask - non-empty result if the product is being moved to a state that requires options`() {
        assertThat(Product.LifecycleState.entries - SOFT_DELETED).allSatisfy { lifecycleState ->
            // given
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .addProperty(BrandProductUpdate::options).withValue(listOf())
                .build()

            // when
            val errors = validator.validate(productUpdate, FieldMaskTree.create(updateMask))

            // then
            assertThat(errors).singleElement().satisfies { assertError(it, lifecycleState) }
        }
    }

    private fun assertError(error: ProductValidationException, lifecycleState: Product.LifecycleState) {
        assertThat(error.fieldName).isEqualTo("options")
        if (lifecycleState == PUBLISHED) {
            assertThat(error.type).isEqualTo(PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_OPTION)
            assertThat(error.debugMessage).isEqualTo(PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_OPTION.localizationKey)
        } else {
            assertThat(error.type).isEqualTo(PRODUCT_NEEDS_AT_LEAST_ONE_OPTION)
            assertThat(error.debugMessage).isEqualTo(PRODUCT_NEEDS_AT_LEAST_ONE_OPTION.localizationKey)
        }
    }
}
