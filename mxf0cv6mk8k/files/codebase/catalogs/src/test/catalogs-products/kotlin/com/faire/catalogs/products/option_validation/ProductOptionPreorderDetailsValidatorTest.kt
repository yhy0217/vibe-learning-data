package com.faire.catalogs.products.option_validation

import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ProductUpdateDetails
import com.faire.catalogs.products.option_validation.service.ProductOptionPreorderDetailsValidator
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.core.time.TestClock
import com.faire.localization.NoopStringTranslator
import com.faire.product.exceptions.ProductValidationException.Type.PRE_ORDERABLE_CANNOT_BE_BACKORDERED
import com.faire.product.exceptions.ProductValidationException.Type.PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val DEFAULT_PRODUCT_UPDATE_DETAILS = ProductUpdateDetails(
    brandToken = "b_123".toToken(),
    preorderable = true,
    lifecycleState = Product.LifecycleState.PUBLISHED,
    merchandisingType = Product.MerchandisingType.REGULAR,
    state = null,
    keepActivePastOrderByDate = null,
)

private val DEFAULT_PRODUCT_OPTION_UPDATE = BrandProductOptionUpdate(
    orderabilityType = ProductOption.OrderabilityType.PREORDER,
    lifecycleState = Product.LifecycleState.PUBLISHED,
)

private val ALL_PRODUCT_OPTION_FIELDS_MASK = FieldMaskTree.allFields<BrandProductOptionUpdate>()
private val ALL_PRODUCT_FIELDS_MASK = FieldMaskTree.allFields<BrandProductUpdate>()

@TagProductArea(ProductArea.PREORDERS)
internal class ProductOptionPreorderDetailsValidatorTest {
    private val validator = ProductOptionPreorderDetailsValidator(NoopStringTranslator()).testProxy()
    private val clock = TestClock()

    @Test
    fun `should skip validation if product option is not a preorder`() {
        val errors = validator.validate(
            productOptionUpdate =
            DEFAULT_PRODUCT_OPTION_UPDATE.copy(orderabilityType = ProductOption.OrderabilityType.IMMEDIATE),
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should skip validation if lifecycleState is not in product update mask`() {
        val (productUpdate, productUpdateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::preorderable).withValue(true)
            .build()

        val errors = validator.validate(
            productOptionUpdate = DEFAULT_PRODUCT_OPTION_UPDATE,
            productUpdateDetails = ProductUpdateDetails(
                brandToken = "b_123".toToken(),
                preorderable = productUpdate.preorderable,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                merchandisingType = DEFAULT_PRODUCT_UPDATE_DETAILS.merchandisingType,
                state = null,
                keepActivePastOrderByDate = null,
            ),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = FieldMaskTree.create(productUpdateMask),
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should skip validation if product lifecycleState is DRAFT`() {
        val errors = validator.validate(
            productOptionUpdate = DEFAULT_PRODUCT_OPTION_UPDATE,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS.copy(lifecycleState = Product.LifecycleState.DRAFT),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should skip validation if product merchandisingType is CUSTOM`() {
        val errors = validator.validate(
            productOptionUpdate = DEFAULT_PRODUCT_OPTION_UPDATE,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS.copy(
                merchandisingType = Product.MerchandisingType.CUSTOM,
            ),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should skip validation if product option lifecycleState is DRAFT`() {
        val errors = validator.validate(
            productOptionUpdate = DEFAULT_PRODUCT_OPTION_UPDATE.copy(
                lifecycleState = Product.LifecycleState.DRAFT,
            ),
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should throw PRE_ORDERABLE_CANNOT_BE_BACKORDERED if backorderedUntilDate is set`() {
        val productOptionUpdate = DEFAULT_PRODUCT_OPTION_UPDATE.copy(
            backorderedUntilDate = clock.currentTimeMillis(),
            expectedShipDate = clock.currentTimeMillis(),
        )

        assertThat(
            validator.validate(
                productOptionUpdate = productOptionUpdate,
                productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
                productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
                productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            ),
        ).singleElement().satisfies { error ->
            with(error) {
                assertThat(type).isEqualTo(PRE_ORDERABLE_CANNOT_BE_BACKORDERED)
                assertThat(debugMessage).isEqualTo(PRE_ORDERABLE_CANNOT_BE_BACKORDERED.localizationKey)
            }
        }
    }

    @Test
    fun `should not add PRE_ORDERABLE_CANNOT_BE_BACKORDERED error if backorderedUntilDate is not in mask`() {
        val productOptionUpdate = DEFAULT_PRODUCT_OPTION_UPDATE.copy(
            backorderedUntilDate = clock.currentTimeMillis(),
            expectedShipDate = clock.currentTimeMillis(),
        )
        val (productOptionUpdateWithoutBackordered, productOptionUpdateMask) =
            MessageWithUpdateMaskBuilder(productOptionUpdate)
                .addProperty(BrandProductOptionUpdate::expectedShipDate).withValue(productOptionUpdate.expectedShipDate)
                .build()

        assertThat(
            validator.validate(
                productOptionUpdate = productOptionUpdateWithoutBackordered,
                productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
                productOptionUpdateMask = FieldMaskTree.create(productOptionUpdateMask),
                productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            ),
        ).isEmpty()
    }

    @Test
    fun `should throw PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE if expectedShipDate is not set`() {
        val productOptionUpdate = DEFAULT_PRODUCT_OPTION_UPDATE.copy(
            expectedShipDate = null,
        )
        assertThat(
            validator.validate(
                productOptionUpdate = productOptionUpdate,
                productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
                productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
                productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            ),
        ).singleElement().satisfies { error ->
            with(error) {
                assertThat(type).isEqualTo(PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE)
                assertThat(debugMessage).isEqualTo(PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE.localizationKey)
            }
        }
    }

    @Test
    fun `should not add PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE error if expectedShipDate is not in mask`() {
        val productOptionUpdate = DEFAULT_PRODUCT_OPTION_UPDATE.copy(
            expectedShipDate = null,
        )
        val (productOptionUpdateWithoutExpectedDate, productOptionUpdateMask) =
            MessageWithUpdateMaskBuilder(productOptionUpdate)
                .addProperty(BrandProductOptionUpdate::lifecycleState).withValue(Product.LifecycleState.PUBLISHED)
                .build()

        assertThat(
            validator.validate(
                productOptionUpdate = productOptionUpdateWithoutExpectedDate,
                productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
                productOptionUpdateMask = FieldMaskTree.create(productOptionUpdateMask),
                productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            ),
        ).isEmpty()
    }

    @Test
    fun `should pass validation if all conditions are met`() {
        val productOptionUpdate = DEFAULT_PRODUCT_OPTION_UPDATE.copy(
            expectedShipDate = clock.currentTimeMillis(),
            backorderedUntilDate = null,
        )

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).isEmpty()
    }
}
