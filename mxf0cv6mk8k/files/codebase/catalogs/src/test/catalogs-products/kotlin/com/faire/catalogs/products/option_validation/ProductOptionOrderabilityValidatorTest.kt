package com.faire.catalogs.products.option_validation

import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ProductUpdateDetails
import com.faire.catalogs.products.option_validation.service.ProductOptionOrderabilityValidator
import com.faire.catalogs.products.service.ProductUpdateRecomputationClassifier
import com.faire.catalogs.products.service.ProductValidator
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.core.time.TestClock
import com.faire.core.time.timeAtStartOfDay
import com.faire.localization.NoopStringTranslator
import com.faire.preorder.PreorderConstants
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.google.protobuf.faire.FieldMask
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val OPTION_TOKEN = "po_123"
private val ALL_PRODUCT_OPTION_FIELDS_MASK = FieldMaskTree.allFields<BrandProductOptionUpdate>()
private val ALL_PRODUCT_FIELDS_MASK = FieldMaskTree.allFields<BrandProductUpdate>()

@TagProductArea(ProductArea.PRODUCTS)
internal class ProductOptionOrderabilityValidatorTest {
    private val clock = TestClock()
    private val stringTranslator = NoopStringTranslator()
    private val validator = ProductOptionOrderabilityValidator(clock, stringTranslator).testProxy()

