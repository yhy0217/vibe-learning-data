package com.faire.carts.v2.checkout_review

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.service.LocalizedMessage
import com.faire.service.ServiceException
import com.faire.service.TypedServiceException
import org.jetbrains.annotations.PropertyKey

@TagProductArea(ProductArea.CART_COLLABORATION)
/**
 * Exception thrown when a brand cart review request fails validation.
 */
class BrandCartReviewRequestValidationException(
    override val type: Type,
    override val localizedMessage: LocalizedMessage? = type.localizedMessage(),
    override val localizedTitle: LocalizedMessage? = type.localizedTitle(),
    override val fieldName: String? = null,
    override val debugMessage: String? = null,
) : ServiceException(), TypedServiceException<BrandCartReviewRequestValidationException.Type> {
    /**
     * The type of validation error that occurred.
     */
    enum class Type(
        @PropertyKey(resourceBundle = "strings")
        override val localizationKey: String,
        @PropertyKey(resourceBundle = "strings")
        override val titleLocalizationKey: String = "user_validation.generic_error_title",
    ) : TypedServiceException.Type {

        // A review request was made without specifying any reviewers
        MISSING_REQUESTED_REVIEWERS(
            localizationKey = "brand_cart_service_exception.missing_requested_reviewers.message",
            titleLocalizationKey = "brand_cart_service_exception.missing_requested_reviewers.title",
        ),

        // A review request was made for a brand cart that does not exist
        MISSING_BRAND_CART(
            localizationKey = "brand_cart_service_exception.missing_brand_cart.message",
            titleLocalizationKey = "brand_cart_service_exception.missing_brand_cart.title",
        ),

        // A review request was made for a brand cart that has already been requested for review
        CART_ALREADY_IN_REVIEW(
            localizationKey = "brand_cart_service_exception.cart_already_in_review.message",
            titleLocalizationKey = "brand_cart_service_exception.cart_already_in_review.title",
        ),

        // Review was requested from users without permission to place orders for this retailer
        INVALID_REVIEWER_PERMISSIONS(
            localizationKey = "brand_cart_service_exception.invalid_reviewer_permissions.message",
            titleLocalizationKey = "brand_cart_service_exception.invalid_reviewer_permissions.title",
        ),

        // Any other error gets a generic error.
        GENERIC_BRAND_CART_REVIEW_REQUEST_ERROR(
            localizationKey = "user_validation.generic_error_message",
            titleLocalizationKey = "user_validation.generic_error_title",
        ),
    }
}
