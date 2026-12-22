package com.faire.catalogs.product_based_collections.exceptions

import com.faire.service.LocalizedMessage
import com.faire.service.ServiceException
import com.faire.service.TypedServiceException
import org.jetbrains.annotations.PropertyKey

/**
 * Validation exceptions for product based collections
 */
class ProductBasedCollectionValidationException(
    override val type: Type,
    override val localizedMessage: LocalizedMessage? = type.localizedMessage(),
    override val fieldName: String? = null,
    override val debugMessage: String? = null,
) : ServiceException(), TypedServiceException<ProductBasedCollectionValidationException.Type> {

    /**
     * Validation exception types
     */
    enum class Type(
        @PropertyKey(resourceBundle = "strings") override val localizationKey: String? = null,
    ) : TypedServiceException.Type {
        PRODUCT_BASED_COLLECTION_ALREADY_EXISTS(
            "ProductBasedCollectionValidationException.PRODUCT_BASED_COLLECTION_ALREADY_EXISTS",
        ),
        PRODUCT_BASED_COLLECTION_DUPLICATE_PRODUCTS(
            "ProductBasedCollectionValidationException.PRODUCT_BASED_COLLECTION_DUPLICATE_PRODUCTS",
        ),
        PRODUCT_BASED_COLLECTION_INVALID_ARCHIVING(
            "ProductBasedCollectionValidationException.PRODUCT_BASED_COLLECTION_INVALID_ARCHIVING",
        ),
        PRODUCT_BASED_COLLECTION_INVALID_BRAND(
            "ProductBasedCollectionValidationException.PRODUCT_BASED_COLLECTION_INVALID_BRAND",
        ),
        PRODUCT_BASED_COLLECTION_INVALID_IMAGE(
            "ProductBasedCollectionValidationException.PRODUCT_BASED_COLLECTION_INVALID_IMAGE",
        ),
        PRODUCT_BASED_COLLECTION_INVALID_NAME(
            "ProductBasedCollectionValidationException.PRODUCT_BASED_COLLECTION_INVALID_NAME",
        ),
        PRODUCT_BASED_COLLECTION_INVALID_STATE(
            "ProductBasedCollectionValidationException.PRODUCT_BASED_COLLECTION_INVALID_STATE",
        ),
        PRODUCT_BASED_COLLECTION_EMPTY_PRODUCTS(
            "ProductBasedCollectionValidationException.PRODUCT_BASED_COLLECTION_EMPTY_PRODUCTS",
        ),
        PRODUCT_BASED_COLLECTION_MAX_COLLECTIONS(
            "ProductBasedCollectionValidationException.PRODUCT_BASED_COLLECTION_MAX_COLLECTIONS",
        ),
        CANNOT_UNPUBLISH_LAST_PRODUCT,
        LINE_SHEETS_DO_NOT_SUPPORT_DRAFT(
            "ProductBasedCollectionValidationException.LINE_SHEETS_DO_NOT_SUPPORT_DRAFT",
        ),
        PRODUCT_BASED_COLLECTION_MAX_NUMBER_OF_VIDEOS(
            "ProductBasedCollectionValidationException.PRODUCT_BASED_COLLECTION_MAX_NUMBER_OF_VIDEOS",
        ),
        PRODUCT_BASED_COLLECTION_INVALID_VIDEO(
            "ProductBasedCollectionValidationException.PRODUCT_BASED_COLLECTION_INVALID_VIDEO",
        ),
        PRODUCT_BASED_COLLECTION_VIDEO_NOT_SUPPORTED(
            "ProductBasedCollectionValidationException.PRODUCT_BASED_COLLECTION_VIDEO_NOT_SUPPORTED",
        ),
        PRODUCT_BASED_COLLECTION_PROMO_VALIDATION(
            "ProductBasedCollectionValidationException.PRODUCT_BASED_COLLECTION_PROMO_VALIDATION",
        ),
        PRODUCT_BASED_COLLECTION_TOO_MANY_PRODUCTS(
            "ProductBasedCollectionValidationException.PRODUCT_BASED_COLLECTION_TOO_MANY_PRODUCTS",
        ),
    }
}