    @Test
    fun `should skip validation if product lifecycleState not in mask`() {
        val (_, productUpdateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            // lifecycleState not in mask
            .build()

        val errors = validator.validate(
            productOptionUpdate = getProductOptionUpdate(),
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = FieldMaskTree.create(productUpdateMask),
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should skip validation if product lifecycleState is DRAFT`() {
        val errors = validator.validate(
            productOptionUpdate = getProductOptionUpdate(),
            productUpdateDetails = getProductUpdateDetails(lifecycleState = Product.LifecycleState.DRAFT),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should skip validation if product option lifecycleState not in mask`() {
        val optionUpdate = getProductOptionUpdate()
        val (_, optionUpdateMaskProto) = MessageWithUpdateMaskBuilder(optionUpdate)
            // lifecycleState is NOT added
            .addProperty(BrandProductOptionUpdate::expectedShipDate).withValue(optionUpdate.expectedShipDate)
            .addProperty(BrandProductOptionUpdate::expectedShipWindowDays)
            .withValue(optionUpdate.expectedShipWindowDays)
            .addProperty(BrandProductOptionUpdate::stopSellingAt).withValue(optionUpdate.stopSellingAt)
            .build()

        val errors = validator.validate(
            productOptionUpdate = optionUpdate,
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = FieldMaskTree.create(optionUpdateMaskProto),
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should skip validation if product option expectedShipDate not in mask`() {
        val optionUpdate = getProductOptionUpdate()
        val (_, optionUpdateMaskProto) = MessageWithUpdateMaskBuilder(optionUpdate)
            .addProperty(BrandProductOptionUpdate::lifecycleState).withValue(optionUpdate.lifecycleState)
            // expectedShipDate is NOT added
            .addProperty(BrandProductOptionUpdate::expectedShipWindowDays)
            .withValue(optionUpdate.expectedShipWindowDays)
            .addProperty(BrandProductOptionUpdate::stopSellingAt).withValue(optionUpdate.stopSellingAt)
            .build()

        val errors = validator.validate(
            productOptionUpdate = optionUpdate,
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = FieldMaskTree.create(optionUpdateMaskProto),
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should skip validation if product option expectedShipWindowDays not in mask`() {
        val optionUpdate = getProductOptionUpdate()
        val (_, optionUpdateMaskProto) = MessageWithUpdateMaskBuilder(optionUpdate)
            .addProperty(BrandProductOptionUpdate::lifecycleState).withValue(optionUpdate.lifecycleState)
            .addProperty(BrandProductOptionUpdate::expectedShipDate).withValue(optionUpdate.expectedShipDate)
            // expectedShipWindowDays is NOT added
            .addProperty(BrandProductOptionUpdate::stopSellingAt).withValue(optionUpdate.stopSellingAt)
            .build()

        val errors = validator.validate(
            productOptionUpdate = optionUpdate,
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = FieldMaskTree.create(optionUpdateMaskProto),
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should skip validation if product option stopSellingAt not in mask`() {
        val optionUpdate = getProductOptionUpdate()
        val (_, optionUpdateMaskProto) = MessageWithUpdateMaskBuilder(optionUpdate)
            .addProperty(BrandProductOptionUpdate::lifecycleState).withValue(optionUpdate.lifecycleState)
            .addProperty(BrandProductOptionUpdate::expectedShipDate).withValue(optionUpdate.expectedShipDate)
            .addProperty(BrandProductOptionUpdate::expectedShipWindowDays)
            .withValue(optionUpdate.expectedShipWindowDays)
            // stopSellingAt is NOT added
            .build()

        val errors = validator.validate(
            productOptionUpdate = optionUpdate,
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = FieldMaskTree.create(optionUpdateMaskProto),
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should error if published and expected ship start date is in the past`() {
        val errors = validator.validate(
            productOptionUpdate =
            getProductOptionUpdate(expectedShipDate = clock.timeAtStartOfDay().minusDays(1).millis),
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).hasSize(2)
        assertThat(errors).first().satisfies { error ->
            with(error) {
                assertThat(type).isEqualTo(ProductValidationException.Type.EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST)
                assertThat(fieldName).isEqualTo("expectedShipDate")
            }
        }
        assertThat(errors).last().satisfies {
            assertThat(it.type).isEqualTo(ProductValidationException.Type.EXPECTED_SHIP_DATE_IS_BEFORE_ORDER_BY_DATE)
        }
    }

    @Test
    fun `should allow clearing expired ship date when transitioning from preorder to immediate`() {
        // The ExpiredProductPreorderDateJobHandler is designed to clean up products with expired preorder dates.
        // This job handler needs to clear expired ship dates without triggering validation errors
        val (productOptionUpdate, productOptionUpdateMask) = MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
            .addProperty(BrandProductOptionUpdate::lifecycleState).withValue(Product.LifecycleState.PUBLISHED)
            .addProperty(BrandProductOptionUpdate::expectedShipDate).withValue(null) // Clearing the expired date
            .addProperty(BrandProductOptionUpdate::expectedShipWindowDays).withValue(0)
            .addProperty(BrandProductOptionUpdate::stopSellingAt).withValue(null) // Also clearing expired order-by date
            .build()

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = FieldMaskTree.create(productOptionUpdateMask),
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )

        // Should pass even though the original product had expired dates
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should still error when setting new expired ship date`() {
        // This test ensures we still block users from setting new expired dates
        val (productOptionUpdate, productOptionUpdateMask) = MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
            .addProperty(BrandProductOptionUpdate::lifecycleState).withValue(Product.LifecycleState.PUBLISHED)
            .addProperty(BrandProductOptionUpdate::expectedShipDate).withValue(clock.timeAtStartOfDay().minusDays(1).millis) // Setting expired date
            .addProperty(BrandProductOptionUpdate::expectedShipWindowDays).withValue(7)
            .addProperty(BrandProductOptionUpdate::stopSellingAt).withValue(clock.timeAtStartOfDay().millis)
            .build()

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = FieldMaskTree.create(productOptionUpdateMask),
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )

        // Should still fail when setting expired dates
        assertThat(errors).hasSizeGreaterThan(0)
        assertThat(errors).anyMatch { error ->
            error.type == ProductValidationException.Type.EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST
        }
    }

    @Test
    fun `should allow clearing expired ship date specifically`() {
        // Test that we can clear an expired ship date without triggering EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST
        val (productOptionUpdate, productOptionUpdateMask) = MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
            .addProperty(BrandProductOptionUpdate::lifecycleState).withValue(Product.LifecycleState.PUBLISHED)
            .addProperty(BrandProductOptionUpdate::expectedShipDate).withValue(null) // Clearing the expired ship date
            .addProperty(BrandProductOptionUpdate::expectedShipWindowDays).withValue(0)
            .addProperty(BrandProductOptionUpdate::stopSellingAt).withValue(clock.timeAtStartOfDay().plusDays(1).millis) // Valid future date
            .build()

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = FieldMaskTree.create(productOptionUpdateMask),
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )

        // Should pass - no EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST error
        assertThat(errors).noneMatch { error ->
            error.type == ProductValidationException.Type.EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST
        }
    }

    @Test
    fun `should allow clearing expired order-by date specifically`() {
        // Test that we can clear an expired stopSellingAt without triggering ORDER_BY_DATE_IS_IN_THE_PAST
        val (productOptionUpdate, productOptionUpdateMask) = MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
            .addProperty(BrandProductOptionUpdate::lifecycleState).withValue(Product.LifecycleState.PUBLISHED)
            .addProperty(BrandProductOptionUpdate::expectedShipDate).withValue(clock.timeAtStartOfDay().plusDays(1).millis) // Valid future date
            .addProperty(BrandProductOptionUpdate::expectedShipWindowDays).withValue(7)
            .addProperty(BrandProductOptionUpdate::stopSellingAt).withValue(null) // Clearing the expired order-by date
            .build()

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = FieldMaskTree.create(productOptionUpdateMask),
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )

        // Should pass - no ORDER_BY_DATE_IS_IN_THE_PAST error
        assertThat(errors).noneMatch { error ->
            error.type == ProductValidationException.Type.ORDER_BY_DATE_IS_IN_THE_PAST
        }
    }

    @Test
    fun `should error if expected ship end date is too far in the future`() {
        val farFutureDate =
            clock.timeAtStartOfDay().plusYears(PreorderConstants.MAX_YEARS_IN_THE_FUTURE_PREORDER + 1).millis
        val errors = validator.validate(
            productOptionUpdate = getProductOptionUpdate(expectedShipDate = farFutureDate, expectedShipWindowDays = 1),
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).singleElement().satisfies {
            assertThat(it.type).isEqualTo(ProductValidationException.Type.EXPECTED_ENDING_SHIP_DATE_TOO_FAR_INTO_THE_FUTURE)
        }
    }

    @Test
    fun `should error if stopSellingAt is set and keepActivePastOrderByDate is true and in update mask`() {
        val errors = validator.validate(
            productOptionUpdate = getProductOptionUpdate(stopSellingAt = clock.timeAtStartOfDay().millis),
            productUpdateDetails = getProductUpdateDetails(keepActivePastOrderByDate = true),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).singleElement().satisfies {
            assertThat(it.type).isEqualTo(ProductValidationException.Type.CONFLICTING_ATTRIBUTES)
        }
    }

    @Test
    fun `should not error if stopSellingAt is set and keepActivePastOrderByDate is true but NOT in update mask`() {
        // Regression for FD-342338: SPE bulk editor sends stopSellingAt updates without keepActivePastOrderByDate
        // in the update mask. The stale proto value (true) must not block the update because the Calculator will
        // recompute keepActivePastOrderByDate from option state after the update succeeds.
        val productUpdateMaskWithoutKeepActive = FieldMaskTree.create<BrandProductUpdate>(
            FieldMaskBuilder<BrandProductUpdate>()
                .add(BrandProductUpdate::lifecycleState)
                .add(BrandProductUpdate::options)
                .build(), // keepActivePastOrderByDate intentionally absent
        )

        val errors = validator.validate(
            productOptionUpdate = getProductOptionUpdate(stopSellingAt = clock.timeAtStartOfDay().millis),
            productUpdateDetails = getProductUpdateDetails(keepActivePastOrderByDate = true),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = productUpdateMaskWithoutKeepActive,
        )
        assertThat(errors).noneMatch { it.type == ProductValidationException.Type.CONFLICTING_ATTRIBUTES }
    }

    @Test
    fun `should error if published and stopSellingAt is in the past`() {
        val errors = validator.validate(
            productOptionUpdate = getProductOptionUpdate(stopSellingAt = clock.timeAtStartOfDay().minusDays(1).millis),
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).singleElement().satisfies { error ->
            with(error) {
                assertThat(type).isEqualTo(ProductValidationException.Type.ORDER_BY_DATE_IS_IN_THE_PAST)
                assertThat(fieldName).isEqualTo("orderByDate")
            }
        }
    }

    @Test
    fun `should error if expected ship start date is before stopSellingAt`() {
        val errors = validator.validate(
            productOptionUpdate = getProductOptionUpdate(
                expectedShipDate = clock.timeAtStartOfDay().millis,
                stopSellingAt = clock.timeAtStartOfDay().plusDays(1).millis,
            ),
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).singleElement().satisfies {
            assertThat(it.type).isEqualTo(ProductValidationException.Type.EXPECTED_SHIP_DATE_IS_BEFORE_ORDER_BY_DATE)
        }
    }

    @Test
    fun `should error if expected ship end date is before expected ship start date`() {
        val errors = validator.validate(
            productOptionUpdate = getProductOptionUpdate(
                expectedShipDate = clock.timeAtStartOfDay().plusDays(1).millis,
                expectedShipWindowDays = -2,
            ),
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).singleElement().satisfies {
            assertThat(it.type).isEqualTo(ProductValidationException.Type.EXPECTED_SHIP_DATE_END_IS_BEFORE_START)
        }
    }

    @Test
    fun `should pass if all conditions are met for published orderable option`() {
        val errors = validator.validate(
            productOptionUpdate = getProductOptionUpdate(
                lifecycleState = Product.LifecycleState.PUBLISHED,
                expectedShipDate = clock.timeAtStartOfDay().plusDays(1).millis,
                expectedShipWindowDays = 7,
                stopSellingAt = clock.timeAtStartOfDay().millis,
            ),
            productUpdateDetails = getProductUpdateDetails(
                lifecycleState = Product.LifecycleState.PUBLISHED,
                keepActivePastOrderByDate = false,
            ),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `expected ship start date same as today should pass for published option`() {
        val errors = validator.validate(
            productOptionUpdate = getProductOptionUpdate(
                expectedShipDate = clock.timeAtStartOfDay().millis,
                stopSellingAt = clock.timeAtStartOfDay().millis,
            ),
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `stopSellingAt same as today should pass for published option`() {
        val errors = validator.validate(
            productOptionUpdate = getProductOptionUpdate(
                expectedShipDate = clock.timeAtStartOfDay().plusDays(1).millis,
                stopSellingAt = clock.timeAtStartOfDay().millis,
            ),
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `post update validation allows case measurements only update on option with past ship date`() {
        val errors = validatePostUpdate(
            productUpdateRequest = productUpdateRequest(BrandProductOptionUpdate::caseMeasurements.name),
        )

        assertThat(errors).isEmpty()
    }

    @Test
    fun `post update validation rejects changing ship date to the past`() {
        val errors = validatePostUpdate(
            productUpdateRequest = productUpdateRequest(BrandProductOptionUpdate::expectedShipDate.name),
        )

        assertHasExpectedStartingShipDateInThePast(errors)
    }

    @Test
    fun `post update validation rejects publishing option with past ship date`() {
        val errors = validatePostUpdate(
            productUpdateRequest = productUpdateRequest(BrandProductOptionUpdate::lifecycleState.name),
        )

        assertHasExpectedStartingShipDateInThePast(errors)
    }

    @Test
    fun `post update validation rejects creating option with past ship date`() {
        val errors = validatePostUpdate(
            productUpdateRequest = productUpdateRequest(BrandProductOptionUpdate::caseMeasurements.name, token = null),
        )

        assertHasExpectedStartingShipDateInThePast(errors)
    }

    private fun validatePostUpdate(productUpdateRequest: BrandProductUpdate): List<ProductValidationException> {
        return validator.validate(
            productOptionUpdate = getProductOptionUpdate(
                expectedShipDate = clock.timeAtStartOfDay().minusDays(2).millis,
                stopSellingAt = clock.timeAtStartOfDay().minusDays(3).millis,
            ),
            productUpdateDetails = getProductUpdateDetails(),
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validationFor = ProductValidator.ValidationFor.POST_UPDATE,
            validatesExpiredOrderabilityDates =
            ProductUpdateRecomputationClassifier.requiresProductStateRecomputation(productUpdateRequest),
        )
    }

    private fun assertHasExpectedStartingShipDateInThePast(errors: List<ProductValidationException>) {
        assertThat(errors).anyMatch { it.type == EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST }
    }

    private fun productUpdateRequest(optionField: String, token: String? = OPTION_TOKEN): BrandProductUpdate {
        return BrandProductUpdate(
            updateMask = FieldMask(paths = listOf(BrandProductUpdate::options.name)),
            options = listOf(
                BrandProductOptionUpdate(token = token, updateMask = FieldMask(paths = listOf(optionField))),
            ),
        )
    }

    private fun getProductUpdateDetails(
        lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
        keepActivePastOrderByDate: Boolean? = null,
    ): ProductUpdateDetails {
        return ProductUpdateDetails(
            brandToken = "b_123".toToken(),
            lifecycleState = lifecycleState,
            state = null,
            merchandisingType = null,
            preorderable = null,
            keepActivePastOrderByDate = keepActivePastOrderByDate,
        )
    }

    private fun getProductOptionUpdate(
        lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
        expectedShipDate: Long? = clock.timeAtStartOfDay().plusDays(1).millis,
        expectedShipWindowDays: Int? = 7,
        stopSellingAt: Long? = clock.timeAtStartOfDay().millis,
    ): BrandProductOptionUpdate {
        return BrandProductOptionUpdate(
            lifecycleState = lifecycleState,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays?.toLong(),
            stopSellingAt = stopSellingAt,
        )
    }
}
