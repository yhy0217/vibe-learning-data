package com.faire.catalogs.products.option_validation.service

import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ProductUpdateDetails
import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ValidationContext
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.common.DateTimes
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.getExpectedShippingWindow
import com.faire.core.time.Clock
import com.faire.core.time.timeAtStartOfDay
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.preorder.PreorderConstants.MAX_YEARS_IN_THE_FUTURE_PREORDER
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.CONFLICTING_ATTRIBUTES
import com.faire.product.exceptions.ProductValidationException.Type.EXPECTED_ENDING_SHIP_DATE_TOO_FAR_INTO_THE_FUTURE
import com.faire.product.exceptions.ProductValidationException.Type.EXPECTED_SHIP_DATE_END_IS_BEFORE_START
import com.faire.product.exceptions.ProductValidationException.Type.EXPECTED_SHIP_DATE_IS_BEFORE_ORDER_BY_DATE
import com.faire.product.exceptions.ProductValidationException.Type.EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST
import com.faire.product.exceptions.ProductValidationException.Type.ORDER_BY_DATE_IS_IN_THE_PAST
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.service.LocalizedMessage
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Validates preorder details for product options.
 */
@TagProductArea(ProductArea.PRODUCTS)
@Singleton
internal class ProductOptionOrderabilityValidator @Inject internal constructor(
    private val clock: Clock,
    stringTranslator: StringTranslator,
) : BaseBrandProductOptionUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductOptionDataBuilder: ValidatedProductOptionData.Builder,
    ) {
        val productOption = validationContext.productOptionUpdate
        val productOptionUpdateMask = validationContext.productOptionUpdateMask
        val product = validationContext.productUpdateDetails
        val productUpdateMask = validationContext.productUpdateMask

        if (
            !shouldValidate(
                product = product,
                productOptionUpdateMask = productOptionUpdateMask,
                productUpdateMask = productUpdateMask,
            )
        ) {
            return
        }

        val expectedShipWindow = productOption.getExpectedShippingWindow()
        val expectedShipStart = expectedShipWindow?.start?.withTimeAtStartOfDay()
        val expectedShipEnd = expectedShipWindow?.end?.withTimeAtStartOfDay()
        val stopSellingAtByDateTime =
            productOption.stopSellingAt?.let { DateTimes.fromMillis(it) }?.withTimeAtStartOfDay()
        val validatesExpiredDates = validationContext.validatesExpiredOrderabilityDates
        val isPublished = productOptionUpdateMask.contains(BrandProductOptionUpdate::lifecycleState)
            && productOption.lifecycleState == PUBLISHED
            && productUpdateMask.contains(BrandProductUpdate::lifecycleState)
            && product.lifecycleState == PUBLISHED
        // Allow updates that are clearing expired fields (e.g., transitioning from preorder to immediate)
        val isClearingExpiredShipDate =
            productOptionUpdateMask.contains(BrandProductOptionUpdate::expectedShipDate) &&
                productOption.expectedShipDate == null
        val isClearingStopSellingAt =
            productOptionUpdateMask.contains(BrandProductOptionUpdate::stopSellingAt) &&
                productOption.stopSellingAt == null
        if (
            isPublished
            && validatesExpiredDates
            && expectedShipStart != null
            && expectedShipStart.isBefore(clock.timeAtStartOfDay())
            && !isClearingExpiredShipDate
        ) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "expectedShipDate",
                    type = EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST.localizationKey,
                    ),
                ),
            )
        }

        val shipWindowCutoff = clock.timeAtStartOfDay().plusYears(MAX_YEARS_IN_THE_FUTURE_PREORDER)
        if (expectedShipEnd != null && expectedShipEnd.isAfter(shipWindowCutoff)) {
            errorsBuilder.add(
                ProductValidationException(
                    type = EXPECTED_ENDING_SHIP_DATE_TOO_FAR_INTO_THE_FUTURE,
                    localizedMessage = LocalizedMessage(
                        localizationKey = "product.validation.expected_ship_date_end_too_far_into_the_future",
                        MAX_YEARS_IN_THE_FUTURE_PREORDER,
                    ),
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        EXPECTED_ENDING_SHIP_DATE_TOO_FAR_INTO_THE_FUTURE.localizationKey,
                        MAX_YEARS_IN_THE_FUTURE_PREORDER,
                    ),
                ),
            )
        }

        // Only raise the conflict when keepActivePastOrderByDate was explicitly set in this request.
        // When it is absent from the mask, the recompute in ProductOrderabilityCalculator derives
        // the correct value from option state and the stale proto value is not authoritative.
        if (stopSellingAtByDateTime != null &&
            productUpdateMask.contains(BrandProductUpdate::keepActivePastOrderByDate) &&
            product.keepActivePastOrderByDate == true
        ) {
            errorsBuilder.add(
                ProductValidationException(
                    type = CONFLICTING_ATTRIBUTES,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        CONFLICTING_ATTRIBUTES.localizationKey,
                        "stopSellingAt: $stopSellingAtByDateTime, keepActivePastOrderByDate: true",
                    ),
                ),
            )
        }

        if (
            isPublished
            && validatesExpiredDates
            && stopSellingAtByDateTime != null
            && stopSellingAtByDateTime.isBefore(clock.timeAtStartOfDay())
            && !isClearingStopSellingAt
        ) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "orderByDate",
                    type = ORDER_BY_DATE_IS_IN_THE_PAST,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        ORDER_BY_DATE_IS_IN_THE_PAST.localizationKey,
                    ),
                ),
            )
        }

        if (
            expectedShipStart != null
            && stopSellingAtByDateTime != null
            && expectedShipStart.isBefore(stopSellingAtByDateTime)
        ) {
            errorsBuilder.add(
                ProductValidationException(
                    type = EXPECTED_SHIP_DATE_IS_BEFORE_ORDER_BY_DATE,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        EXPECTED_SHIP_DATE_IS_BEFORE_ORDER_BY_DATE.localizationKey,
                    ),
                ),
            )
        }

        if (expectedShipEnd != null && expectedShipEnd.isBefore(expectedShipStart)) {
            errorsBuilder.add(
                ProductValidationException(
                    type = EXPECTED_SHIP_DATE_END_IS_BEFORE_START,
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        EXPECTED_SHIP_DATE_END_IS_BEFORE_START.localizationKey,
                    ),
                ),
            )
        }
    }

    private fun shouldValidate(
        product: ProductUpdateDetails,
        productOptionUpdateMask: FieldMaskTree<BrandProductOptionUpdate>,
        productUpdateMask: FieldMaskTree<BrandProductUpdate>,
    ): Boolean {
        return productUpdateMask.contains(BrandProductUpdate::lifecycleState)
            && product.lifecycleState != DRAFT
            && productOptionUpdateMask.contains(BrandProductOptionUpdate::lifecycleState)
            && productOptionUpdateMask.contains(BrandProductOptionUpdate::expectedShipDate)
            && productOptionUpdateMask.contains(BrandProductOptionUpdate::expectedShipWindowDays)
            && productOptionUpdateMask.contains(BrandProductOptionUpdate::stopSellingAt)
    }
}
