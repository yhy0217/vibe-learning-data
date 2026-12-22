package com.faire.catalogs.products.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.service.LocalizedMessage
import com.faire.service.ServiceException
import com.faire.service.TypedServiceException
import org.jetbrains.annotations.PropertyKey

/**
 * Exception class for product deletion.
 */
@TagProductArea(ProductArea.PRODUCTS)
internal class ProductDeletionException(
    override val type: Type,
    override val localizedMessage: LocalizedMessage? = type.localizedMessage(),
    override val debugMessage: String? = null,
) : ServiceException(), TypedServiceException<ProductDeletionException.Type> {
    /**
     * Exception types.
     */
    enum class Type(
        @PropertyKey(resourceBundle = "strings") override val localizationKey: String? = null,
    ) : TypedServiceException.Type {
        CANNOT_DELETE_FULFILLED_BY_FAIRE_OPTION_WITH_INVENTORY(
            "ProductDeletionException.CANNOT_DELETE_FULFILLED_BY_FAIRE_OPTION_WITH_INVENTORY",
        ),
        CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES("ProductDeletionException.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES"),
        CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES_MANY(
            "ProductDeletionException.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES_MANY",
        ),
    }
}
