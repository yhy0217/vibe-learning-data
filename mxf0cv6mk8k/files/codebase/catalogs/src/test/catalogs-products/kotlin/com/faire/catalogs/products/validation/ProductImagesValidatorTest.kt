package com.faire.catalogs.products.validation

import com.faire.catalogs.products.service.ProductValidator.ValidationFor.PRE_UPDATE
import com.faire.catalogs.products.validation.service.ProductImagesValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.localization.NoopStringTranslator
import com.faire.product.exceptions.ProductValidationException.Type.PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_IMAGE
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS)
internal class ProductImagesValidatorTest {

    private val validator = ProductImagesValidator(NoopStringTranslator()).testProxy()

    @Test
    fun `empty result if the product is not PUBLISHED`() {
        // given
        assertThat(Product.LifecycleState.entries - PUBLISHED).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(lifecycleState = lifecycleState)

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
        }
    }

    @Test
    fun `empty result if the validationFor is PRE_UPDATE`() {
        // given
        val productUpdate = BrandProductUpdate(lifecycleState = PUBLISHED)

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields(), PRE_UPDATE)).isEmpty()
    }

    @Test
    fun `empty result if a PUBLISHED product has at least one image`() {
        // given
        val productUpdate = BrandProductUpdate(
            lifecycleState = PUBLISHED,
            images = listOf(Image()),
        )

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `error if a PUBLISHED product doesn't contain at least one image`() {
        // given
        val productUpdate = BrandProductUpdate(lifecycleState = PUBLISHED)

        // then
        val errors = validator.validate(productUpdate, FieldMaskTree.allFields())
        assertThat(errors).singleElement().satisfies { error ->
            assertThat(error.fieldName).isEqualTo("images")
            assertThat(error.type).isEqualTo(PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_IMAGE)
        }
    }

    @Test
    fun `specific FieldMask - empty result if the lifecycle state is not being updated`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::name).withValue("new name")
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `specific FieldMask - empty result if the product is not PUBLISHED`() {
        // given
        assertThat(Product.LifecycleState.entries - PUBLISHED).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .build()

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
        }
    }

    @Test
    fun `specific FieldMask - empty result if the product images are not being updated`() {
        // given - product is PUBLISHED but its images are not being updated
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `specific FieldMask - empty result if the validation is PRE_UPDATE`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::images).withValue(listOf())
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask), PRE_UPDATE)).isEmpty()
    }

    @Test
    fun `specific FieldMask - empty result if the images is not empty`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::images).withValue(listOf(Image()))
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `specific FieldMask - error is returned if a PUBLISHED product doesn't contain any image`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::images).withValue(listOf())
            .build()

        // then
        val errors = validator.validate(productUpdate, FieldMaskTree.create(updateMask))
        assertThat(errors).singleElement().satisfies { error ->
            assertThat(error.fieldName).isEqualTo("images")
            assertThat(error.type).isEqualTo(PUBLISHED_PRODUCT_NEEDS_AT_LEAST_ONE_IMAGE)
        }
    }
}
