package com.faire.catalogs.products.validation

import com.faire.catalogs.products.validation.service.DisplayProductValidator
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.localization.NoopStringTranslator
import com.faire.product.ProductCreationSource
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.INVALID_DISPLAY_PRODUCT
import com.faire.proto.data.Product.CreatedBy.BRAND
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_FREE_MERCHANDISING_DISPLAY
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.MerchandisingType.DISPLAY
import com.faire.proto.data.Product.MerchandisingType.REGULAR
import com.faire.proto.data.Product.State.DELETED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class DisplayProductValidatorTest {
    private val validator = DisplayProductValidator(NoopStringTranslator()).testProxy()

    @Test
    fun `empty result if merchandisingType is not being updated`() {
        // update lifecycleState and unitMultiplier
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::unitMultiplier).withValue(5)
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .build()
        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `empty result if lifecycleState is not being updated`() {
        // update merchandisingType and unitMultiplier
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::unitMultiplier).withValue(5)
            .addProperty(BrandProductUpdate::merchandisingType).withValue(DISPLAY)
            .build()
        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `empty result if unitMultipler is not being updated`() {
        // update merchandisingType and lifecycleState
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::merchandisingType).withValue(DISPLAY)
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .build()
        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `empty result if the merchandisingType is not DISPLAY`() {
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::merchandisingType).withValue(REGULAR)
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::unitMultiplier).withValue(2)
            .build()
        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask))).isEmpty()

        val productUpdate = BrandProductUpdate(unitMultiplier = 2, merchandisingType = REGULAR)
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `error is returned if the state is not DELETED`() {
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::merchandisingType).withValue(DISPLAY)
            .addProperty(BrandProductUpdate::lifecycleState).withValue(SOFT_DELETED)
            .addProperty(BrandProductUpdate::unitMultiplier).withValue(2)
            .addProperty(BrandProductUpdate::state).withValue(FOR_SALE)
            .build()

        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask)))
            .singleElement().satisfies { assertError(it) }

        val productUpdate = BrandProductUpdate(
            unitMultiplier = 2,
            merchandisingType = DISPLAY,
            state = FOR_SALE,
            lifecycleState = SOFT_DELETED,
        )

        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields()))
            .singleElement().satisfies { assertError(it) }
    }

    @Test
    fun `error is returned if the lifecycleState is not SOFT_DELETED`() {
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::merchandisingType).withValue(DISPLAY)
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::unitMultiplier).withValue(2)
            .addProperty(BrandProductUpdate::state).withValue(DELETED)
            .build()

        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask)))
            .singleElement().satisfies { assertError(it) }

        val productUpdate = BrandProductUpdate(
            unitMultiplier = 2,
            merchandisingType = DISPLAY,
            state = DELETED,
            lifecycleState = PUBLISHED,
        )

        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields()))
            .singleElement().satisfies { assertError(it) }
    }

    @Test
    fun `error is returned if the unitMultiplier is not 1`() {
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::merchandisingType).withValue(DISPLAY)
            .addProperty(BrandProductUpdate::lifecycleState).withValue(SOFT_DELETED)
            .addProperty(BrandProductUpdate::unitMultiplier).withValue(2)
            .addProperty(BrandProductUpdate::state).withValue(DELETED)
            .build()

        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask)))
            .singleElement().satisfies { assertError(it) }

        val productUpdate = BrandProductUpdate(
            unitMultiplier = 2,
            merchandisingType = DISPLAY,
            state = DELETED,
            lifecycleState = SOFT_DELETED,
        )

        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields()))
            .singleElement().satisfies { assertError(it) }
    }

    @Test
    fun `error is returned if the createdWith is not BRAND_PORTAL_FREE_MERCHANDISING_DISPLAY`() {
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::merchandisingType).withValue(DISPLAY)
            .addProperty(BrandProductUpdate::lifecycleState).withValue(SOFT_DELETED)
            .addProperty(BrandProductUpdate::unitMultiplier).withValue(1)
            .addProperty(BrandProductUpdate::state).withValue(DELETED)
            .build()

        assertThat(
            validator.validate(
                productUpdate = productUpdateWithMask,
                updateMask = FieldMaskTree.create(updateMask),
                productCreationSource = ProductCreationSource(
                    createdWith = BRAND_PORTAL_SINGLE_PRODUCT,
                    createdBy = BRAND,
                    createdByUserToken = "u_123".toToken(),

                ),
            ),
        ).singleElement().satisfies { assertError(it) }

        val productUpdate = BrandProductUpdate(
            unitMultiplier = 1,
            merchandisingType = DISPLAY,
            state = DELETED,
            lifecycleState = SOFT_DELETED,
        )

        assertThat(
            validator.validate(
                productUpdate = productUpdate,
                updateMask = FieldMaskTree.allFields(),
                productCreationSource = ProductCreationSource(
                    createdWith = BRAND_PORTAL_SINGLE_PRODUCT,
                    createdBy = BRAND,
                    createdByUserToken = "u_123".toToken(),
                ),
            ),
        ).singleElement().satisfies { assertError(it) }
    }

    @Test
    fun `empty result if the request is valid`() {
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::merchandisingType).withValue(DISPLAY)
            .addProperty(BrandProductUpdate::lifecycleState).withValue(SOFT_DELETED)
            .addProperty(BrandProductUpdate::unitMultiplier).withValue(1)
            .addProperty(BrandProductUpdate::state).withValue(DELETED)
            .build()

        assertThat(
            validator.validate(
                productUpdate = productUpdateWithMask,
                updateMask = FieldMaskTree.create(updateMask),
                productCreationSource = ProductCreationSource(
                    createdWith = BRAND_PORTAL_FREE_MERCHANDISING_DISPLAY,
                    createdBy = BRAND,
                    createdByUserToken = "u_123".toToken(),
                ),
            ),
        ).isEmpty()

        val productUpdate = BrandProductUpdate(
            unitMultiplier = 1,
            merchandisingType = DISPLAY,
            state = DELETED,
            lifecycleState = SOFT_DELETED,
        )

        assertThat(
            validator.validate(
                productUpdate = productUpdate,
                updateMask = FieldMaskTree.allFields(),
                productCreationSource = ProductCreationSource(
                    createdWith = BRAND_PORTAL_FREE_MERCHANDISING_DISPLAY,
                    createdBy = BRAND,
                    createdByUserToken = "u_123".toToken(),
                ),
            ),
        ).isEmpty()
    }

    private fun assertError(
        error: ProductValidationException,
    ) {
        with(error) {
            assertThat(type).isEqualTo(INVALID_DISPLAY_PRODUCT)
            assertThat(fieldName).isEqualTo("merchandisingType")
        }
    }
}
