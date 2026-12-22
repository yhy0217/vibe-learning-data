package com.faire.catalogs.prepack.exceptions

import com.faire.service.LocalizedMessage
import com.faire.service.ServiceException
import com.faire.service.TypedServiceException
import org.jetbrains.annotations.PropertyKey

/**
 * Defined a standard exception used when validating prepack product collections.
 */
class PrepackProductCollectionValidationException(
    override val type: Type,
    override val localizedMessage: LocalizedMessage? = type.localizedMessage(),
    override val fieldName: String? = null,
    override val debugMessage: String? = null,
) : ServiceException(), TypedServiceException<PrepackProductCollectionValidationException.Type> {

    /**
     * Types of [PrepackProductCollectionValidationException].
     */
    enum class Type(
        @PropertyKey(resourceBundle = "strings") override val localizationKey: String? = null,
    ) : TypedServiceException.Type {
        MISSING_PRODUCT_AND_OPTION_TOKEN("ProductCollectionValidationException.MISSING_PRODUCT_AND_OPTION_TOKEN"),
        QUANTITY_IS_NEGATIVE("ProductCollectionValidationException.QUANTITY_IS_NEGATIVE"),
        BRAND_NOT_FOUND("ProductCollectionValidationException.BRAND_NOT_FOUND"),
        PRODUCTS_ARE_FROM_DIFFERENT_BRANDS("ProductCollectionValidationException.PRODUCTS_ARE_FROM_DIFFERENT_BRANDS"),
        WITHOUT_ITEMS("PrepackProductCollectionValidationException.WITHOUT_ITEMS"),
        MULTIPLE_PRODUCTS("PrepackProductCollectionValidationException.MULTIPLE_PRODUCTS"),
        CANNOT_CONTAIN_OTHER_COLLECTIONS(
            "PrepackProductCollectionValidationException.CANNOT_CONTAIN_OTHER_COLLECTIONS",
        ),
        MUST_BE_UNDER_SAME_PRODUCT("PrepackProductCollectionValidationException.MUST_BE_UNDER_SAME_PRODUCT"),
        CANNOT_CONTAIN_CUSTOMIZATIONS("PrepackProductCollectionValidationException.CANNOT_CONTAIN_CUSTOMIZATIONS"),
        CANNOT_HAVE_TESTERS("PrepackProductCollectionValidationException.CANNOT_HAVE_TESTERS"),
        MUST_CONTAIN_SIZE_VARIATION("PrepackProductCollectionValidationException.MUST_CONTAIN_SIZE_VARIATION"),
        MUST_CONTAIN_CONTINUOUS_SIZE("PrepackProductCollectionValidationException.MUST_CONTAIN_CONTINUOUS_SIZE"),
        CONTAINS_UNPUBLISHED_OPTIONS("PrepackProductCollectionValidationException.CONTAINS_UNPUBLISHED_OPTIONS"),
        CONTAINS_DIFFERENT_PRICES("PrepackProductCollectionValidationException.CONTAINS_DIFFERENT_PRICES"),
        DUPLICATE_PREPACK("PrepackProductCollectionValidationException.DUPLICATE_PREPACK"),
        MIXED_PREPACK("PrepackProductCollectionValidationException.MIXED_PREPACK"),
    }
}
